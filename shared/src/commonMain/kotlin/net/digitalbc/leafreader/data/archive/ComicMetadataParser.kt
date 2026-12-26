package net.digitalbc.leafreader.data.archive

/**
 * Metadata extracted from a comic archive (via ComicInfo.xml or parsed filename).
 */
data class ComicMetadata(
    val series: String? = null,
    val volume: String? = null,
    val issueNumber: Float? = null,
    val year: Int? = null,
    val title: String? = null,
)

object ComicMetadataParser {

    /** Reader-only fallback for release filenames; never rewrites stored metadata or archive names. */
    fun readerTitle(filename: String, series: String?, issueNumber: String?, preserveSeries: Boolean): String {
        val base = filename.substringBeforeLast('.', filename)
        val readable = base.replace(Regex("""\([^)]*\)|\[[^]]*]"""), " ")
            .replace(Regex("""([a-z])([A-Z])"""), "$1 $2")
            .replace(Regex("""([A-Z])([A-Z][a-z])"""), "$1 $2")
            .trim().replace(Regex("""(?<=[A-Za-z])(\d+(?:\.\d+)?)$"""), " $1")
        val inferred = parseFilename("$readable.cbz")
        val issue = issueNumber?.toFloatOrNull()?.takeIf { it.isFinite() } ?: inferred.issueNumber
        val supplied = series?.trim()?.takeIf { it.isNotEmpty() }
        val looksLikeFilename = supplied != null && supplied == parseFilename(filename).series && (supplied.any { it == '(' || it == '[' } || Regex("""[A-Za-z]\d+$""").containsMatchIn(supplied))
        val name = supplied?.takeIf { preserveSeries || issueNumber != null || !looksLikeFilename }
            ?: inferred.series ?: readable.ifBlank { base }
        return if (issue != null) "$name #${issue.toString().removeSuffix(".0")}" else name
    }


    /**
     * Import metadata, filled field by field (LEAF-44): the archive's ComicInfo.xml first, then the
     * server's series name, then the release filename, then the display title. A partial
     * ComicInfo record no longer leaves series, volume or issue empty when the filename has them.
     */
    fun resolveImport(
        archive: ComicMetadata?,
        filename: String?,
        title: String,
        remoteSeries: String? = null,
    ): ComicMetadata {
        val fromFile = filename?.takeIf { it.isNotBlank() }?.let(::parseFilename)
        val fromTitle = parseFilename(title)
        val remote = remoteSeries?.trim()?.takeIf { it.isNotEmpty() }
        return ComicMetadata(
            series = archive?.series ?: remote ?: fromFile?.series ?: fromTitle.series,
            volume = archive?.volume ?: fromFile?.volume ?: fromTitle.volume,
            issueNumber = archive?.issueNumber ?: fromFile?.issueNumber ?: fromTitle.issueNumber,
            year = archive?.year ?: fromFile?.year ?: fromTitle.year,
            title = archive?.title ?: fromTitle.title,
        )
    }

