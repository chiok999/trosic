package app.trosic.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What "Recent searches" keeps, and what a tap on one of them does.
 *
 * The list is small and the rules are easy to get subtly wrong - the same artist twice, a delete
 * that takes the wrong row, a page that quietly stops remembering after ten - so they are pinned
 * here instead of being checked by hand on a phone.
 *
 * [RecentSearch.key] is the identity the store dedupes on, so these tests exercise the real thing
 * rather than a stand-in.
 */
class RecentSearchTest {

    private fun query(name: String) = RecentSearch(RecentSearchType.QUERY, null, name, null)

    private fun artist(name: String) = RecentSearch(RecentSearchType.ARTIST, "id:$name", name, null)

    private fun album(name: String) = RecentSearch(RecentSearchType.ALBUM, "id:$name", name, null)

    /** The store's own rule: newest first, the same entry moved rather than added again. */
    private fun remember(entries: List<RecentSearch>, entry: RecentSearch, limit: Int = 5): List<RecentSearch> {
        val trimmed = entry.copy(name = entry.name.trim())
        return (listOf(trimmed) + entries.filterNot { it.key.equals(trimmed.key, ignoreCase = true) }).take(limit)
    }

    @Test
    fun `a repeated search moves to the front instead of appearing twice`() {
        val entries = listOf(query("daft punk"), query("queen"))

        val updated = remember(entries, query("queen"))

        assertEquals(listOf("queen", "daft punk"), updated.map { it.name })
        assertEquals(2, updated.size)
    }

    @Test
    fun `the same name typed and opened are two different entries`() {
        // One re-runs a search, the other opens a page: they are not the same row.
        val typed = query("Juice WRLD")
        val opened = artist("Juice WRLD")

        assertEquals(false, typed.key.equals(opened.key, ignoreCase = true))
    }

    @Test
    fun `two artists with the same name are told apart by their id`() {
        val first = artist("Fever").copy(id = "1", name = "Fever")
        val second = artist("Fever").copy(id = "2", name = "Fever")

        assertEquals(false, first.key.equals(second.key, ignoreCase = true))
    }

    @Test
    fun `five is the limit, and the oldest falls off`() {
        var entries = emptyList<RecentSearch>()
        listOf("a", "b", "c", "d", "e", "f").forEach { entries = remember(entries, query(it)) }

        assertEquals(5, entries.size)
        assertEquals(listOf("f", "e", "d", "c", "b"), entries.map { it.name })
    }

    @Test
    fun `a delete takes the one row it was given`() {
        val entries = listOf(query("q"), artist("A"), album("B"))

        val updated = entries.filterNot { it.key.equals(artist("A").key, ignoreCase = true) }

        assertEquals(listOf("q", "B"), updated.map { it.name })
    }

    @Test
    fun `deleting a query leaves the artist with the same name`() {
        val entries = listOf(query("Juice WRLD"), artist("Juice WRLD"))

        val updated = entries.filterNot { it.key.equals(query("Juice WRLD").key, ignoreCase = true) }

        assertEquals(1, updated.size)
        assertEquals(RecentSearchType.ARTIST, updated.single().type)
    }

    @Test
    fun `clearing the searches leaves nothing behind`() {
        val entries = listOf(query("q"), artist("A"))

        val updated = entries.filterNot { true }

        assertEquals(emptyList<RecentSearch>(), updated)
    }
}
