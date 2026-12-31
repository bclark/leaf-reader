package net.digitalbc.leafreader.detection

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import net.digitalbc.leafreader.BuildConfig
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class GuidedPage(
    val panels: List<Panel> = emptyList(),
    val partial: Boolean = false,
    val splashInset: Boolean = false,
    val inspection: GuidedTrace? = null,
    val topInsets: Boolean = false,
)

/** Private, local-only prototype. Empty results leave the page at its ordinary full-page view. */
internal class RfDetrPanelDetector(context: Context) : Closeable {
    private val model = File(context.noBackupFilesDir, MODEL_FILE)
    private val lock = ReentrantLock()
    @Volatile private var closed = false
    private var session: OrtSession? = null
    private var options: OrtSession.SessionOptions? = null

    val hasLocalModel: Boolean get() = !closed && model.isFile && model.length() == MODEL_SIZE

    suspend fun detect(bitmap: Bitmap): GuidedPage {
        val trace = if (BuildConfig.DEBUG) GuidedTrace(bitmap.width, bitmap.height) else null
        val page = scan(bitmap, trace)
        return page.copy(panels = PanelFraming.frame(page.panels), inspection = trace)
    }

    private suspend fun scan(bitmap: Bitmap, trace: GuidedTrace?): GuidedPage = withContext(Dispatchers.Default) {
        fun fallback(reason: String): GuidedPage {
            trace?.reason = reason
            return GuidedPage()
        }
        try {
            // The benchmark did not validate multi-panel spreads; keep landscape pages whole.
            if (bitmap.width > bitmap.height) return@withContext fallback("landscape")
            lock.withLock {
                try {
                    ensureActive()
                    if (!hasLocalModel) return@withLock fallback(if (closed) "closed" else "model_missing_or_size")
                    trace?.reason = "session_error"
                    val env = OrtEnvironment.getEnvironment()
                    val current = session ?: createSession(env, trace)?.also { session = it }
                        ?: return@withLock fallback("model_hash_mismatch")
                    ensureActive()
                    trace?.reason = "input_error"
                    trace?.inference = "error"
                    trace?.reason = "inference_error"
                    val (dets, logits) = infer(env, current, bitmap, trace, "page", Panel.FULL_PAGE)
                    trace?.inference = "ok"
                    trace?.reason = "output_error"
                    ensureActive()
                    if (closed) return@withLock fallback("closed")
                    val baseline = decodePage(dets, logits, trace, content = { pageContentBounds(bitmap) })
                    if ((!baseline.partial && baseline.panels.isNotEmpty()) || baseline.splashInset ||
                        baseline.topInsets || baseline.panels.size > 3
                    ) {
                        trace?.insetProbe = "not_needed"
                        return@withLock baseline
                    }
                    trace?.insetProbe = "no_plan"
                    val plan = planInsetProbe(dets, logits) ?: return@withLock baseline
                    val region = plan.crop
                    val x = (region.left * bitmap.width).toInt()
                    val y = (region.top * bitmap.height).toInt()
                    val right = (region.right * bitmap.width).roundToInt().coerceAtMost(bitmap.width)
                    val bottom = (region.bottom * bitmap.height).roundToInt().coerceAtMost(bitmap.height)
                    val snapped = Panel(
                        x.toFloat() / bitmap.width, y.toFloat() / bitmap.height,
                        right.toFloat() / bitmap.width, bottom.toFloat() / bitmap.height,
                    )
                    trace?.insetProbe = "crop_error"
                    val crop = try {
                        Bitmap.createBitmap(bitmap, x, y, right - x, bottom - y)
                    } catch (_: IllegalArgumentException) {
                        return@withLock baseline
                    }
                    val inset = try {
                        val (cropDets, cropLogits) = infer(env, current, crop, trace, "inset_probe", snapped)
                        ensureActive()
                        findInset(plan.copy(crop = snapped), cropDets, cropLogits)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    } catch (_: LinkageError) {
                        null
                    } finally {
                        if (crop !== bitmap) crop.recycle()
                    }
                    trace?.insetProbe = "no_inset"
                    if (inset == null || closed) return@withLock baseline
                    trace?.insetProbe = "accepted"
                    trace?.reason = "cropped_inset_preview"
                    trace?.partialCandidates = plan.anchors.size + 1
                    GuidedPage(plan.anchors + inset, partial = true)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    trace?.reason = "cancelled"
                    throw cancelled
                } catch (_: Exception) {
                    GuidedPage()
                } catch (_: LinkageError) {
                    trace?.reason = "native_linkage_error"
                    GuidedPage()
                }
            }
        } finally {
            // Check after unlock so close() cannot miss an in-flight holder's cleanup.
            if (closed) close()
            trace?.let { Log.d("LeafGuidedDiag", it.line()) }
        }
    }

