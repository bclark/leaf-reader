package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.db.ReadingListEntity
import org.junit.Assert.*
import org.junit.Test

class LibraryProjectionTest {
    private fun comic(id: Long, page: Int, series: String? = null) = ComicEntity(
        id = id, title = "Book $id", filePath = "comic-$id", coverPath = null, format = "cbz",
        pageCount = 20, lastPage = page, series = series, dateAdded = 0, lastOpened = 0)

    @Test fun offlineRequiresReadableCopyAndUnreadRemainsIndependentAcrossViews() {
        val input = LibraryProjectionInput(listOf(comic(1, 0), comic(2, 5), comic(3, 0)),
            emptyList(), emptyList(), "", LibraryFilter.OFFLINE, readableIds = setOf(1, 2))
        assertEquals(listOf(1L, 2L), projectLibrary(input).map { (it as LibraryItem.SingleComic).comic.id })
        assertEquals(listOf(1L), projectLibrary(input.copy(unreadOnly = true))
            .map { (it as LibraryItem.SingleComic).comic.id })
        assertEquals(listOf(1L, 3L), projectLibrary(input.copy(filter = LibraryFilter.ALL, unreadOnly = true))
            .map { (it as LibraryItem.SingleComic).comic.id })
        assertTrue(projectLibrary(input.copy(query = "Book 3")).isEmpty())
    }

    @Test fun unreadKeepsSeriesIdentityAndEmptyListsAccessible() {
        val input = LibraryProjectionInput(listOf(comic(1, 0, "Run"), comic(2, 19, "Run")),
            listOf(ReadingListEntity(1, "Empty list")), emptyList(), "", LibraryFilter.ALL, unreadOnly = true)
        val rows = projectLibrary(input)
        val series = rows.filterIsInstance<LibraryItem.SeriesStack>().single()
        assertEquals("Run", series.seriesName)
        assertEquals(listOf(1L), series.issues.map { it.id })
        assertEquals(0, rows.filterIsInstance<LibraryItem.ReadingListItem>().single().itemCount)
        assertEquals(series, projectLibrary(input.copy(filter = LibraryFilter.SERIES)).single())
        assertEquals(1, projectLibrary(input.copy(filter = LibraryFilter.READING_LISTS)).size)
    }
    @Test fun recentlyAddedUsesImportDateWithoutChangingDefaultOrIncludingDownloads() {
        val rows = listOf(
            comic(5, 0).copy(dateAdded = 0, lastOpened = 600),
            comic(4, 19).copy(dateAdded = 50, lastOpened = 100),
            comic(2, 0).copy(dateAdded = 50, lastOpened = 0, source = "smb"),
            comic(3, 0).copy(dateAdded = 90, lastOpened = 0, source = "jellyfin"),
            comic(1, 0).copy(dateAdded = 5, lastOpened = 900),
        )
        val input = LibraryProjectionInput(rows, emptyList(), emptyList(), "", LibraryFilter.ALL)
        fun ids(input: LibraryProjectionInput) =
            projectLibrary(input).filterIsInstance<LibraryItem.SingleComic>().map { it.comic.id }

        assertEquals(listOf(5L, 4L, 2L, 3L, 1L), ids(input))
        assertEquals(listOf(2L, 4L, 1L, 5L), ids(input.copy(recentlyAdded = true)))
        assertEquals(listOf(2L, 1L, 5L), ids(input.copy(recentlyAdded = true, unreadOnly = true)))
        assertEquals(listOf(1L), ids(input.copy(recentlyAdded = true, query = "Book 1")))
    }

    // LEAF-44 synthetic fixture: issue 3's archive spells the run differently and omits <Volume>.
    @Test fun aRunWithMixedMetadataIsOneOrderedStackAndDetailMatchesIt() {
        val comics = listOf(
            comic(1, 0, "Night Runner-Man").copy(volume = "Vol. 1", issueNumber = 1f),
            comic(3, 0, "Night Runner Man").copy(volume = null, issueNumber = 3f, lastPage = 7),
            comic(2, 19, "night runner–man").copy(volume = "Vol 01", issueNumber = 2f),
        )
        val input = LibraryProjectionInput(comics, emptyList(), emptyList(), "", LibraryFilter.SERIES)
        val stack = projectLibrary(input).single() as LibraryItem.SeriesStack
        assertEquals(listOf(1L, 2L, 3L), stack.issues.map { it.id })
        assertEquals(7, stack.issues.last().lastPage)
        assertEquals("Vol. 1", stack.volume)
        // The name follows the spelling most issues use, not whichever issue was opened last.
        assertEquals("Night Runner-Man", stack.seriesName)
        assertEquals("Night Runner-Man", (projectLibrary(input.copy(allComics = comics.reversed())).single() as LibraryItem.SeriesStack).seriesName)
        assertEquals(stack, projectLibrary(input.copy(filter = LibraryFilter.ALL)).single())
        assertEquals(setOf(1L, 2L, 3L), seriesMembers(comics, stack.seriesName, stack.volume).map { it.id }.toSet())
    }

    @Test fun sameNamedRunsWithDifferentVolumesOrYearsStaySeparate() {
        val comics = listOf(
            comic(1, 0, "Night Runner").copy(volume = "Vol. 1", issueNumber = 1f),
            comic(2, 0, "Night Runner").copy(volume = "Vol. 1", issueNumber = 2f),
            comic(3, 0, "Night Runner").copy(volume = "Vol. 2", issueNumber = 1f),
            comic(4, 0, "Night Runner").copy(volume = "Vol. 2", issueNumber = 2f),
            comic(5, 0, "Night Runner").copy(volume = null, issueNumber = 9f),
            comic(6, 0, "Night Runner (2024)").copy(issueNumber = 1f),
            comic(7, 0, "Night Runner (2024)").copy(issueNumber = 2f),
        )
        val rows = projectLibrary(LibraryProjectionInput(comics, emptyList(), emptyList(), "", LibraryFilter.SERIES))
        assertEquals(setOf(setOf(1L, 2L), setOf(3L, 4L), setOf(5L), setOf(6L, 7L)),
            rows.map { (it as LibraryItem.SeriesStack).issues.map { c -> c.id }.toSet() }.toSet())
        assertEquals(setOf(1L, 2L), seriesMembers(comics, "Night Runner", "Vol. 1").map { it.id }.toSet())
    }

    @Test fun searchDoesNotChangeWhichRunAVolumelessIssueJoins() {
        val comics = listOf(
            comic(1, 0, "Night Runner").copy(title = "Alpha 1", volume = "Vol. 1", issueNumber = 1f),
            comic(2, 0, "Night Runner").copy(title = "Beta 2", volume = "Vol. 2", issueNumber = 1f),
            comic(3, 0, "Night Runner").copy(title = "Alpha 9", volume = null, issueNumber = 9f),
        )
        // Search hides volume 2; issue 9 must not join volume 1 because of it.
        val visible = projectLibrary(LibraryProjectionInput(comics, emptyList(), emptyList(), "Alpha", LibraryFilter.SERIES))
            .map { (it as LibraryItem.SeriesStack).issues.map { c -> c.id }.toSet() }.toSet()
        assertEquals(setOf(setOf(1L), setOf(3L)), visible)
        assertEquals(setOf(3L), seriesMembers(comics, "Night Runner", null).map { it.id }.toSet())
    }
}
