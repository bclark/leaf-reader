package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.jellyfin.*
import org.junit.Assert.*
import org.junit.Test

class CatalogueProjectionTest {
    private fun entry(id: Int) = JellyfinCatalogueEntry(
        JellyfinItem("$id", "Vol. $id", false, container = "cbz", seriesName = "Run"),
        "Book", false, seriesId = "run", volumeNumber = id)

    @Test fun tenThousandRowsPreserveOrderKeysAndDownloadedMembership() {
        val rows = (10000 downTo 1).map(::entry)
        val state = CatalogueState(accountScope = "server-user", library = JellyfinView("books", "Comics", "books"),
            view = JellyfinCatalogueView.SERIES, entries = rows)
        val projector = CatalogueProjector()
        val result = projector.prepare(state, setOf("1", "3"))
        assertEquals(10000, result.seriesGroups.single().entries.size)
        assertEquals("1", result.seriesGroups.single().entries.first().item.id)
        assertEquals("10000", result.seriesGroups.single().entries.last().item.id)
        assertEquals(listOf("1", "3"), result.downloadedSeriesGroups.single().entries.map { it.item.id })
        assertEquals(result.seriesGroups.single().key, result.downloadedSeriesGroups.single().key)
        val scalarUpdate = projector.prepare(state.copy(indexing = true, updatedAt = 123), setOf("1", "3"))
        assertSame(result.seriesGroups, scalarUpdate.seriesGroups)
        assertSame(result.downloadedSeriesGroups, scalarUpdate.downloadedSeriesGroups)
        val account = projector.prepare(state.copy(accountScope = "different-user"), emptySet())
        assertNotEquals(result.seriesGroups.single().key, account.seriesGroups.single().key)
    }

    @Test fun authDenialClearsPreparedRowsAndUnreadExcludesUnknownStatus() {
        val rows = listOf(entry(1), entry(2).copy(played = true), entry(3).copy(played = null))
        val projector = CatalogueProjector()
        val base = CatalogueState(entries = rows, view = JellyfinCatalogueView.UNREAD)
        assertEquals(listOf("1"), projector.prepare(base, emptySet()).entries.map { it.item.id })
        val denied = projector.prepare(base.copy(launchFailure = JellyfinFailureKind.ACCESS_DENIED), setOf("1"))
        assertTrue(denied.entries.isEmpty())
        assertTrue(denied.seriesGroups.isEmpty())
        assertTrue(denied.downloadedSeriesGroups.isEmpty())
    }

    @Test fun changedIndexReplacesFolderBackfillWithoutChangingQueryMembership() {
        val folder = JellyfinFolderIdentity("parent", "Verified", "books")
        val row = entry(1).copy(folder = null)
        val projector = CatalogueProjector()
        val base = CatalogueState(search = "Vol", entries = listOf(row), indexedEntries = listOf(row.copy(folder = folder)))
        assertEquals(folder, projector.prepare(base, emptySet()).entries.single().folder)
        val updated = projector.prepare(base.copy(indexedEntries = emptyList()), emptySet())
        assertNull(updated.entries.single().folder)
        assertEquals("1", updated.entries.single().item.id)
    }
    @Test fun independentUnreadKeepsSeriesIdentityAndCollectionRowsAndRejectsUnknown() {
        val rows = listOf(entry(1), entry(2).copy(played = true), entry(3).copy(played = null))
        val projector = CatalogueProjector()
        val base = CatalogueState(accountScope = "server-user", view = JellyfinCatalogueView.SERIES, entries = rows)
        val all = projector.prepare(base, setOf("1", "2"))
        val unread = projector.prepare(base.copy(unreadOnly = true), setOf("1", "2"))
        assertEquals(all.seriesGroups.single().key, unread.seriesGroups.single().key)
        assertEquals(listOf("1"), unread.seriesGroups.single().entries.map { it.item.id })
        assertEquals(listOf("1"), unread.downloadedSeriesGroups.single().entries.map { it.item.id })
        assertEquals(3, projector.prepare(base, emptySet()).entries.size)
        val collection = entry(4).copy(type = "BoxSet", played = null)
        assertEquals(listOf(collection), projector.prepare(CatalogueState(
            view = JellyfinCatalogueView.LISTS, unreadOnly = true, entries = listOf(collection)), emptySet()).entries)
    }

    @Test fun browseAndShelfInferTheSameNumberedSeriesAndKeepRunsSeparate() {
        val rows = listOf("Example (2024) #10", "Example (2024) #2", "Example (2025) #1", "Standalone")
            .mapIndexed { index, title -> JellyfinCatalogueEntry(
                JellyfinItem("$index", title, false, container = "cbz"), "Book", false) }
        val browse = CatalogueProjector().prepare(CatalogueState(accountScope = "account",
            library = JellyfinView("books", "Comics", "books"),
            view = JellyfinCatalogueView.SERIES, entries = rows + rows.first()), emptySet()).seriesGroups
        val shelf = curatedShelfSeries(rows)
        assertEquals(shelf.map { it.name to it.entries.map { entry -> entry.item.id } },
            browse.map { it.name to it.entries.map { entry -> entry.item.id } })
        assertEquals(listOf("1", "0"), browse.first { it.name == "Example (2024)" }.entries.map { it.item.id })
        assertEquals(3, browse.size)
    }

}
