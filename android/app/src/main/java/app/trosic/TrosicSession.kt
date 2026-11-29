package app.trosic

import app.trosic.core.crypto.DeezerCrypto
import app.trosic.core.crypto.StreamSecret
import app.trosic.core.deezer.DeezerApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The one Deezer session in this process.
 *
 * The activity and the playback service used to own separate [DeezerApi] clients. That is two
 * ARL-to-CSRF handshakes for one account, and the second one invalidates the first - the exact
 * failure the client's single-flight exists to prevent. It also meant a cold start straight into
 * Android Auto or a restored notification could bind the service before the activity had
 * installed the stream resolver, leaving every stream unresolved.
 *
 * One instance shared by both callers gives the single-flight something to single-flight, and
 * lets either entry point attach the resolver without depending on the other having run.
 */
object TrosicSession {
    val api: DeezerApi = DeezerApi()

    /**
     * Application-scoped coroutine for persistence that must outlive any single activity:
     * credential rotation can fire while the activity is destroyed or being recreated, and the
     * save must not be cancelled with the activity's `uiScope`.
     */
    val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val secretPrimed = AtomicBoolean(false)

    /**
     * Learn a rotated web-player secret once, without blocking a cold start.
     *
     * Both entry points call this: a notification or Android Auto can start playback before the
     * activity exists. Until the fetch lands, the pinned fallback key keeps streams working.
     */
    fun primeStreamSecret(scope: CoroutineScope) {
        if (!secretPrimed.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            DeezerCrypto.installSecret(StreamSecret.fetch())
        }
    }
}
