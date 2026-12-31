package net.digitalbc.leafreader.detection

import org.junit.Assert.*
import org.junit.Test

class GuidedSplashInsetTest {
    private val splash = floatArrayOf(.5f, .5f, .98f, .98f)
    private val inset = floatArrayOf(.82f, .30f, .24f, .34f)
    private val strong = floatArrayOf(0f, 4f)
    private val weak = floatArrayOf(0f, 1f)

    @Test fun fullPageStaysContextAndOnlyTheDistinctInsetIsOfferedInEitherModelOrder() {
        for (boxes in listOf(arrayOf(splash, inset), arrayOf(inset, splash))) {
            val scores = arrayOf(strong, strong)
            val trace = GuidedTrace(100, 160)
            val result = GuidedPreviewDecoder.decodePage(boxes, scores, trace)
            assertTrue(result.splashInset)
            assertTrue(result.partial)
            val panel = result.panels.single()
            assertEquals(.70f, panel.left, .0001f)
            assertEquals(.13f, panel.top, .0001f)
            assertEquals(.94f, panel.right, .0001f)
            assertEquals(.47f, panel.bottom, .0001f)
            assertEquals("dominating_box", trace.reason)
            assertEquals(1, trace.partialCandidates)
            assertTrue(GuidedPreviewDecoder.decode(boxes, scores).isEmpty())
        }
    }

    @Test fun invalidWeakLargeOrNonContainedPairCannotOpenAnInsetPreview() {
        val outside = floatArrayOf(.92f, .30f, .20f, .34f)
        val tooLarge = floatArrayOf(.50f, .50f, .60f, .60f)
        val invalid = floatArrayOf(.82f, .30f, .03f, .30f)
        for ((boxes, scores) in listOf(
            arrayOf(splash) to arrayOf(strong),
            arrayOf(inset) to arrayOf(strong),
            arrayOf(splash, inset) to arrayOf(strong, weak),
            arrayOf(splash, splash) to arrayOf(strong, strong),
            arrayOf(splash, outside) to arrayOf(strong, strong),
            arrayOf(splash, tooLarge) to arrayOf(strong, strong),
            arrayOf(splash, invalid) to arrayOf(strong, strong),
        )) assertEquals(GuidedPage(), GuidedPreviewDecoder.decodePage(boxes, scores))
    }

    @Test fun clippedInsetSideMustStillMeetMinimumSize() {
        val full = floatArrayOf(.5f, .5f, 1f, 1f)
        // Raw width .08 and clipped area .036 pass the earlier geometry gates,
        // but clipping to the actual page leaves only .045 width.
        val clipped = floatArrayOf(.005f, .5f, .08f, .80f)
        assertEquals(GuidedPage(), GuidedPreviewDecoder.decodePage(arrayOf(full, clipped), arrayOf(strong, strong)))
    }

    @Test fun thirdProposalIsAmbiguousEvenIfItsConfidenceWouldBeFilteredByPartialRetry() {
        val third = floatArrayOf(.28f, .38f, .26f, .28f)
        for (score in listOf(weak, strong)) {
            val result = GuidedPreviewDecoder.decodePage(
                arrayOf(splash, inset, third),
                arrayOf(strong, strong, score),
            )
            assertEquals(GuidedPage(), result)
        }
    }

    @Test fun overlayShowsFourCandidatesWithoutEnablingGuidedStart() {
        val boxes = arrayOf(splash, inset, floatArrayOf(.48f, .28f, .24f, .32f),
            floatArrayOf(.20f, .30f, .24f, .34f))
        val trace = GuidedTrace(100, 160)
        val rejected = GuidedPreviewDecoder.decodePage(boxes, Array(4) { strong }, trace)
        assertTrue(rejected.panels.isEmpty())
        assertEquals("dominating_box", trace.reason)
        assertEquals(4, trace.overlay.size)
        assertTrue(trace.overlay.first().bounds.area >= .92f)
        assertTrue(trace.overlay.all { it.confidence > .9f })
        assertFalse(trace.line().contains("bounds="))
    }

    @Test fun overlayShowsWeakCandidatesWithoutPromotingThem() {
        val trace = GuidedTrace(100, 160)
        val rejected = GuidedPreviewDecoder.decodePage(arrayOf(splash, inset), arrayOf(strong, weak), trace)
        assertTrue(rejected.panels.isEmpty())
        assertEquals("candidate_confidence", trace.reason)
        assertEquals(2, trace.overlay.size)
        assertTrue(trace.overlay.last().confidence < .9f)
    }

    @Test fun cleanFivePanelControlKeepsAllOrdinaryPanelsAndTheirOrder() {
        val grid = Array(5) { i -> floatArrayOf(.5f, .1f + i * .2f, .98f, .195f) }
        val scores = Array(5) { strong }
        val result = GuidedPreviewDecoder.decodePage(grid, scores)
        assertFalse(result.partial)
        assertFalse(result.splashInset)
        assertEquals(5, result.panels.size)
        assertEquals(GuidedPreviewDecoder.decode(grid, scores), result.panels)
    }
}
