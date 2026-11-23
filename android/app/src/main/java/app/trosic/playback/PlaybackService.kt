package app.trosic.playback

import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The media3 playback service. Since P3.5 it is the only thing in this app that makes sound.
 *
 * It owns an ExoPlayer and a session; the queue still arrives from Dart over [PlaybackBridge],
 * because the app logic around it - history, scrobbling, lyrics hooks - has not been ported
 * yet. What it replaced is just_audio's ExoPlayer instance and audio_service's foreground
 * service, so the notification, the lock screen, Bluetooth controls, audio focus and the
 * headphone-unplug pause now come from media3.
 *
 * It is bound when [PlaybackBridge] connects a MediaController, which happens on the first
 * playback command of the session's life.
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        // handleAudioFocus: media3 pauses and ducks for calls and other apps, which is what
        // audio_service was doing for us until now.
        // trosic-stream:// URIs are decrypted by our own DataSource; file:// and https:// (the
        // offline files and the podcast show links) still go through media3's default sources.
        // Nothing produces trosic-stream:// until P3, so this changes nothing that is audible.
        val mediaSourceFactory = DeezerDataSource.Factory(this) { DeezerStreaming.resolver }
            .mediaSourceFactory()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        session = MediaSession.Builder(this, player).setCallback(SessionCallback()).build()
    }

    /**
     * Answers the one question a `MediaController` cannot ask its own player: which Android
     * audio session the sound is going out on.
     *
     * The equalizer plugin needs that id to attach to the output, and `MediaController` does
     * not expose it - so before this, switching to media3 silently made the equalizer setting
     * do nothing. A custom command is the platform's own answer for "the session knows
     * something the controller API does not carry".
     */
    private class SessionCallback : MediaSession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            // Advertised, not just handled: a controller asks what is available before it sends
            // anything, so an unadvertised command is one the Dart side cannot call.
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(SessionCommand(ACTION_AUDIO_SESSION_ID, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != ACTION_AUDIO_SESSION_ID) {
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            // 0 is AudioTrack.SESSION_ID_GENERATE: the id is allocated on first output, so a
            // player that has not played yet legitimately answers 0, and the caller asks again.
            // The cast is needed because `audioSessionId` is on ExoPlayer, not on Player, and
            // the session only exposes the interface.
            val id = (session.player as? ExoPlayer)?.audioSessionId ?: 0
            val extras = Bundle().apply { putInt(KEY_AUDIO_SESSION_ID, id) }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, extras))
        }
    }

    companion object {
        const val ACTION_AUDIO_SESSION_ID = "app.trosic.audioSessionId"
        const val KEY_AUDIO_SESSION_ID = "audioSessionId"
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when the user swipes the app away only if something is actually
        // playing; otherwise drop the service so it does not linger in the notification shade.
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
