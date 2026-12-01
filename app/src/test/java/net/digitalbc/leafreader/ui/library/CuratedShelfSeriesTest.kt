package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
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
}
