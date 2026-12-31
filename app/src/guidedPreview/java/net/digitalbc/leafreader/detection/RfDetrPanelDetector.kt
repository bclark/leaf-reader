package net.digitalbc.leafreader.detection

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import net.digitalbc.leafreader.BuildConfig
import net.digitalbc.leafreader.detection.GuidedPreviewDecoder.planInsetProbe
import net.digitalbc.leafreader.detection.GuidedPreviewDecoder.findInset
import net.digitalbc.leafreader.detection.GuidedPreviewDecoder.exactWhiteContentBounds
import net.digitalbc.leafreader.detection.GuidedPreviewDecoder.decodePage
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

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
        @Suppress("UNCHECKED_CAST")
        private fun plane(value: Any?): Array<FloatArray>? =
            ((value as? Array<*>)?.singleOrNull() as? Array<FloatArray>)
    }
}