    /**
     * Parses a comic filename into structured metadata as a heuristic fallback.
     * Handles common patterns like:
     * - "Deadpool (2016) 001.cbz" -> series: "Deadpool", year: 2016, issueNumber: 1f
     * - "Deadpool v2 004.cbr" -> series: "Deadpool", volume: "v2", issueNumber: 4f
     * - "The Punisher Vol 2 #03.cbz" -> series: "The Punisher", volume: "Vol 2", issueNumber: 3f
     * - "Saga 015.cbz" -> series: "Saga", issueNumber: 15f
     * - "Batman - The Killing Joke.cbz" -> title / series: "Batman - The Killing Joke"
     */
    fun parseFilename(filename: String): ComicMetadata {
        val base = filename.substringBeforeLast('.', filename).trim()
        if (base.isEmpty()) return ComicMetadata()

        // 1. Extract year if present in parentheses e.g. (2016), (1998)
        val yearRegex = Regex("""\((19\d\d|20\d\d)\)""")
        val yearMatch = yearRegex.find(base)
        val year = yearMatch?.groupValues?.get(1)?.toIntOrNull()
        var clean = if (yearMatch != null) {
            base.removeRange(yearMatch.range).trim()
        } else {
            base
        }

        // 2. Extract volume if present e.g. "Vol 2", "Vol. 2", "v2", "Volume 3", "(Vol 2)"
        val volumeRegex = Regex("""(?i)(?:\(?\b(?:vol\.?|volume|v)\s*(\d+)\)?)""")
        val volumeMatch = volumeRegex.find(clean)
        val volume = volumeMatch?.let {
            val num = it.groupValues[1]
            "Vol. $num"
        }
        if (volumeMatch != null) {
            clean = clean.removeRange(volumeMatch.range).trim()
        }

        // 3. Extract issue number e.g. "#03", "#3.5", "001", "015", " 12 "
        // Look for '#' followed by numbers, or trailing numbers at the end of string or before delimiters
        val issueRegex = Regex("""(?:#\s*|(?<=\s))(\d+(?:\.\d+)?)(?:\s*(?:of\s*\d+|\([^\)]*\))|\s*$)""")
        val issueMatch = issueRegex.find(clean)

        var issueNumber: Float? = null
        var series: String? = null

        if (issueMatch != null) {
            issueNumber = issueMatch.groupValues[1].toFloatOrNull()
            series = clean.substring(0, issueMatch.range.first)
                .trim('-', ' ', '_', '#')
                .trim()
        }

        // If series couldn't be cleanly separated, use clean string
        if (series.isNullOrBlank()) {
            series = clean.trim('-', ' ', '_').trim()
        }

        // Normalize series: collapse multiple spaces/underscores
        series = series.replace(Regex("""[_\s]+"""), " ").trim()

        return ComicMetadata(
            series = series.ifBlank { null },
            volume = volume,
            issueNumber = issueNumber,
            year = year,
            title = base,
        )
    }

    /**
     * Parses ComicInfo.xml content (UTF-8 string).
     * Extracts <Series>, <Volume>, <Number>, <Year>, <Title>.
     */
    fun parseComicInfoXml(xml: String): ComicMetadata {
        val series = extractTag(xml, "Series")
        val volumeRaw = extractTag(xml, "Volume")
        val volume = volumeRaw?.let {
            if (it.startsWith("Vol", ignoreCase = true)) it else "Vol. $it"
        }
        val numberRaw = extractTag(xml, "Number")
        val issueNumber = numberRaw?.toFloatOrNull()
        val year = extractTag(xml, "Year")?.toIntOrNull()
        val title = extractTag(xml, "Title")

        return ComicMetadata(
            series = series,
            volume = volume,
            issueNumber = issueNumber,
            year = year,
            title = title,
        )
    }

    private fun extractTag(xml: String, tag: String): String? {
        val regex = Regex("""<$tag>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL)
        return regex.find(xml)?.groupValues?.get(1)?.let { content ->
            // CDATA is literal; entity replacement is a single pass so &amp;amp;
            // becomes the legitimate text &amp;, never a second decoded ampersand.
            Regex("""<!\[CDATA\[(.*?)]]>|&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);""",
                RegexOption.DOT_MATCHES_ALL).replace(content) { match ->
                if (match.value.startsWith("<![CDATA[")) match.groupValues[1]
                else when (val entity = match.groupValues[2]) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    else -> {
                        val code = if (entity.startsWith("#x")) entity.drop(2).toIntOrNull(16)
                            else entity.drop(1).toIntOrNull()
                        // XML 1.0 character range; preserve malformed references verbatim.
                        if (code == null || !(code == 9 || code == 10 || code == 13 ||
                                code in 0x20..0xD7FF || code in 0xE000..0xFFFD || code in 0x10000..0x10FFFF)) {
                            match.value
                        } else if (code <= 0xFFFF) code.toChar().toString()
                        else {
                            val supplementary = code - 0x10000
                            "${(0xD800 + (supplementary shr 10)).toChar()}${(0xDC00 + (supplementary and 0x3FF)).toChar()}"
                        }
                    }
                }
            }
        }?.trim()?.ifEmpty { null }
    }
}
