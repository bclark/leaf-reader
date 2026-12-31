package net.digitalbc.leafreader.detection

import org.junit.Assert.*
import org.junit.Test

class GuidedOverlapTest {
    private val strong = floatArrayOf(0f, 4f)
    private val weak = floatArrayOf(0f, 1f)

    @Test fun distinctOverlappingRowsAreAcceptedWhenCoveragePasses() {
        val top = floatArrayOf(.5f, .275f, .96f, .53f)
        val bottom = floatArrayOf(.5f, .725f, .96f, .53f)
        val trace = GuidedTrace(1666, 2560)
        val result = GuidedPreviewDecoder.decodePage(arrayOf(top, bottom), arrayOf(strong, strong), trace)
        assertEquals(2, result.panels.size)
        assertTrue(PanelReliability.overlapScore(result.panels) > .04f)
        assertFalse(result.partial)
        assertEquals("accepted", trace.reason)
    }

    @Test fun distinctOverlapsCanBePartialButDoNotOverrideCoverageOrConfidence() {
        val left = floatArrayOf(.275f, .35f, .45f, .42f)
        val right = floatArrayOf(.65f, .35f, .45f, .42f)
        val coverage = GuidedTrace(1666, 2560)
        val partial = GuidedPreviewDecoder.decodePage(arrayOf(left, right), arrayOf(strong, strong), coverage)
        assertTrue(partial.partial)
        assertEquals(2, partial.panels.size)
        assertEquals("coverage", coverage.reason)
        val confidence = GuidedTrace(1666, 2560)
        val result = GuidedPreviewDecoder.decodePage(arrayOf(left, right, left), arrayOf(weak, strong, strong), confidence)
        assertTrue(result.partial)
        assertEquals(2, result.panels.size)
        assertEquals("candidate_confidence", confidence.reason)
    }

    @Test fun similarlySizedNearDuplicateStillFailsClosed() {
        val base = floatArrayOf(.5f, .25f, .96f, .48f)
        val duplicate = floatArrayOf(.49f, .27f, .94f, .46f)
        val trace = GuidedTrace(1666, 2560)
        val result = GuidedPreviewDecoder.decodePage(arrayOf(base, duplicate), arrayOf(strong, strong), trace)
        assertEquals("near_duplicate", trace.reason)
        assertTrue(result.panels.isEmpty())
        assertFalse(result.partial)
    }

    @Test fun clearlyDifferentNestedInsetSurvivesBothPreviewPaths() {
        val action = floatArrayOf(.515f, .737f, .926f, .480f)
        val inset = floatArrayOf(.166f, .7295f, .226f, .495f)
        val upper = floatArrayOf(.5f, .25f, .96f, .49f)
        val full = GuidedPreviewDecoder.decodePage(
            arrayOf(upper, action, inset), arrayOf(strong, strong, strong),
        )
        assertFalse(full.partial)
        assertEquals(3, full.panels.size)
        val partial = GuidedPreviewDecoder.decodePage(arrayOf(action, inset), arrayOf(strong, strong))
        assertTrue(partial.partial)
        assertEquals(2, partial.panels.size)
    }

    @Test fun fullPageNoiseCannotEnterCompleteOrAmbiguousPartialPreview() {
        val trace = GuidedTrace(1666, 2560)
        val fullPage = floatArrayOf(.5f, .5f, 1f, 1f)
        val inset = floatArrayOf(.5f, .5f, .25f, .25f)
        val secondInset = floatArrayOf(.2f, .2f, .20f, .20f)
        val original = GuidedPreviewDecoder.decode(arrayOf(fullPage, inset), arrayOf(strong, strong), trace)
        assertEquals("dominating_box", trace.reason)
        assertTrue(original.isEmpty())
        val ambiguous = GuidedPreviewDecoder.decodePage(
            arrayOf(fullPage, inset, secondInset), arrayOf(strong, strong, strong), trace,
        )
        assertEquals("dominating_box", trace.reason)
        assertEquals(GuidedPage(), ambiguous)
    }
}
