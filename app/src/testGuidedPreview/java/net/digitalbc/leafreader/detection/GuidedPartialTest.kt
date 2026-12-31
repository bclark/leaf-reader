package net.digitalbc.leafreader.detection

import org.junit.Assert.*
import org.junit.Test

class GuidedPartialTest {
    private val strong = floatArrayOf(0f, 4f)
    private val weak = floatArrayOf(0f, -.35f)
    private val insets = arrayOf(
        floatArrayOf(.68f, .42f, .6f, .20f),
        floatArrayOf(.68f, .63f, .6f, .17f),
        floatArrayOf(.68f, .81f, .6f, .17f),
    )
    private val splash = floatArrayOf(.5f, .15f, 1f, .30f)

    @Test fun borderlessSplashUsesOnlyStrongInsetsAfterConfidenceReject() {
        val trace = GuidedTrace(1666, 2560)
        val result = GuidedPreviewDecoder.decodePage(arrayOf(splash, *insets), arrayOf(weak, strong, strong, strong), trace)
        assertTrue(result.partial)
        assertEquals(3, result.panels.size)
        assertTrue(result.panels.all { it.top > .30f })
        assertEquals("candidate_confidence", trace.reason)
        assertNull(trace.union)
    }

    @Test fun strongInsetsAloneAreStillPartialAfterCoverageReject() {
        val trace = GuidedTrace(1666, 2560)
        val result = GuidedPreviewDecoder.decodePage(insets, arrayOf(strong, strong, strong), trace)
        assertTrue(result.partial)
        assertEquals(3, result.panels.size)
        assertEquals("coverage", trace.reason)
    }

    @Test fun completePageUsesExistingPanelSequence() {
        val grid = arrayOf(floatArrayOf(.5f, .25f, .96f, .48f), floatArrayOf(.5f, .75f, .96f, .48f))
        val scores = arrayOf(strong, strong)
        val result = GuidedPreviewDecoder.decodePage(grid, scores)
        assertFalse(result.partial)
        assertEquals(GuidedPreviewDecoder.decode(grid, scores), result.panels)
        assertEquals(2, result.panels.size)
    }

    @Test fun noWeakDuplicateOrUnusableBoxIsShown() {
        val weakOnly = GuidedPreviewDecoder.decodePage(insets, arrayOf(weak, weak, weak))
        val duplicates = GuidedPreviewDecoder.decodePage(arrayOf(splash, insets[0], insets[0]), arrayOf(weak, strong, strong))
        val malformed = GuidedPreviewDecoder.decodePage(arrayOf(splash, insets[0], floatArrayOf(1f)), arrayOf(weak, strong, strong))
        for (result in listOf(weakOnly, duplicates, malformed)) {
            assertTrue(result.panels.isEmpty())
            assertFalse(result.partial)
        }
    }
}
