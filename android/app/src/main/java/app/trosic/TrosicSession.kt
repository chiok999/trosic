package app.trosic

import app.trosic.core.deezer.DeezerApi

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
}
