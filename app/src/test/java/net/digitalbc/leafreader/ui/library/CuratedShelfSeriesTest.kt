package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinFolderIdentity
import net.digitalbc.leafreader.data.jellyfin.JellyfinItem
import org.junit.Assert.assertEquals
import org.junit.Test

class CuratedShelfSeriesTest {
    private fun issue(id: String, title: String, series: String? = null, seriesId: String? = null) =
        JellyfinCatalogueEntry(JellyfinItem(id, title, false, "cbz", seriesName = series),
            "Book", false, seriesId = seriesId)

    @Test fun numberedTitlesFromJellyfinFormOneStackInIssueOrder() {
        val issues = listOf(4, 1, 3, 2).map { n -> issue(n.toString(), "Absolute Batman (2024) #00$n") }
        val group = curatedShelfSeries(issues).single()
        assertEquals("Absolute Batman (2024)", group.name)
        assertEquals(listOf("1", "2", "3", "4"), group.entries.map { it.item.id })
    }

    @Test fun differentRunsAndUnnumberedTitlesStaySeparate() {
        val issues = listOf(
            issue("1", "Example (2024) #001"), issue("2", "Example (2025) #001"),
            issue("3", "Unnumbered example"), issue("4", "Unnumbered example"),
            issue("5", "Example #1", "Example", "run-a"), issue("6", "Example #2", "Example", "run-b"),
        )
        assertEquals(6, curatedShelfSeries(issues).size)
    }
    @Test fun verifiedFolderGroupsExistingCollectedVolumesLikeBrowseJellyfin() {
        val folder = JellyfinFolderIdentity("spawn", "Gunslinger Spawn", "books")
        val volumes = listOf(3, 1, 2).map { n ->
            issue(n.toString(), "Gunslinger Spawn - Vol. 0$n", "Gunslinger Spawn").let {
                it.copy(item = it.item.copy(parentId = folder.id), folder = folder, volumeNumber = n)
            }
        }
        val group = curatedShelfSeries(volumes).single()
        assertEquals("Gunslinger Spawn", group.name)
        assertEquals(listOf("1", "2", "3"), group.entries.map { it.item.id })
    }

    @Test fun folderNamesDoNotMergeDifferentRunsAndExplicitSeriesWins() {
        fun entry(id: String, folderId: String, parent: String = folderId, seriesId: String? = null) =
            issue(id, "Same name - Vol. 01", "Same name", seriesId).let {
                it.copy(item = it.item.copy(parentId = parent),
                    folder = JellyfinFolderIdentity(folderId, "Same name", "books"))
            }
        val groups = curatedShelfSeries(listOf(
            entry("1", "a"), entry("2", "a"), entry("3", "b"), entry("4", "a", parent = "books"),
            entry("5", "a", seriesId = "explicit"), entry("6", "b", seriesId = "explicit"),
        ))
        assertEquals(setOf(setOf("1", "2"), setOf("3"), setOf("4"), setOf("5", "6")),
            groups.map { g -> g.entries.map { it.item.id }.toSet() }.toSet())
    }
}
