package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import org.junit.Assert.*
import org.junit.Test

class SavedSeriesStateTest {
    private fun entry(id: String, played: Boolean?) = JellyfinCatalogueEntry(
        JellyfinItem(id, "QA Series #$id", false, container = "cbz", seriesName = "QA Series"), "Book", played)
    private fun copy(page: Int) = ComicEntity(id = 1, title = "QA", filePath = "/qa.cbz", coverPath = null,
        format = "cbz", pageCount = 10, lastPage = page, dateAdded = 0, lastOpened = 0)

    @Test fun filteringEveryIssueDoesNotLoseSeriesIdentity() {
        val groups = curatedShelfSeries(listOf(entry("1", true), entry("2", true)))
        val selected = selectedSavedSeries(groups, groups.single().key, "QA Series")!!
        assertEquals(groups.single().key, selected.key)
        assertTrue(selected.entries.filter { it.played == false }.isEmpty())
        assertEquals(2, selected.entries.size)
    }
    @Test fun removingLastSavedIssueRetainsEmptyDestinationAndBackContext() {
        val selected = selectedSavedSeries(emptyList(), "saved-key", "QA Series")!!
        assertEquals("saved-key", selected.key)
        assertEquals("QA Series", selected.name)
        assertTrue(selected.entries.isEmpty())
        assertNull(selectedSavedSeries(emptyList(), null, ""))
    }
    @Test fun localReadingStateWinsOverStaleRemoteStateInBothDirections() {
        assertTrue(shelfReadingStatus(entry("1", false), copy(9)).completed)
        val unread = shelfReadingStatus(entry("1", true), copy(0))
        assertFalse(unread.completed)
        assertFalse(unread.started)
        val started = shelfReadingStatus(entry("1", true), copy(4))
        assertTrue(started.started)
        assertEquals(.5f, started.fraction!!, .001f)
        assertTrue(started.known)
    }
    @Test fun unknownRemoteStatusIsNotFabricatedAsUnread() {
        assertFalse(shelfReadingStatus(entry("1", null), null).known)
    }
}
