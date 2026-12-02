package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinSeries
import net.digitalbc.leafreader.data.jellyfin.JellyfinSeriesGroup

private val numberedIssueTitle = Regex("""^(.+?)\s+#(\d+(?:\.\d+)?)(?=$|[\s.(])""")

private fun JellyfinCatalogueEntry.runFolder(libraryId: String?) = folder?.takeIf {
    it.id == item.parentId && it.id != it.libraryId && (libraryId == null || it.libraryId == libraryId)
}

/** Android Browse and shelf policy: explicit series, verified folders, metadata, then numbered titles. */
internal fun curatedShelfSeries(entries: List<JellyfinCatalogueEntry>, libraryId: String? = null): List<JellyfinSeriesGroup> =
    entries.distinctBy { it.item.id }.sortedBy { it.item.name.lowercase() }.groupBy { entry ->
        val metadata = JellyfinSeries.key("", "", "", entry)?.let { "metadata:$it" }
        metadata?.takeIf { !entry.seriesId.isNullOrBlank() }
            ?: entry.runFolder(libraryId)?.let { "folder:${it.libraryId.length}:${it.libraryId}:${it.id}" }
            ?: metadata
            ?: numberedIssueTitle.find(entry.item.name.trim())?.groupValues?.get(1)?.let { "title:${it.lowercase()}" }
            ?: "issue:${entry.item.id}"
    }.map { (key, issues) ->
        val first = issues.first()
        val name = when {
            key.startsWith("folder:") -> first.runFolder(libraryId)!!.name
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

/** A filter or removal may empty a series; its navigation identity remains until Back. */
internal fun selectedSavedSeries(groups: List<JellyfinSeriesGroup>, key: String?, fallbackName: String): JellyfinSeriesGroup? =
    key?.let { selected -> groups.firstOrNull { it.key == selected } ?: JellyfinSeriesGroup(selected, fallbackName, emptyList()) }

internal data class ShelfReadingStatus(val completed: Boolean, val started: Boolean, val fraction: Float?, val known: Boolean)

internal fun shelfReadingStatus(entry: JellyfinCatalogueEntry, local: net.digitalbc.leafreader.data.db.ComicEntity?): ShelfReadingStatus {
    if (local != null) return ShelfReadingStatus(local.isCompleted, local.lastPage > 0 && !local.isCompleted,
        if (local.pageCount > 0) ((local.lastPage + 1f) / local.pageCount).coerceIn(0f, 1f) else null, true)
    val fraction = entry.playedPercentage?.takeIf { it.isFinite() && it > 0 && it < 100 }?.div(100)?.toFloat()
    val started = entry.played != true && (entry.item.playbackPositionTicks > 0 || fraction != null || entry.playedPercentage == 100.0)
    return ShelfReadingStatus(entry.played == true, started, fraction, entry.played != null || started)
}