    private fun infer(
        env: OrtEnvironment, session: OrtSession, bitmap: Bitmap,
        trace: GuidedTrace?, kind: String, region: Panel,
    ): Pair<Array<FloatArray>?, Array<FloatArray>?> {
        val started = System.nanoTime()
        val pixels = normalizedRgb(bitmap)
        val prepared = System.nanoTime()
        return OnnxTensor.createTensor(
            env, pixels, longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong()),
        ).use { input ->
            session.run(mapOf("input" to input)).use { output ->
                val dets = plane(output.get("dets").orElse(null)?.value)
                val logits = plane(output.get("labels").orElse(null)?.value)
                trace?.passes?.add(GuidedPass(
                    kind, region, bitmap.width, bitmap.height, dets, logits,
                    prepared - started, System.nanoTime() - prepared,
                ))
                dets to logits
            }
        }
    }

    private fun createSession(env: OrtEnvironment, trace: GuidedTrace?): OrtSession? {
        val started = System.nanoTime()
        try {
            return openSession(env)
        } finally {
            trace?.sessionInitNanos = System.nanoTime() - started
        }
    }

    private fun openSession(env: OrtEnvironment): OrtSession? {
        val digest = MessageDigest.getInstance("SHA-256")
        model.inputStream().buffered().use { stream ->
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val size = stream.read(chunk)
                if (size == -1) break
                digest.update(chunk, 0, size)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != MODEL_SHA256) return null
        val config = OrtSession.SessionOptions()
        try {
            // Avoid the ARM SME2 KleidiAI path: ORT 1.23.2 hit SIGILL on the Fold
            // at an SME2 predicate instruction during session initialization.
            config.addConfigEntry("mlas.disable_kleidiai", "1")
            config.setIntraOpNumThreads(2)
            config.setInterOpNumThreads(1)
            return env.createSession(model.absolutePath, config).also { options = config }
        } finally {
            if (options !== config) config.close()
        }
    }

    override fun close() {
        closed = true
        // Never block the UI waiting for native inference. The in-flight call also cleans up.
        if (lock.tryLock()) {
            try {
                releaseSession()
            } finally {
                lock.unlock()
            }
        }
    }

    private fun releaseSession() {
        val current = session
        session = null
        val config = options
        options = null
        runCatching { current?.close() }
        runCatching { config?.close() }
    }

    companion object {
        const val MODEL_FILE = "guided-model.onnx"
        private const val MODEL_SIZE = 120_592_688L
        private const val MODEL_SHA256 = "38d42cd9717359914aa40376ec554c7741e4abf37c989ce8a16e6c7c9bc37a29"
        private const val SIZE = 576
        private val MEAN = floatArrayOf(.485f, .456f, .406f)
        private val STD = floatArrayOf(.229f, .224f, .225f)
        // Internal so replay output can record the gates actually compiled into the run.
        internal val CANDIDATE_LOGIT = logit(.4f)
        internal val PREVIEW_LOGIT = logit(.9f)
        internal val RECOVERY_LOGIT = logit(.42f)
        private val STRICT_RECOVERY_LOGIT = logit(.60f)
        private const val DOMINATING_PANEL_AREA = .92f
        private const val MAX_BLEED_SPAN = 1.05f

        private fun logit(p: Float) = ln(p / (1f - p))

        private fun normalizedRgb(bitmap: Bitmap): FloatBuffer {
            // Hardware bitmaps cannot be read through getPixels. Make a bounded software copy.
            val scaled = Bitmap.createScaledBitmap(bitmap, SIZE, SIZE, true)
            val planeSize = SIZE * SIZE
            val rgb = IntArray(planeSize)
            try {
                val readable = if (scaled.config == Bitmap.Config.HARDWARE) {
                    scaled.copy(Bitmap.Config.ARGB_8888, false)
                        ?: error("Cannot read page pixels")
                } else scaled
                try {
                    readable.getPixels(rgb, 0, SIZE, 0, 0, SIZE, SIZE)
                } finally {
                    if (readable !== scaled) readable.recycle()
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
            val pixels = ByteBuffer.allocateDirect(3 * planeSize * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (channel in 0..2) for (pixel in rgb) {
                val value = pixel shr (16 - channel * 8) and 255
                pixels.put((value / 255f - MEAN[channel]) / STD[channel])
            }
            pixels.flip()
            return pixels
        }

        private fun pageContentBounds(bitmap: Bitmap): Panel {
            val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return Panel.FULL_PAGE
            } else bitmap
            return try {
                exactWhiteContentBounds(readable.width, readable.height) { row, pixels ->
                    readable.getPixels(pixels, 0, readable.width, 0, row, readable.width, 1)
                }
            } finally {
                if (readable !== bitmap) readable.recycle()
            }
        }

        /** Bounded exact-opaque-white perimeter only; interior whitespace is not deducted. */
        internal fun exactWhiteContentBounds(width: Int, height: Int, readRow: (Int, IntArray) -> Unit): Panel {
            val pixels = IntArray(width)
            var left = width
            var top = height
            var right = -1
            var bottom = -1
            for (y in 0 until height) {
                readRow(y, pixels)
                val first = pixels.indexOfFirst { it != -1 }
                if (first < 0) continue
                left = minOf(left, first)
                right = maxOf(right, pixels.indexOfLast { it != -1 })
                top = minOf(top, y)
                bottom = y
                if (left == 0 && top == 0 && right == width - 1 && bottom == height - 1) {
                    return Panel.FULL_PAGE
                }
            }
            if (bottom < 0) return Panel.FULL_PAGE
            val pad = (maxOf(width, height) * .001f).roundToInt().coerceAtLeast(1)
            return Panel(
                (left - pad).coerceIn(0, width / 20).toFloat() / width,
                (top - pad).coerceIn(0, height / 20).toFloat() / height,
                (right + 1 + pad).coerceIn(width - width / 20, width).toFloat() / width,
                (bottom + 1 + pad).coerceIn(height - height / 20, height).toFloat() / height,
            )
        }

        @Suppress("UNCHECKED_CAST")
        private fun plane(value: Any?): Array<FloatArray>? =
            ((value as? Array<*>)?.singleOrNull() as? Array<FloatArray>)

        internal fun decodePage(
            dets: Array<FloatArray>?,
            logits: Array<FloatArray>?,
            trace: GuidedTrace? = null,
            content: () -> Panel = { Panel.FULL_PAGE },
        ): GuidedPage {
            var partial = emptyList<Panel>()
            var splashInset: Panel? = null
            val complete = decode(
                dets, logits, trace, onPartial = { partial = it }, onSplashInset = { splashInset = it }, content = content,
            )
            val result = when {
                complete.isNotEmpty() -> GuidedPage(complete)
                partial.isNotEmpty() -> {
                    val recovered = recoverGaps(dets, logits, partial)
                    if (recovered != null) trace?.reason = "candidate_gap_recovery"
                    val usable = recovered ?: partial.takeIf { it.size >= 2 }
                    usable?.let { GuidedPage(it, partial = true) } ?: GuidedPage()
                }
                splashInset != null -> GuidedPage(listOfNotNull(splashInset), partial = true, splashInset = true)
                else -> topInsetRow(dets, logits)?.let {
                    trace?.reason = "top_insets_preview"
                    GuidedPage(it, partial = true, topInsets = true)
                } ?: GuidedPage()
            }
            trace?.partialCandidates = if (result.partial) result.panels.size else 0
            return result.copy(panels = PanelFraming.frame(result.panels))
        }

        // Treat a verified splash background as whole-page context, never as an inset.
        private fun topInsetRow(dets: Array<FloatArray>?, logits: Array<FloatArray>?): List<Panel>? {
            if (logits == null || logits.any { row -> row.getOrNull(1)?.isFinite() != true }) return null
            if (logits.count { it[1] >= CANDIDATE_LOGIT } != 4) return null
            val candidates = detectionBoxes(dets, logits, PREVIEW_LOGIT).map { it.second }
            if (candidates.size != 4) return null
            val background = candidates.singleOrNull { it.area >= DOMINATING_PANEL_AREA } ?: return null
            val insets = candidates.filter { it !== background }.sortedBy { it.left }
            if (insets.any { box ->
                box.area > .23f || box.top > .12f || box.bottom > .40f ||
                    box.left < background.left - .02f || box.right > background.right + .02f ||
                    box.top < background.top - .02f
            }) return null

            val sharedHeight = insets.minOf { it.bottom } - insets.maxOf { it.top }
            if (sharedHeight < .65f * insets.maxOf { it.height }) return null
            if (insets.first().left > .20f || insets.last().right < .80f) return null
            for (i in insets.indices) for (j in i + 1 until insets.size) {
                val a = insets[i]
                val b = insets[j]
                val intersection = intersectionArea(a, b)
                if (intersection > .22f * minOf(a.area, b.area)) return null
            }
            return insets
        }

        internal data class InsetProbe(
            val anchors: List<Panel>, val gapTop: Float, val gapBottom: Float, val crop: Panel,
        )

        // One cropped confirmation for an ambiguous large-background layout. Good complete
        // results bypass this path. The background never becomes a guided stop.
        internal fun planInsetProbe(dets: Array<FloatArray>?, logits: Array<FloatArray>?): InsetProbe? {
            val candidates = detectionBoxes(dets, logits, STRICT_RECOVERY_LOGIT)
            if (candidates.count { it.second.area >= DOMINATING_PANEL_AREA } != 1) return null
            val anchors = candidates.filter { (score, box) ->
                score >= PREVIEW_LOGIT && box.area >= .02f && box.area < DOMINATING_PANEL_AREA
            }.map { it.second }.sortedBy { it.top }
            if (anchors.size != 3 || !distinctPanels(anchors)) return null
            val gaps = anchors.zipWithNext().filter { (a, b) -> b.top - a.bottom >= .18f }
            val (above, below) = gaps.singleOrNull() ?: return null
            val left = minOf(above.left, below.left)
            val right = maxOf(above.right, below.right)
            if (minOf(above.right, below.right) - maxOf(above.left, below.left) < .25f) return null
            return InsetProbe(
                anchors, above.bottom, below.top,
                Panel((left - .06f).coerceAtLeast(0f), (above.bottom - .10f).coerceAtLeast(0f),
                    (right + .06f).coerceAtMost(1f), (below.top + .10f).coerceAtMost(1f)),
            )
        }

        internal fun findInset(
            probe: InsetProbe, dets: Array<FloatArray>?, logits: Array<FloatArray>?,
        ): Panel? {
            val r = probe.crop
            val gap = probe.gapBottom - probe.gapTop
            return detectionBoxes(dets, logits, PREVIEW_LOGIT).mapNotNull { (_, box) ->
                if (box.left <= .025f || box.right >= .975f || box.top <= .025f ||
                    box.bottom >= .975f || box.area >= .85f) return@mapNotNull null
                val p = Panel(r.left + box.left * r.width, r.top + box.top * r.height,
                    r.left + box.right * r.width, r.top + box.bottom * r.height)
                if (p.area !in .025f..0.25f || p.top < probe.gapTop - .02f ||
                    p.bottom > probe.gapBottom + .02f || p.height < gap * .6f ||
                    !distinctPanels(probe.anchors + p)) return@mapNotNull null
                p
            }.singleOrNull()
        }

        private fun detectionBoxes(
            dets: Array<FloatArray>?, logits: Array<FloatArray>?, minimum: Float,
        ): List<Pair<Float, Panel>> {
            if (dets == null || logits == null || dets.size != logits.size) return emptyList()
            return dets.indices.mapNotNull { i ->
                val score = logits[i].getOrNull(1) ?: return@mapNotNull null
                val row = dets[i]
                if (!score.isFinite() || score < minimum || row.size != 4 ||
                    row.any { !it.isFinite() }) return@mapNotNull null
                val (x, y, w, h) = row
                if (x !in 0f..1f || y !in 0f..1f || w !in .06f..MAX_BLEED_SPAN || h !in .06f..MAX_BLEED_SPAN) return@mapNotNull null
                val box = Panel((x - w / 2).coerceAtLeast(0f), (y - h / 2).coerceAtLeast(0f),
                    (x + w / 2).coerceAtMost(1f), (y + h / 2).coerceAtMost(1f))
                if (box.area < .02f) return@mapNotNull null
                score to box
            }
        }

        // Recover layouts whose >=0.60 tier stays free of whole-page and duplicate noise, adding
        // greedily ordered gap fillers and framed nested insets without enforcing full-page union.
        private fun recoverGaps(
            dets: Array<FloatArray>?,
            logits: Array<FloatArray>?,
            strong: List<Panel>,
        ): List<Panel>? {
            if (dets == null || logits == null || dets.size != logits.size) return null
            val strict = ArrayList<Pair<Float, Panel>>()
            val low = ArrayList<Pair<Float, Panel>>()
            for (i in dets.indices) {
                val score = logits[i].getOrNull(1) ?: return null
                if (!score.isFinite()) return null
                if (score < RECOVERY_LOGIT) continue
                val row = dets[i]
                if (row.size != 4 || row.any { !it.isFinite() }) return null
                val (x, y, w, h) = row
                if (x !in 0f..1f || y !in 0f..1f || w !in .06f..MAX_BLEED_SPAN || h !in .06f..MAX_BLEED_SPAN) {
                    if (score >= STRICT_RECOVERY_LOGIT) return null else continue
                }
                val box = Panel(
                    (x - w / 2).coerceAtLeast(0f), (y - h / 2).coerceAtLeast(0f),
                    (x + w / 2).coerceAtMost(1f), (y + h / 2).coerceAtMost(1f),
                )
                if (box.area < .02f || box.area >= DOMINATING_PANEL_AREA) {
                    if (score >= STRICT_RECOVERY_LOGIT) return null else continue
                }
                if (score >= STRICT_RECOVERY_LOGIT) strict.add(score to box) else low.add(score to box)
            }
            strict.sortByDescending { it.first }
            low.sortByDescending { it.first }
            // Keep the stronger strict-tier recovery box when two sub-preview boxes nearly coincide.
            // Preview-tier boxes and ambiguous overlaps still go through the original guard.
            val unique = ArrayList<Pair<Float, Panel>>()
            for (candidate in strict) {
                val box = candidate.second
                if (candidate.first < PREVIEW_LOGIT && unique.any { (score, prior) ->
                    val intersection = intersectionArea(box, prior)
                    score < PREVIEW_LOGIT && intersection >= .95f * (box.area + prior.area - intersection)
                }) continue
                unique.add(candidate)
            }
            strict.clear()
            strict.addAll(unique)
            if (strict.size > 16 || !distinctPanels(strict.map { it.second })) return null
            val pool = (strict + low).map { it.second }
            val accepted = ArrayList(strong)
            var union = unionCoverage(accepted)
            for ((score, box) in strict) {
                if (score >= PREVIEW_LOGIT) continue
                if (accepted.size >= 16) break
                if (isPartitionedByPair(box, pool)) continue
                val next = unionCoverage(accepted + box)
                if (next - union >= .40f * box.area || isFramedNestedInset(box, accepted)) {
                    accepted.add(box)
                    union = next
                }
            }
            for ((_, box) in low) {
                if (accepted.size >= 16) break
                if (isPartitionedByPair(box, pool)) continue
                if (!distinctPanels(accepted + box)) continue
                val next = unionCoverage(accepted + box)
                if (box.area >= .04f && next - union >= .75f * box.area) {
                    accepted.add(box)
                    union = next
                }
            }
            return accepted.takeIf { it.size > strong.size && it.size >= 2 }
        }

        private fun isFramedNestedInset(inset: Panel, accepted: List<Panel>): Boolean {
            if (inset.area < .025f) return false
            if (inset.left < .01f || inset.top < .01f || inset.right > .99f || inset.bottom > .99f) return false
            return accepted.any { bg ->
                bg.area >= .30f && inset.area <= .35f * bg.area &&
                    intersectionArea(inset, bg) >= .85f * inset.area
            }
        }

        private fun isPartitionedByPair(container: Panel, pool: List<Panel>): Boolean {
            val containerArea = container.area
            val parts = pool.filter { part ->
                part !== container && part.area < .80f * containerArea &&
                    intersectionArea(part, container) >= .85f * part.area
            }
            for (i in parts.indices) for (j in i + 1 until parts.size) {
                val a = parts[i]
                val b = parts[j]
                val inter = intersectionArea(a, b)
                val union = a.area + b.area - inter
                if (union > 0f && inter / union < .15f && a.area + b.area >= .72f * containerArea) {
                    return true
                }
            }
            return false
        }

        private fun intersectionArea(a: Panel, b: Panel): Float {
            val w = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0f)
            val h = (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).coerceAtLeast(0f)
            return w * h
        }

        /** Experimental rejection heuristics, never proof of crop or dialogue completeness. */
        internal fun decode(
            dets: Array<FloatArray>?,
            logits: Array<FloatArray>?,
            trace: GuidedTrace? = null,
            onPartial: ((List<Panel>) -> Unit)? = null,
            onSplashInset: ((Panel) -> Unit)? = null,
            partialOnly: Boolean = false,
            content: () -> Panel = { Panel.FULL_PAGE },
        ): List<Panel> {
            if (dets == null || logits == null || dets.size != logits.size) return trace.reject("output_shape")
            if (trace != null) {
                val scores = logits.mapNotNull { row ->
                    row.getOrNull(1)?.takeIf { it.isFinite() && it >= CANDIDATE_LOGIT }
                }
                trace.candidates = scores.size
                trace.minConfidence = scores.minOrNull()?.let { (1f / (1f + exp(-it))) }
                // Drawable candidates before guided-reading safety filters.
                trace.overlay = dets.indices.mapNotNull { i ->
                    val score = logits[i].getOrNull(1) ?: return@mapNotNull null
                    val row = dets[i]
                    if (!score.isFinite() || score < CANDIDATE_LOGIT ||
                        row.size != 4 || row.any { !it.isFinite() }) return@mapNotNull null
                    val (x, y, w, h) = row
                    if (x !in 0f..1f || y !in 0f..1f || w <= 0f || h <= 0f) return@mapNotNull null
                    val bounds = Panel(
                        (x - w / 2).coerceIn(0f, 1f), (y - h / 2).coerceIn(0f, 1f),
                        (x + w / 2).coerceIn(0f, 1f), (y + h / 2).coerceIn(0f, 1f),
                    )
                    bounds.takeIf { it.area > 0f }?.let { GuidedCandidate(it, 1f / (1f + exp(-score))) }
                }.sortedByDescending { it.confidence }.take(24)
            }
            val panels = buildList {
                for (i in dets.indices) {
                    val score = logits[i].getOrNull(1) ?: return trace.reject("logit_shape")
                    if (!score.isFinite()) return trace.reject("logit_nonfinite")
                    if (score < CANDIDATE_LOGIT) continue
                    val row = dets[i]
                    if (score < PREVIEW_LOGIT) {
                        if (partialOnly) continue
                        // Only confidence rejection gets a second look at the strong boxes.
                        onPartial?.invoke(decode(dets, logits, partialOnly = true))
                        return trace.reject("candidate_confidence")
                    }
                    if (row.size != 4 || row.any { !it.isFinite() }) return trace.reject("box_shape")
                    val (x, y, w, h) = row
                    if (x !in 0f..1f || y !in 0f..1f || w !in .06f..MAX_BLEED_SPAN || h !in .06f..MAX_BLEED_SPAN) {
                        return trace.reject("box_range")
                    }
                    val p = Panel(
                        (x - w / 2).coerceAtLeast(0f), (y - h / 2).coerceAtLeast(0f),
                        (x + w / 2).coerceAtMost(1f), (y + h / 2).coerceAtMost(1f),
                    )
                    if (p.area < .02f) return trace.reject("box_area")
                    add(p)
                }
            }
            val minPanels = if (partialOnly) 1 else 2
            if (panels.size !in minPanels..16) return trace.reject("candidate_count")
            // Intentional overlaps do not make a page unreliable. Keep actual duplicate and
            // page-sized noise guards for both complete and optional partial previews.
            val dominating = panels.firstOrNull { it.area >= DOMINATING_PANEL_AREA }
            if (dominating != null) {
                // Only this original two-strong-box case may offer a single optional inset.
                // The strong-only retry never receives the callback or reuses this exception.
                if (onSplashInset != null && panels.size == 2) {
                    val inset = panels.first { it !== dominating }
                    if (inset.area in .02f..0.30f && inset.width >= .06f && inset.height >= .06f &&
                        inset.left >= dominating.left && inset.top >= dominating.top &&
                        inset.right <= dominating.right && inset.bottom <= dominating.bottom
                    ) onSplashInset(inset)
                }
                return trace.reject("dominating_box")
            }
            if (!distinctPanels(panels)) return trace.reject("near_duplicate")
            if (partialOnly) return panels
            val union = unionCoverage(panels)
            trace?.union = union
            // Keep the original short-circuit: if raw coverage passes, no margin scan runs.
            trace?.reason = "coverage_error"
            val denominator = if (union >= .85f) 1f else coverageBounds(panels, content()).area
            val adjusted = union / denominator
            trace?.denominator = denominator
            trace?.adjusted = adjusted
            trace?.marginScanned = union < .85f
            if (!(adjusted >= .85f)) {
                onPartial?.invoke(panels)
                return trace.reject("coverage")
            }
            trace?.reason = "accepted"
            return panels
        }

        // Use symmetric overlap to reject similarly sized duplicate boxes. A small inset can
        // be contained by a much larger action panel without representing the same artwork.
        private fun distinctPanels(panels: List<Panel>): Boolean =
            panels.indices.all { i ->
                val a = panels[i]
                (i + 1 until panels.size).all { j ->
                    val b = panels[j]
                    val w = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0f)
                    val h = (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).coerceAtLeast(0f)
                    val intersection = w * h
                    intersection < .5f * (a.area + b.area - intersection)
                }
            }

        // Expand to enclose every box, so the unchanged numerator lies inside the scoring region.
        private fun coverageBounds(panels: List<Panel>, content: Panel): Panel = panels.fold(content) { box, p ->
            Panel(minOf(box.left, p.left), minOf(box.top, p.top), maxOf(box.right, p.right), maxOf(box.bottom, p.bottom))
        }

        private fun unionCoverage(panels: List<Panel>): Float {
            val x = panels.flatMap { listOf(it.left, it.right) }.distinct().sorted()
            val y = panels.flatMap { listOf(it.top, it.bottom) }.distinct().sorted()
            var area = 0f
            for (i in 1 until x.size) for (j in 1 until y.size) {
                val midX = (x[i - 1] + x[i]) / 2
                val midY = (y[j - 1] + y[j]) / 2
                if (panels.any { midX in it.left..it.right && midY in it.top..it.bottom }) {
                    area += (x[i] - x[i - 1]) * (y[j] - y[j - 1])
                }
            }
            return area
        }
    }
}
