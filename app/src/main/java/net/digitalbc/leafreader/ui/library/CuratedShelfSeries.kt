package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.archive.ComicSeriesKey
import net.digitalbc.leafreader.data.jellyfin.JellyfinCatalogueEntry
import net.digitalbc.leafreader.data.jellyfin.JellyfinSeries
import net.digitalbc.leafreader.data.jellyfin.JellyfinSeriesGroup

private val numberedIssueTitle = Regex("""^(.+?)\s+#(\d+(?:\.\d+)?)(?=$|[\s.(])""")

private fun JellyfinCatalogueEntry.runFolder(libraryId: String?) = folder?.takeIf {
    it.id == item.parentId && it.id != it.libraryId && (libraryId == null || it.libraryId == libraryId)
}

/**
 * Android Browse and shelf policy: explicit series, verified folders, metadata, then numbered titles.
 * Run identity is resolved over [universe] (the unfiltered shelf or page) and only [entries] are
 * returned, so an Unread or search filter can't move an issue to another run or change a stack's key.
 */
internal fun curatedShelfSeries(
    entries: List<JellyfinCatalogueEntry>,
    libraryId: String? = null,
    universe: List<JellyfinCatalogueEntry> = entries,
): List<JellyfinSeriesGroup> {
    val distinct = (universe + entries).distinctBy { it.item.id }.sortedBy { it.item.name.lowercase() }
    val shown = entries.mapTo(HashSet()) { it.item.id }
    fun metadataKey(entry: JellyfinCatalogueEntry) = JellyfinSeries.key("", "", "", entry)?.let { "metadata:$it" }
    fun titleName(entry: JellyfinCatalogueEntry) = numberedIssueTitle.find(entry.item.name.trim())?.groupValues?.get(1)
    val primary = distinct.associate { entry ->
        val metadata = metadataKey(entry)
        entry.item.id to (metadata?.takeIf { !entry.seriesId.isNullOrBlank() }
            ?: entry.runFolder(libraryId)?.let { "folder:${it.libraryId.length}:${it.libraryId}:${it.id}" }
            ?: metadata
            ?: titleName(entry)?.let { "title:${ComicSeriesKey.series(it) ?: it.lowercase()}" }
            ?: "issue:${entry.item.id}")
    }
    fun displayName(key: String, first: JellyfinCatalogueEntry) = when {
        key.startsWith("folder:") -> first.runFolder(libraryId)!!.name
        key.startsWith("metadata:") -> first.item.seriesName!!.trim()
        key.startsWith("title:") -> titleName(first)!!
        else -> first.item.name
    }
    val firstByKey = distinct.groupBy { primary.getValue(it.item.id) }.mapValues { it.value.first() }
    // LEAF-44: a run's issues can carry mixed evidence (one without SeriesId, a partial name). Join a
    // weaker key to a stronger run only when exactly one candidate fits; otherwise keep it apart.
    // A folder adopts an explicit run only when that run lives in this folder alone.
    val explicit = distinct.filter { !it.seriesId.isNullOrBlank() && metadataKey(it) != null }
    val foldersByRun = explicit.groupBy({ primary.getValue(it.item.id) }, { it.runFolder(libraryId)?.id })
        .mapValues { it.value.toSet() }
    val runBySeriesIdInFolder = explicit
        .mapNotNull { entry -> entry.runFolder(libraryId)?.let { it.id to primary.getValue(entry.item.id) } }
        .groupBy({ it.first }, { it.second }).mapValues { (folder, runs) ->
            runs.toSet().singleOrNull()?.takeIf { foldersByRun[it] == setOf(folder) }
        }
    val strongByName = firstByKey.filterKeys { it.startsWith("folder:") || it.startsWith("metadata:") }
        .entries.groupBy({ ComicSeriesKey.series(displayName(it.key, it.value)) }, { it.key })
    // Any name the issue carries (series name, else a numbered-title prefix) must agree with the run;
    // only an issue with no name evidence at all relies on the folder alone.
    fun sameName(entry: JellyfinCatalogueEntry, key: String): Boolean {
        val own = entry.item.seriesName?.takeIf { it.isNotBlank() } ?: titleName(entry) ?: return true
        return ComicSeriesKey.series(own) == ComicSeriesKey.series(displayName(key, firstByKey.getValue(key)))
    }
    // A SeriesId the issue carries is run identity: no folder or name evidence overrides a different one.
    fun sameSeriesId(entry: JellyfinCatalogueEntry, key: String) =
        entry.seriesId.isNullOrBlank() || firstByKey.getValue(key).seriesId == entry.seriesId
    // A metadata run without a SeriesId is told apart by its volume, so a different volume can't join it.
    fun sameVolume(entry: JellyfinCatalogueEntry, key: String): Boolean {
        val run = firstByKey.getValue(key)
        return !key.startsWith("metadata:") || !run.seriesId.isNullOrBlank() ||
            entry.volumeNumber == null || entry.volumeNumber == run.volumeNumber
    }
    val resolved = distinct.associate { entry ->
        val key = primary.getValue(entry.item.id)
        val strongSeriesId = key.startsWith("metadata:") && !entry.seriesId.isNullOrBlank()
        val folderRun = if (strongSeriesId) null else entry.runFolder(libraryId)
            ?.let { runBySeriesIdInFolder[it.id] }?.takeIf { sameName(entry, it) && sameSeriesId(entry, it) }
        // A volume-only metadata key stays as JellyfinSeries chose it; only a numbered title is weak.
        val namedRun = if (!key.startsWith("title:")) null else strongByName[ComicSeriesKey.series(displayName(key, firstByKey.getValue(key)))]
            ?.distinct()?.singleOrNull()?.takeIf { it != key }
            ?.takeIf { sameName(entry, it) && sameSeriesId(entry, it) && sameVolume(entry, it) }
        entry.item.id to (folderRun ?: namedRun ?: key)
    }
    return distinct.filter { it.item.id in shown }.groupBy { resolved.getValue(it.item.id) }.map { (key, issues) ->
        val name = displayName(key, firstByKey[key] ?: issues.first())
        val ordered = issues.map { entry ->
            if (entry.issueNumber != null) entry else entry.copy(
                issueNumber = numberedIssueTitle.find(entry.item.name.trim())?.groupValues?.get(2)?.toDoubleOrNull(),
            )
        }.sortedWith(JellyfinSeries.order)
        JellyfinSeriesGroup(key, name, ordered)
    }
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
