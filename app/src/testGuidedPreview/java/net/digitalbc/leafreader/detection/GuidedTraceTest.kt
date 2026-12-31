package net.digitalbc.leafreader.detection

import org.junit.Assert.*
import org.junit.Test

class GuidedTraceTest {
    private val boxes = arrayOf(floatArrayOf(.5f, .245f, .95f, .44f), floatArrayOf(.5f, .755f, .95f, .44f))
    private val strong = floatArrayOf(0f, 4f)
    private val weak = floatArrayOf(0f, 1f)

    @Test fun reportsFirstGateAndCountsAllCandidates() {
        val trace = GuidedTrace(1000, 1500)
        val result = GuidedPreviewDecoder.decode(boxes, arrayOf(weak, strong), trace) { error("not reached") }
        assertTrue(result.isEmpty())
        assertEquals("candidate_confidence", trace.reason)
        assertEquals(2, trace.candidates)
        assertEquals(.7311f, trace.minConfidence!!, .0001f)
        assertNull(trace.union)
        assertTrue(trace.line().startsWith("size=1000x1500 inference=not_run reason=candidate_confidence"))
    }

    @Test fun measuresCoverageAndPreservesDecision() {
        val scores = arrayOf(strong, strong)
        val failure = GuidedTrace(1000, 1500)
        assertTrue(GuidedPreviewDecoder.decode(boxes, scores, failure).isEmpty())
        assertEquals("coverage", failure.reason)
        assertEquals(.836f, failure.union!!, .0001f)
        assertEquals(1f, failure.denominator!!, .0001f)
        val success = GuidedTrace(1000, 1500)
        val margins = { Panel(.03f, .03f, .97f, .97f) }
        val observed = GuidedPreviewDecoder.decode(boxes, scores, success, content = margins)
        assertEquals(GuidedPreviewDecoder.decode(boxes, scores, content = margins), observed)
        assertEquals(2, observed.size)
        assertEquals("accepted", success.reason)
        assertEquals(.9025f, success.denominator!!, .0001f)
        assertEquals(.9263f, success.adjusted!!, .0001f)
        assertEquals(true, success.marginScanned)
    }

    @Test fun rawPassDoesNotScanMargins() {
        val trace = GuidedTrace(1000, 1500)
        val wide = arrayOf(floatArrayOf(.5f, .25f, .96f, .48f), floatArrayOf(.5f, .75f, .96f, .48f))
        assertEquals(2, GuidedPreviewDecoder.decode(wide, arrayOf(strong, strong), trace) { error("not reached") }.size)
        assertEquals(false, trace.marginScanned)
        assertEquals(1f, trace.denominator!!, 0f)
    }
}
