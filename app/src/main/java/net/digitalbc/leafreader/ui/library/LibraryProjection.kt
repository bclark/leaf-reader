package net.digitalbc.leafreader.ui.library

import net.digitalbc.leafreader.data.archive.ComicSeriesKey
import net.digitalbc.leafreader.data.db.ComicEntity
import net.digitalbc.leafreader.data.db.ReadingListEntity
import net.digitalbc.leafreader.data.db.ReadingListItemEntity

internal data class LibraryProjectionInput(
    val allComics: List<ComicEntity>, val lists: List<ReadingListEntity>,
    val allListItems: List<ReadingListItemEntity>, val query: String, val filter: LibraryFilter,
    val unreadOnly: Boolean = false, val readableIds: Set<Long> = emptySet(),
    val recentlyAdded: Boolean = false,
)

/** LEAF-44: one stack per run, tolerant of spelling variants and one archive missing its volume. */
private fun seriesKeysById(comics: List<ComicEntity>): Map<Long, String?> =
    comics.zip(ComicSeriesKey.keys(comics.map { it.series to it.volume })) { comic, key -> comic.id to key }.toMap()

/** A stack's name doesn't follow recency: the spelling most issues use, then the earliest issue's. */
private fun stackName(group: List<ComicEntity>): String =
    group.filter { !it.series.isNullOrBlank() }.groupBy { it.series!!.trim() }.entries
        .sortedWith(compareByDescending<Map.Entry<String, List<ComicEntity>>> { it.value.size }
            .thenBy { e -> e.value.minOf { it.issueNumber ?: Float.MAX_VALUE } }.thenBy { it.key })
        .firstOrNull()?.key ?: "Series"

/** The comics a Library series stack holds, by the same identity [projectLibrary] groups on. */
internal fun seriesMembers(comics: List<ComicEntity>, seriesName: String, volume: String?): List<ComicEntity> {
    val keys = ComicSeriesKey.keys(comics.map { it.series to it.volume } + (seriesName to volume))
    val target = keys.last() ?: return emptyList()
    return comics.filterIndexed { index, _ -> keys[index] == target }
}

/** Pure row preparation, executed on Default by LibraryViewModel, never by a lazy item. */
internal fun projectLibrary(input: LibraryProjectionInput): List<LibraryItem> = with(input) {
        // Series identity comes from the whole library, so a search can't change which run an issue joins.
        val libraryKeys by lazy { seriesKeysById(allComics) }
        val filteredComics = if (query.isBlank()) {
            allComics
        } else {
            val q = query.trim()
            allComics.filter {
                it.title.contains(q, ignoreCase = true) ||
                (it.series?.contains(q, ignoreCase = true) == true)
            }
        }

        if (recentlyAdded) {
            return filteredComics.asSequence()
                // A Jellyfin copy's local timestamp is its download date, not its addition date.
                .filter { it.source != "jellyfin" && (!unreadOnly || it.isUnread) }
                .sortedWith(compareByDescending<ComicEntity> { it.dateAdded.coerceAtLeast(0L) }
                    .thenBy { it.id })
                .map { LibraryItem.SingleComic(it) }
                .toList()
        }

        val itemsByList = allListItems.groupBy { it.listId }
        val readingListCards = if (filter == LibraryFilter.ALL || filter == LibraryFilter.READING_LISTS) {
            val filteredLists = if (query.isBlank()) {
                lists
            } else {
                lists.filter { it.name.contains(query.trim(), ignoreCase = true) }
            }
            val comicMap = allComics.associateBy { it.id }
            filteredLists.map { list ->
                val listItems = itemsByList[list.id].orEmpty().sortedBy { it.sortOrder }
                val listComics = listItems.mapNotNull { comicMap[it.comicId] }
                LibraryItem.ReadingListItem(
                    readingList = list,
                    previewComics = listComics.take(4),
                    itemCount = listItems.size,
                )
            }
        } else emptyList()

        val projected = when (filter) {
            LibraryFilter.ALL -> {
                val seriesKeys = libraryKeys
                val seriesGroups = filteredComics
                    .filter { seriesKeys[it.id] != null }
                    .groupBy { seriesKeys.getValue(it.id)!! }

                val handledComicIds = mutableSetOf<Long>()
                val items = mutableListOf<LibraryItem>()

                for (comic in filteredComics) {
                    if (comic.id in handledComicIds) continue

                    val seriesKey = seriesKeys[comic.id]

                    val group = if (seriesKey != null) seriesGroups[seriesKey] else null
                    if (group != null && group.size >= 2) {
                        val sortedIssues = group.sortedWith(
                            compareBy<ComicEntity> { it.issueNumber ?: Float.MAX_VALUE }
                                .thenBy { it.title }
                        )
                        val nextIssue = sortedIssues.firstOrNull { it.pageCount > 0 && !it.isCompleted }
                            ?: sortedIssues.first()
                        val completedCount = sortedIssues.count { it.isCompleted }
                        val unreadCount = sortedIssues.count { it.isUnread }

                        items.add(
                            LibraryItem.SeriesStack(
                                seriesName = stackName(group),
                                volume = group.firstNotNullOfOrNull { it.volume },
                                issues = sortedIssues,
                                topCoverComic = nextIssue,
                                totalIssues = sortedIssues.size,
                                unreadIssues = unreadCount,
                                progressFraction = if (sortedIssues.isNotEmpty()) completedCount.toFloat() / sortedIssues.size else 0f,
                            )
                        )
                        for (c in group) handledComicIds.add(c.id)
                    } else {
                        items.add(LibraryItem.SingleComic(comic))
                        handledComicIds.add(comic.id)
                    }
                }
                items + readingListCards
            }
            LibraryFilter.SERIES -> {
                val seriesKeys = libraryKeys
                val seriesGroups = filteredComics
                    .filter { seriesKeys[it.id] != null }
                    .groupBy { seriesKeys.getValue(it.id)!! }

                seriesGroups.values.map { group ->
                    val sortedIssues = group.sortedWith(
                        compareBy<ComicEntity> { it.issueNumber ?: Float.MAX_VALUE }
                            .thenBy { it.title }
                    )
                    val nextIssue = sortedIssues.firstOrNull { it.pageCount > 0 && !it.isCompleted }
                        ?: sortedIssues.first()
                    val completedCount = sortedIssues.count { it.isCompleted }
                    val unreadCount = sortedIssues.count { it.isUnread }

                    LibraryItem.SeriesStack(
                        seriesName = stackName(group),
                        volume = group.firstNotNullOfOrNull { it.volume },
                        issues = sortedIssues,
                        topCoverComic = nextIssue,
                        totalIssues = sortedIssues.size,
                        unreadIssues = unreadCount,
                        progressFraction = if (sortedIssues.isNotEmpty()) completedCount.toFloat() / sortedIssues.size else 0f,
                    )
                }.sortedBy { it.seriesName.lowercase() }
            }
            LibraryFilter.READING_LISTS -> readingListCards
            LibraryFilter.OFFLINE -> filteredComics.filter { it.id in readableIds }
                .map { LibraryItem.SingleComic(it) }
        }
        if (!unreadOnly) projected else projected.mapNotNull { item ->
            when (item) {
                is LibraryItem.SingleComic -> item.takeIf { it.comic.isUnread }
                is LibraryItem.SeriesStack -> item.issues.filter { it.isUnread }
                    .takeIf { it.isNotEmpty() }?.let { issues ->
                        item.copy(issues = issues, topCoverComic = issues.first(),
                            totalIssues = issues.size, unreadIssues = issues.size)
                    }
                is LibraryItem.ReadingListItem -> item
            }
        }

}
