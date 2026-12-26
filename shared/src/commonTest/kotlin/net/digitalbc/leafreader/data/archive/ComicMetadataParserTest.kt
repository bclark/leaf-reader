package net.digitalbc.leafreader.data.archive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ComicMetadataParserTest {
    @Test fun readerTitleCleansCompactReleaseNamesAndStaleInferredSeries() {
        assertEquals("Absolute Wonder Woman #26", ComicMetadataParser.readerTitle(
            "AbsoluteWonderWoman026(2027)(Digital)(Shan-Empire).cbz", "AbsoluteWonderWoman026(Digital)(Shan-Empire)", null, false))
        assertEquals("Absolute Superman #25", ComicMetadataParser.readerTitle(
            "AbsoluteSuperman025(2026)(Digital)(Shan-Empire).cbz", null, null, false))
    }

    @Test fun readerTitlePreservesExplicitSeriesAndFractionalIssues() {
        assertEquals("Saga #3.5", ComicMetadataParser.readerTitle("raw.cbz", "Saga", "3.5", false))
        assertEquals("My Series (Special)", ComicMetadataParser.readerTitle("raw.cbz", "My Series (Special)", null, true))
        assertEquals("My Series (Special)", ComicMetadataParser.readerTitle("raw.cbz", "My Series (Special)", null, false))
    }


    @Test
    fun comicInfoDecodesEntitiesExactlyOnce() {
        val meta = ComicMetadataParser.parseComicInfoXml("""
            <ComicInfo><Series>Pepper&amp;Carrot</Series>
            <Title>&lt;Magic&gt; &quot;Tea&quot; &apos;Party&apos; &#38; &#x1F955; &amp;amp;</Title>
            <Number>&#49;</Number><Year>&#x32;026</Year></ComicInfo>
        """.trimIndent())
        assertEquals("Pepper&Carrot", meta.series)
        assertEquals("<Magic> \"Tea\" 'Party' & 🥕 &amp;", meta.title)
        assertEquals(1f, meta.issueNumber)
        assertEquals(2026, meta.year)
    }

    @Test
    fun comicInfoPreservesLiteralAndInvalidEntities() {
        val text = "<![CDATA[Pepper&amp;Carrot]]> &amp;amp; &unknown; &#0; &#xD800; &#x110000; &#999999999999;"
        assertEquals("Pepper&amp;Carrot &amp; &unknown; &#0; &#xD800; &#x110000; &#999999999999;",
            ComicMetadataParser.parseComicInfoXml("<Series>$text</Series>").series)
        assertEquals("Pepper&amp;Carrot", ComicMetadataParser.parseFilename("Pepper&amp;Carrot.cbz").series)
    }

    @Test
    fun testParseFilenameWithYearAndIssue() {
        val meta = ComicMetadataParser.parseFilename("Deadpool (2016) 001.cbz")
        assertEquals("Deadpool", meta.series)
        assertEquals(2016, meta.year)
        assertEquals(1f, meta.issueNumber)
        assertNull(meta.volume)
    }

    @Test
    fun testParseFilenameWithVolumeAndIssue() {
        val meta = ComicMetadataParser.parseFilename("The Punisher Vol 2 #03.cbr")
        assertEquals("The Punisher", meta.series)
        assertEquals("Vol. 2", meta.volume)
        assertEquals(3f, meta.issueNumber)
    }

    @Test
    fun testParseFilenameWithVNotation() {
        val meta = ComicMetadataParser.parseFilename("Deadpool v3 015.cbz")
        assertEquals("Deadpool", meta.series)
        assertEquals("Vol. 3", meta.volume)
        assertEquals(15f, meta.issueNumber)
    }

    @Test
    fun testParseFilenameSimpleSeriesAndNumber() {
        val meta = ComicMetadataParser.parseFilename("Saga 054.cbz")
        assertEquals("Saga", meta.series)
        assertEquals(54f, meta.issueNumber)
    }

    @Test
    fun testParseFilenameStandaloneGraphicNovel() {
        val meta = ComicMetadataParser.parseFilename("Batman - The Killing Joke.cbz")
        assertEquals("Batman - The Killing Joke", meta.series)
        assertNull(meta.issueNumber)
    }

    @Test
    fun testParseComicInfoXml() {
        val xml = """
            <?xml version="1.0"?>
            <ComicInfo xmlns:xsd="http://www.w3.org/2001/XMLSchema" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
              <Title>The End of the Beginning</Title>
              <Series>Deadpool</Series>
              <Number>1</Number>
              <Volume>2</Volume>
              <Year>2016</Year>
            </ComicInfo>
        """.trimIndent()
        val meta = ComicMetadataParser.parseComicInfoXml(xml)
        assertEquals("Deadpool", meta.series)
        assertEquals("The End of the Beginning", meta.title)
        assertEquals("Vol. 2", meta.volume)
        assertEquals(1f, meta.issueNumber)
        assertEquals(2016, meta.year)
    }

    @Test fun importFillsFieldsAPartialComicInfoLeavesEmpty() {
        val partial = ComicMetadataParser.parseComicInfoXml("<ComicInfo><Title>The Long Night</Title><Number>3</Number></ComicInfo>")
        val meta = ComicMetadataParser.resolveImport(partial, "Night Runner v1 003 (2025).cbz", "The Long Night")
        assertEquals("Night Runner", meta.series)
        assertEquals("Vol. 1", meta.volume)
        assertEquals(3f, meta.issueNumber)
        assertEquals("The Long Night", meta.title)
    }

    @Test fun importPrefersArchiveThenServerSeriesThenFilename() {
        val full = ComicMetadataParser.parseComicInfoXml("<ComicInfo><Series>Night Runner</Series><Volume>1</Volume><Number>2</Number></ComicInfo>")
        assertEquals("Night Runner", ComicMetadataParser.resolveImport(full, "Other 002.cbz", "Other #2", "Server Name").series)
        assertEquals("Server Name", ComicMetadataParser.resolveImport(null, "Other 002.cbz", "Story title", "Server Name").series)
        val bare = ComicMetadataParser.resolveImport(null, null, "Night Runner #3")
        assertEquals("Night Runner", bare.series)
        assertEquals(3f, bare.issueNumber)
    }
}
