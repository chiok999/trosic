package app.trosic.playback

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import app.trosic.DeezerDataSource
import app.trosic.DeezerStreaming
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * The media3 playback service (P1 of docs/audio-migration.md).
 *
 * For now it owns nothing but an ExoPlayer and a session: the queue, the decryption and the
 * offline files all still live in Dart and arrive over [PlaybackBridge]. What this replaces,
 * step by step, is just_audio's ExoPlayer instance and audio_service's foreground service —
 * so the notification, the lock screen, Bluetooth controls and the audio focus handling now
 * come from media3 rather than from the audio_service plugin.
 *
 * Nothing starts this service yet: it is bound when [PlaybackBridge] connects a
 * MediaController, which only happens once the native playback flag is on (P1b).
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

        session = MediaSession.Builder(this, player).build()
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
