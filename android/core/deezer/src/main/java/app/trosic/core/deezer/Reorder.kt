package app.trosic.core.deezer

/**
 * Whether a playlist's rows can be moved into a new order.
 *
 * Port of Sonora's `Reorder` and its decision (`crates/state/src/detail.rs:39` and `:56`), because
 * every branch of it is a way of not lying to the listener about what a move will do:
 *
 *  * a playlist that is not theirs cannot be reordered at all - the gateway would refuse, and
 *    showing a control that does nothing is worse than showing none;
 *  * a playlist Deezer marks read-only is ordered by its own rules, so a move is *refused with a
 *    reason* rather than silently kept on this device;
 *  * a playlist that is not fully loaded has no order to change, because a move is counted
 *    against the whole playlist - moving row 3 of the first page would otherwise land it
 *    relative to rows nobody had loaded.
 *
 * Unlike the reference, one case is decided differently: it also distinguishes "the provider
 * keeps no order". Deezer does keep one, so that branch has no counterpart here.
 */
enum class Reorder {
    /** Not a playlist the listener edits, or one not fully loaded: no order of theirs to change. */
    OFF,

    /** Theirs, but ordered by Deezer's own rules. A move is refused with a reason. */
    RULED,

    /** The rows can be moved and Deezer keeps the new order. */
    ON,
    ;

    /**
     * Whether a move should be offered for this playlist.
     *
     * The UI reads this rather than comparing to [ON], so adding a movable case cannot silently
     * leave a control hidden.
     */
    val movable: Boolean get() = this == ON

    /**
     * What to tell the listener when they try to move a row that cannot move, or null when the
     * move is allowed. The reference turns these away with a message rather than doing nothing.
     */
    val refusal: String?
        get() = when (this) {
            ON -> null
            RULED -> "Deezer orders this playlist itself, so its rows cannot be moved here."
            OFF -> null
        }

    companion object {
        /**
         * @param owned whether the signed-in account owns the playlist
         * @param collaborative whether it is a collaborative playlist, which its members may edit
         * @param readOnly Deezer's read-only mark, or null when the answer did not carry one
         * @param whole whether every page of the playlist is loaded
         * @param canWriteOrder whether the client can actually send a new order
         */
        fun of(
            owned: Boolean,
            collaborative: Boolean,
            readOnly: Boolean?,
            whole: Boolean,
            canWriteOrder: Boolean = true,
        ): Reorder {
            if (!owned && !collaborative) return OFF
            if (readOnly == true) return RULED
            if (!canWriteOrder) return RULED
            // A move counted against a partly-loaded playlist would land relative to rows the
            // listener never saw, so the page offers no moves until it holds them all.
            return if (whole) ON else OFF
        }

        /**
         * Whether two gateway user ids name the same account.
         *
         * Compared as numbers when both parse: the account's id reaches the page through a `Long`
         * and the playlist's owner through a raw gateway string, and a pair that differs only in
         * formatting is the same listener. A formatted mismatch would silently disable reordering
         * forever, with no error anywhere to say why - which is the failure this guards.
         *
         * A missing id is never the same user. An answer that did not name an owner is not
         * evidence that the listener owns the playlist, and guessing "mine" there would offer a
         * move the gateway refuses.
         */
        fun sameUser(a: String?, b: String?): Boolean {
            if (a.isNullOrBlank() || b.isNullOrBlank()) return false
            val left = a.trim().toLongOrNull()
            val right = b.trim().toLongOrNull()
            return if (left != null && right != null) left == right else a.trim() == b.trim()
        }
    }
}
