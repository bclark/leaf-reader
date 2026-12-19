package net.digitalbc.leafreader.data.archive

/**
 * Local series identity for Library → Series stacks (LEAF-44).
 *
 * Normalizes spelling only: case, dash and punctuation variants, and spacing. Words, years and
 * volume numbers are kept, so distinct runs that share a name stay apart.
 */
object ComicSeriesKey {
    private val separators = Regex("""[\-\u2010-\u2015\u2212_:;.,/\\!?·•]+""")
    private val apostrophes = Regex("""['\u2018\u2019\u02BC`]""")
    private val spaces = Regex("""\s+""")
    private val digits = Regex("""\d+""")

    /** Spelling-insensitive series name, or null when there is no usable name. */
    fun series(name: String?): String? {
        val trimmed = name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return trimmed.lowercase()
            .replace(apostrophes, "")
            .replace("&", " and ")
            .replace(separators, " ")
            .replace(spaces, " ")
            .trim()
            .ifEmpty { null }
    }

    /** "Vol. 2", "Vol 02", "v2" and "2" are one volume; a year-style volume stays its own number. */
    fun volume(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return digits.find(trimmed)?.value?.trimStart('0')?.ifEmpty { "0" } ?: trimmed.lowercase()
    }

    /**
     * Group keys aligned with [entries] (series, volume): null where an entry has no series.
     *
     * An entry with no volume joins its series' volume when that series has exactly one known
     * volume, so one archive missing `<Volume>` does not split a run. With several known volumes
     * the entry stays apart rather than guess which run it belongs to.
     */
    fun keys(entries: List<Pair<String?, String?>>): List<String?> {
        val normalized = entries.map { (series, volume) -> series(series)?.let { it to volume(volume) } }
        val knownVolumes = normalized.filterNotNull().filter { it.second != null }
            .groupBy({ it.first }, { it.second!! }).mapValues { it.value.toSet() }
        return normalized.map { entry ->
            entry?.let { (series, volume) ->
                val resolved = volume ?: knownVolumes[series]?.singleOrNull()
                "${series.length}:$series|${resolved.orEmpty()}"
            }
        }
    }
}
