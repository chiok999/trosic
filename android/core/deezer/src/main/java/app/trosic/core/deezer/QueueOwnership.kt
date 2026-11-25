package app.trosic.core.deezer

import com.google.gson.JsonObject

/**
 * Whose queue is in `playback.json`?
 *
 * The app had no answer to that question, and two accounts on one phone found out the hard way:
 * sign out of account A with a track playing, sign in as account B, and A's track was still
 * selected and still playing. Nothing in the queue file, the player or the restore path ever
 * mentioned an account, so "the last queue on this phone" was silently treated as "this user's
 * queue".
 *
 * The fix is to record the account beside the queue and refuse to restore a queue that belongs to
 * somebody else. Deciding that is the one part worth unit-testing - it is a pure comparison with a
 * real trap in it (see [sameAccount]) - so it lives here rather than inside the file code.
 *
 * Deliberately *not* keyed on the ARL. The ARL is a credential: it rotates, it is revocable, and
 * the same person can have several. It is also the thing a future feature would let you change
 * without changing accounts. Identity is the account id, with the display name as a fallback for
 * the one case where the id is unavailable.
 */
object QueueOwnership {

    /**
     * The key stored in `settings.json`. Separate from `playback.json` on purpose: the queue file
     * is shared with the Dart UI, whose reader deletes any file it cannot parse, so this side
     * does not add keys to it if the credential file can hold them instead.
     */
    const val KEY = "trosicQueueAccount"

    /**
     * True when a queue recorded for [owner] may be restored for the account that is now signed
     * in as [current].
     *
     * The trap this exists to avoid: `null` means "no record", NOT "no account". Both arguments
     * are nullable, so the obvious `owner == current` would answer true for two `null`s and
     * happily hand over an unowned queue. A queue with no recorded owner predates this check or
     * was written before sign-in completed, and restoring it is exactly the leak.
     *
     * An owner whose account has since become unknown is also not restorable: if the app cannot
     * say who is signed in, it cannot say whose queue that is.
     */
    fun sameAccount(owner: String?, current: String?): Boolean {
        if (owner.isNullOrBlank() || current.isNullOrBlank()) return false
        return owner.trim().equals(current.trim(), ignoreCase = true)
    }

    /** Reads the account a previous run recorded, or null when nothing was recorded. */
    fun read(json: String?): String? =
        (json.parseJson() as? JsonObject)?.get(KEY)?.present()?.asString?.takeIf { it.isNotBlank() }

    /** The same settings document with the account replaced, or the key removed when [account] is null. */
    fun with(json: String?, account: String?): String {
        val root = json.parseJson() as? JsonObject ?: JsonObject()
        if (account.isNullOrBlank()) {
            root.remove(KEY)
        } else {
            root.addProperty(KEY, account)
        }
        return root.toString()
    }
}
