package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinSeries
import net.digitalbc.leafreader.data.jellyfin.JellyfinSeriesGroup

private val numberedIssueTitle = Regex("""^(.+?)\s+#(\d+(?:\.\d+)?)(?=$|[\s.(])""")

private fun JellyfinCatalogueEntry.runFolder() = folder?.takeIf {
    it.id == item.parentId && it.id != it.libraryId
}

/** Match Browse Jellyfin: explicit series IDs, then verified run folders, then metadata. */
internal fun curatedShelfSeries(entries: List<JellyfinCatalogueEntry>): List<JellyfinSeriesGroup> =
    entries.sortedBy { it.item.name.lowercase() }.groupBy { entry ->
        val metadata = JellyfinSeries.key("", "", "", entry)?.let { "metadata:$it" }
        metadata?.takeIf { !entry.seriesId.isNullOrBlank() }
            ?: entry.runFolder()?.let { "folder:${it.libraryId.length}:${it.libraryId}:${it.id}" }
            ?: metadata
            ?: numberedIssueTitle.find(entry.item.name.trim())?.groupValues?.get(1)?.let { "title:${it.lowercase()}" }
            ?: "issue:${entry.item.id}"
    }.map { (key, issues) ->
        val first = issues.first()
        val name = when {
            key.startsWith("folder:") -> first.runFolder()!!.name
            key.startsWith("metadata:") -> first.item.seriesName!!.trim()
            key.startsWith("title:") -> numberedIssueTitle.find(first.item.name.trim())!!.groupValues[1]
            else -> first.item.name
        }
        val ordered = issues.map { entry ->
            if (entry.issueNumber != null) entry else entry.copy(
                issueNumber = numberedIssueTitle.find(entry.item.name.trim())?.groupValues?.get(2)?.toDoubleOrNull(),
            )
        }.sortedWith(JellyfinSeries.order)
        JellyfinSeriesGroup(key, name, ordered)
    }
