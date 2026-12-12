package app.trosic.core.deezer

/**
 * Putting a playlist in a new order.
 *
 * A direct port of Sonora's `music::order` (`crates/music/src/order.rs`), kept function for
 * function because every step of it exists to prevent a specific way of silently scrambling
 * somebody's playlist. The doc comments below name the failure each one prevents.
 *
 * The problem it solves: the listener moves rows in a listing the app drew, and that listing can
 * leave out entries the provider still keeps - a track Deezer will not stream any more, an
 * episode in a mixed playlist. Deezer wants whole-order writes of the *full* order, so a visible
 * drag has to be translated into a move in a list the listener never saw. Getting that wrong
 * shifts every row by one, which is exactly the bug this module exists to avoid.
 */
object PlaylistOrder {

    /**
     * Where a move puts an entry in the full order, both indices counted before the move.
     *
     * @param from the entry being moved
     * @param before the entry it goes in front of; the order's length means "at the end"
     */
    data class Placement(val from: Int, val before: Int) {
        /** The entry's index once it has moved, counted in the order after the move. */
        val to: Int get() = if (before > from) before - 1 else before
    }

    /**
     * Moves the item at [from] so it ends up at [to], counted in the list after the move.
     *
     * Answers false, leaving the list alone, when either index is out of range or they are
     * equal - so a gesture that moved nothing cannot become a write.
     */
    fun <T> moveItem(items: MutableList<T>, from: Int, to: Int): Boolean {
        if (from >= items.size || to >= items.size || from < 0 || to < 0 || from == to) return false
        items.add(to, items.removeAt(from))
        return true
    }

    /**
     * Maps a move of the listed row [from] to [to] onto the full order.
     *
     * [listed] holds, for each listed row in order, its index in the full order. The moved entry
     * goes in front of the listed row that follows it after the move, or straight after the last
     * listed row when nothing does - which is what keeps an entry the listing leaves out sitting
     * next to its neighbours instead of being pushed to the end.
     */
    fun placement(listed: List<Int>, from: Int, to: Int): Placement? {
        if (from >= listed.size || to >= listed.size || from < 0 || to < 0) return null
        if (from == to) return null
        val after = listed.toMutableList()
        val moved = after.removeAt(from)
        val before = if (to < after.size) after[to] else (after.lastOrNull() ?: moved) + 1
        return Placement(from = moved, before = before)
    }

    /**
     * The single moves that turn [seen] into [wanted], each counted as [moveItem] counts it.
     *
     * Rows already in their relative order stay put, which keeps a reorder that moved one track
     * from rewriting the whole playlist. Null when [wanted] is not [seen] in another order - the
     * caller must not write an order that loses or invents tracks.
     */
    fun moves(seen: List<String>, wanted: List<String>): List<Pair<Int, Int>>? {
        if (seen.size != wanted.size) return null
        // Ids repeat in a playlist - the same track can be there twice - so each wanted id takes
        // the next free occurrence, in order. Without that, two copies would collapse into one.
        val free = HashMap<String, java.util.ArrayDeque<Int>>()
        seen.forEachIndexed { index, id -> free.getOrPut(id) { java.util.ArrayDeque() }.addLast(index) }
        val targets = wanted.map { id -> free[id]?.pollFirst() ?: return null }
        val stay = longestRising(targets)
        val current = seen.indices.toMutableList()
        val steps = mutableListOf<Pair<Int, Int>>()
        targets.forEachIndexed { place, row ->
            if (stay[place]) return@forEachIndexed
            val from = current.indexOf(row).coerceAtLeast(0)
            current.removeAt(from)
            val to = if (place == 0) {
                0
            } else {
                val previous = targets[place - 1]
                current.indexOf(previous).coerceAtLeast(0) + 1
            }
            current.add(to, row)
            if (from != to) steps += from to to
        }
        return steps
    }

    /**
     * Maps listed moves made one after another onto the full order of [total] entries.
     *
     * Each placement is counted in the order as the moves before it left it, because that is how
     * a provider applies a run of moves. Computing them all against the original order instead
     * is the classic off-by-one: the second move lands one row away from where it was asked to.
     */
    fun placements(total: Int, listed: List<Int>, steps: List<Pair<Int, Int>>): List<Placement>? {
        val full = (0 until total).toMutableList()
        val rows = listed.toMutableList()
        val found = mutableListOf<Placement>()
        for ((from, to) in steps) {
            // Where each listed row currently sits in the full order, recomputed per step.
            val at = IntArray(total)
            full.forEachIndexed { index, entry -> if (entry < total) at[entry] = index }
            val positions = rows.map { at[it] }
            val placement = placement(positions, from, to) ?: return null
            moveItem(full, placement.from, placement.to)
            moveItem(rows, from, to)
            found += placement
        }
        return found
    }

    /**
     * Checks the provider still lists exactly the tracks the listener saw, in the same order.
     *
     * A move counts places in what was on screen, so a playlist that gained, lost or reordered a
     * track elsewhere in the meantime must move nothing rather than landing the track somewhere
     * the listener did not ask for. This is the confirm half of confirm-and-retry.
     *
     * @param listed the ids the provider listed, with null for a row it would not name
     * @param seen the ids the listener's screen was built from
     */
    fun confirm(listed: List<String?>, seen: List<String>): Boolean {
        if (listed.size != seen.size) return false
        return listed.indices.all { listed[it] == seen[it] }
    }

    /**
     * Marks the values that make up one longest strictly rising run through [values].
     *
     * Those are the rows that keep their relative order, and therefore the rows whose moves can
     * be skipped. Longest-increasing-subsequence is what makes a one-track move one move rather
     * than a rewrite of everything after it.
     */
    fun longestRising(values: List<Int>): BooleanArray {
        val tails = mutableListOf<Int>()
        val before = arrayOfNulls<Int>(values.size)
        values.forEachIndexed { index, value ->
            // First tail whose value is not less than this one.
            var low = 0
            var high = tails.size
            while (low < high) {
                val middle = (low + high) / 2
                if (values[tails[middle]] < value) low = middle + 1 else high = middle
            }
            before[index] = if (low > 0) tails[low - 1] else null
            if (low == tails.size) tails.add(index) else tails[low] = index
        }
        val kept = BooleanArray(values.size)
        var next = tails.lastOrNull()
        while (next != null) {
            kept[next] = true
            next = before[next]
        }
        return kept
    }
}
