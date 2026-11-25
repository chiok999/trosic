// Trosic probe — drop into app/src/debug/kotlin/trosic/probe/InnertubexProbe.kt
//
// Purpose: one compile unit that forces K2 resolution of the innertubex artifact.
// If it compiles under Kotlin 2.4.21, the metadata wall is down and real
// integration work can start.
//
// NOTE on symbols: the import below targets the client catalog documented for
// v0.13.1 (innertubex/src/commonMain/kotlin/com/metrolist/innertubex/models/YouTubeClient.kt).
// If the exact member differs on your resolved tag, adjust the reference — the
// compile-time linkage is what matters, not which member you touch.

package trosic.probe

import com.metrolist.innertubex.models.YouTubeClient

object InnertubexProbe {
    /** Referencing the class is enough to force full metadata decoding. */
    fun wallIsDown(): Boolean =
        YouTubeClient::class.qualifiedName?.isNotEmpty() == true
}
