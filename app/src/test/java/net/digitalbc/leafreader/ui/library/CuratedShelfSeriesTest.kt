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

    // LEAF-44 synthetic fixtures: one issue of a run carries weaker evidence than its siblings.
    @Test fun anIssueWithoutSeriesIdJoinsItsVerifiedFolderRun() {
        val folder = JellyfinFolderIdentity("runner", "Night Runner", "books")
        val issues = listOf(1, 2, 3).map { n ->
            issue(n.toString(), "Night Runner #$n", "Night Runner", seriesId = "run".takeIf { n != 3 }).let {
                it.copy(item = it.item.copy(parentId = folder.id), folder = folder, issueNumber = n.toDouble())
            }
        }
        val group = curatedShelfSeries(issues).single()
        assertEquals("Night Runner", group.name)
        assertEquals(listOf("1", "2", "3"), group.entries.map { it.item.id })
    }

    @Test fun aNumberedTitleJoinsTheOnlyRunWithItsName() {
        val issues = listOf(
            issue("1", "Night Runner-Man #1", "Night Runner-Man", "run"),
            issue("2", "Night Runner-Man #2", "Night Runner-Man", "run"),
            issue("3", "Night Runner Man #3"),
        )
        val group = curatedShelfSeries(issues).single()
        assertEquals(listOf("1", "2", "3"), group.entries.map { it.item.id })
    }

    @Test fun weakerEvidenceStaysApartWhenTheRunIsAmbiguous() {
        val folder = JellyfinFolderIdentity("mixed", "Mixed", "books")
        fun inFolder(e: net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry) =
            e.copy(item = e.item.copy(parentId = folder.id), folder = folder)
        val issues = listOf(
            issue("1", "Example #1", "Example", "run-a"), issue("2", "Example #1", "Example", "run-b"),
            issue("3", "Example #2"),
            inFolder(issue("4", "Alpha #1", "Alpha", "alpha")), inFolder(issue("5", "Beta #1", "Beta", "beta")),
            inFolder(issue("6", "Alpha #2", "Alpha")),
            inFolder(issue("7", "Gamma #1", "Gamma", "gamma")).let { it.copy(folder = JellyfinFolderIdentity("g", "G", "books"), item = it.item.copy(parentId = "g")) },
            inFolder(issue("8", "Delta #1", "Delta")).let { it.copy(folder = JellyfinFolderIdentity("g", "G", "books"), item = it.item.copy(parentId = "g")) },
        )
        val groups = curatedShelfSeries(issues).associate { g -> g.entries.map { it.item.id }.toSet() to g.name }
        assertEquals(setOf(setOf("1"), setOf("2"), setOf("3"), setOf("4"), setOf("5"), setOf("6"), setOf("7"), setOf("8")),
            groups.keys)
    }

    @Test fun anUnreadFilterKeepsTheRunKeyOfTheWholeShelf() {
        val folder = JellyfinFolderIdentity("runner", "Night Runner", "books")
        val shelf = listOf(1, 2, 3).map { n ->
            issue(n.toString(), "Night Runner #$n", "Night Runner", seriesId = "run".takeIf { n == 1 }).let {
                it.copy(item = it.item.copy(parentId = folder.id), folder = folder, issueNumber = n.toDouble(),
                    played = n == 1)
            }
        }
        val unread = shelf.filter { it.played == false }
        val visible = curatedShelfSeries(unread, universe = shelf).single()
        assertEquals(listOf("2", "3"), visible.entries.map { it.item.id })
        assertEquals(curatedShelfSeries(shelf).single().key, visible.key)
        assertEquals(visible.entries, selectedSavedSeries(curatedShelfSeries(shelf), visible.key, "")!!.entries
            .filter { it.played == false })
    }

    @Test fun aDifferentNumberedTitleInTheFolderDoesNotAdoptItsRun() {
        val folder = JellyfinFolderIdentity("mixed", "Mixed", "books")
        fun inFolder(e: net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry) =
            e.copy(item = e.item.copy(parentId = folder.id), folder = folder)
        val issues = listOf(
            inFolder(issue("1", "Alpha #1", "Alpha", "alpha")),
            inFolder(issue("2", "Beta #1")),
            inFolder(issue("3", "Alpha (2024) #1")),
            inFolder(issue("4", "Alpha #2")),
        )
        assertEquals(setOf(setOf("1", "4"), setOf("2", "3")),
            curatedShelfSeries(issues).map { g -> g.entries.map { it.item.id }.toSet() }.toSet())
    }

    @Test fun aNumberedTitleWithADifferentSeriesIdKeepsItsOwnRun() {
        val issues = listOf(
            issue("1", "Alpha #1", "Alpha", "run-a"), issue("2", "Alpha #2", "Alpha", "run-a"),
            issue("3", "Alpha #1", seriesId = "run-b"), issue("4", "Alpha #3", seriesId = "run-a"),
        )
        assertEquals(setOf(setOf("1", "2", "4"), setOf("3")),
            curatedShelfSeries(issues).map { g -> g.entries.map { it.item.id }.toSet() }.toSet())
    }

    @Test fun aFolderIssueWithADifferentSeriesIdKeepsItsOwnRun() {
        val folder = JellyfinFolderIdentity("alpha", "Alpha", "books")
        fun inFolder(e: net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry) =
            e.copy(item = e.item.copy(parentId = folder.id), folder = folder)
        val issues = listOf(
            inFolder(issue("1", "Alpha #1", "Alpha", "run-a")),
            inFolder(issue("2", "Alpha #2", seriesId = "run-b")),
            inFolder(issue("3", "Alpha #3")),
        )
        val groups = curatedShelfSeries(issues).map { g -> g.entries.map { it.item.id }.toSet() }.toSet()
        assertEquals(setOf(setOf("1", "3"), setOf("2")), groups)
    }

    @Test fun aNumberedTitleWithADifferentSeriesNameKeepsItsOwnStack() {
        val issues = listOf(
            issue("1", "Alpha #1", "Alpha", "run-a"),
            issue("2", "Alpha #2", "Beta"),
        )
        assertEquals(setOf(setOf("1"), setOf("2")),
            curatedShelfSeries(issues).map { g -> g.entries.map { it.item.id }.toSet() }.toSet())
    }

    @Test fun aNumberedTitleWithADifferentVolumeKeepsItsOwnStack() {
        val issues = listOf(
            issue("1", "Alpha #1", "Alpha").copy(volumeNumber = 1),
            issue("2", "Alpha #2").copy(volumeNumber = 2),
            issue("3", "Alpha #3").copy(volumeNumber = 1),
            issue("4", "Alpha #4"),
        )
        assertEquals(setOf(setOf("1", "3", "4"), setOf("2")),
            curatedShelfSeries(issues).map { g -> g.entries.map { it.item.id }.toSet() }.toSet())
    }
}
