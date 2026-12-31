package net.digitalbc.leafreader.detection

internal data class GuidedCandidate(val bounds: Panel, val confidence: Float)

/** One detector run: raw model outputs for [region] of the page, which was scaled from [width]x[height]. */
internal class GuidedPass(
    val kind: String,
    val region: Panel,
    val width: Int,
    val height: Int,
    val dets: Array<FloatArray>?,
    val logits: Array<FloatArray>?,
    val preprocessNanos: Long,
    val inferenceNanos: Long,
)

// Boxes are in memory only. The log has no coordinates, titles or art.
internal class GuidedTrace(private val width: Int, private val height: Int) {
    var overlay: List<GuidedCandidate> = emptyList()
    // Replay diagnostics only; never logged and never read by selection.
    val passes = mutableListOf<GuidedPass>()
    var sessionInitNanos: Long? = null
    var insetProbe = "not_run"
    var inference = "not_run"
    var reason = "not_run"
    var partialCandidates: Int? = null
    var candidates: Int? = null
    var minConfidence: Float? = null
    var union: Float? = null
    var denominator: Float? = null
    var adjusted: Float? = null
    var marginScanned: Boolean? = null

    fun line() = "size=${width}x$height inference=$inference reason=$reason " +
        "candidates=$candidates minConfidence=$minConfidence union=$union " +
        "denominator=$denominator adjusted=$adjusted marginScanned=$marginScanned partialCandidates=$partialCandidates"
}

internal fun GuidedTrace?.reject(reason: String): List<Panel> {
    this?.reason = reason
    return emptyList()
}
