package net.digitalbc.leafreader.ui.reader

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import net.digitalbc.leafreader.detection.Panel
import net.digitalbc.leafreader.detection.GuidedTrace
import net.digitalbc.leafreader.detection.PanelOrdering
import net.digitalbc.leafreader.detection.RfDetrPanelDetector
import kotlin.math.roundToInt

internal const val GUIDED_PREVIEW_ENABLED = true

/** Private preview. Explicit whole-page turns use the reader's normal navigation. */
@Composable
internal fun GuidedPrototype(
    page: Bitmap,
    pageNumber: Int,
    pageCount: Int,
    rtl: Boolean,
    turningPage: Boolean,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val detector = remember { RfDetrPanelDetector(context) }
    var showCandidates by remember(pageNumber) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var finished by remember(page, pageNumber, rtl) { mutableStateOf(false) }
    var inspection by remember(page, pageNumber, rtl) { mutableStateOf<GuidedTrace?>(null) }
    var panels by remember(page, pageNumber, rtl) { mutableStateOf(emptyList<Panel>()) }
    var partial by remember(page, pageNumber, rtl) { mutableStateOf(false) }
    var splashInset by remember(page, pageNumber, rtl) { mutableStateOf(false) }
    var topInsets by remember(page, pageNumber, rtl) { mutableStateOf(false) }
    var busy by remember(page, pageNumber, rtl) { mutableStateOf(true) }
    var selected by remember(page, pageNumber, rtl) { mutableIntStateOf(-1) }
    var showLowerPage by remember(page, pageNumber, rtl) { mutableStateOf(false) }
    var showReport by remember(page, pageNumber, rtl) { mutableStateOf(false) }
    val lowerPage = remember(partial, splashInset, topInsets, panels) {
        guidedLowerPage(partial && !splashInset && !topInsets, panels)
    }
    DisposableEffect(detector) { onDispose { detector.close() } }
    LaunchedEffect(page, pageNumber, rtl) {
        val result = detector.detect(page)
        panels = PanelOrdering.order(result.panels, rtl)
        inspection = result.inspection
        partial = result.partial
        splashInset = result.splashInset
        topInsets = result.topInsets
        busy = false
    }
    val activePanel = if (showLowerPage) lowerPage else panels.getOrNull(selected)
    val target = activePanel?.cropBounds ?: activePanel ?: Panel.FULL_PAGE
    val camera = key(page, pageNumber, rtl) {
        animateValueAsState(
            targetValue = target,
            typeConverter = PanelConverterForGuidedView,
            animationSpec = tween(if (activePanel == null) 480 else 360, easing = FastOutSlowInEasing),
            label = "Guided View camera",
        )
    }
    val dim by animateFloatAsState(
        targetValue = if (activePanel == null) 0f else .66f,
        animationSpec = tween(300),
        label = "Guided View surroundings",
    )
    fun wholePage() {
        selected = -1
        showLowerPage = false
    }
    fun forward() {
        if (busy || turningPage) return
        when {
            showLowerPage -> wholePage()
            selected in 0 until panels.lastIndex -> selected++
            selected >= 0 -> { wholePage(); finished = true }
            !finished && panels.isNotEmpty() -> selected = 0
            finished && camera.value != Panel.FULL_PAGE -> Unit
            pageNumber < pageCount -> onNextPage()
        }
    }
    fun backward() {
        if (busy || turningPage) return
        when {
            showLowerPage -> wholePage()
            selected >= 0 -> selected--
            finished && panels.isNotEmpty() -> { selected = panels.lastIndex; finished = false }
            pageNumber > 1 -> onPreviousPage()
        }
    }
    val onForward by rememberUpdatedState(::forward)
    val onBackward by rememberUpdatedState(::backward)
    val status = when {
        turningPage -> "Opening page…"
        busy -> "Checking this page locally…"
        showLowerPage -> "Lower page · Manual view"
        panels.isEmpty() -> "Whole page · No reliable panel sequence"
        selected >= 0 -> "${if (partial) "Area" else "Panel"} ${selected + 1} of ${panels.size}"
        partial -> "Partial preview · ${panels.size} areas · ${if (rtl) "RTL" else "LTR"}"
        else -> "${panels.size} panels · ${if (rtl) "RTL" else "LTR"}"
    }
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MaterialTheme(
            colorScheme = colors.copy(primary = colors.tertiary, onPrimary = colors.onTertiary),
            typography = Typography(),
        ) {
            if (showReport) {
                GuidedIssueReport(
                    pageNumber = pageNumber,
                    rtl = rtl,
                    offeredStops = panels.size,
                    rawCandidates = inspection?.candidates,
                    reason = inspection?.reason,
                    mode = when {
                        panels.isEmpty() -> "whole_page"
                        splashInset -> "inset_preview"
                        partial -> "partial_preview"
                        else -> "guided"
                    },
                    currentStop = (selected + 1).takeIf { it > 0 },
                    onClose = { showReport = false },
                )
            }
            Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                val artPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
                val dest = remember { RectF() }
                Canvas(
                    Modifier.fillMaxSize()
                        .semantics {
                            stateDescription = "Page $pageNumber of $pageCount. $status"
                            customActions = listOf(
                                CustomAccessibilityAction("Forward") { onForward(); true },
                                CustomAccessibilityAction("Back") { onBackward(); true },
                                CustomAccessibilityAction("Whole page") { wholePage(); true },
                            )
                        }
                        .pointerInput(page, rtl) {
                            detectTapGestures { tap ->
                                if ((tap.x >= size.width / 2f) != rtl) onForward() else onBackward()
                            }
                        },
                ) {
                    val region = camera.value
                    val draw = computePageDraw(region, page.width, page.height, size.width, size.height)
                    clipRect {
                        dest.set(draw.left, draw.top, draw.left + draw.scaledWidth, draw.top + draw.scaledHeight)
                        drawContext.canvas.nativeCanvas.drawBitmap(page, null, dest, artPaint)
                        if (dim > 0f) {
                            val left = (draw.left + region.left * draw.scaledWidth).coerceIn(0f, size.width)
                            val right = (draw.left + region.right * draw.scaledWidth).coerceIn(left, size.width)
                            val top = (draw.top + region.top * draw.scaledHeight).coerceIn(0f, size.height)
                            val bottom = (draw.top + region.bottom * draw.scaledHeight).coerceIn(top, size.height)
                            val shade = Color.Black.copy(alpha = dim)
                            drawRect(shade, size = Size(size.width, top))
                            drawRect(shade, Offset(0f, bottom), Size(size.width, size.height - bottom))
                            drawRect(shade, Offset(0f, top), Size(left, bottom - top))
                            drawRect(shade, Offset(right, top), Size(size.width - right, bottom - top))
                        }
                        if (showCandidates && region == Panel.FULL_PAGE) {
                            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                color = android.graphics.Color.BLACK
                                textSize = 13.dp.toPx()
                                typeface = android.graphics.Typeface.DEFAULT_BOLD
                            }
                            inspection?.overlay?.forEachIndexed { index, candidate ->
                                val p = candidate.bounds
                                val x = draw.left + p.left * draw.scaledWidth
                                val y = draw.top + p.top * draw.scaledHeight
                                val label = "#${index + 1} ${(candidate.confidence * 100).roundToInt()}%"
                                val labelWidth = paint.measureText(label) + 8.dp.toPx()
                                val labelX = minOf(x, draw.left + draw.scaledWidth - labelWidth).coerceAtLeast(draw.left)
                                val labelY = minOf(y, draw.top + draw.scaledHeight - 20.dp.toPx()).coerceAtLeast(draw.top)
                                drawRect(Color.Cyan, Offset(x, y), Size(p.width * draw.scaledWidth, p.height * draw.scaledHeight), style = Stroke(2.dp.toPx()))
                                drawRect(Color.Cyan, Offset(labelX, labelY), Size(labelWidth, 20.dp.toPx()))
                                drawContext.canvas.nativeCanvas.drawText(label, labelX + 4.dp.toPx(), labelY + 15.dp.toPx(), paint)
                            }
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    IconButton(
                        onClick = { menuOpen = true },
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = Color.Black.copy(alpha = .78f), contentColor = Color.White,
                        ),
                    ) { Icon(Icons.Filled.MoreVert, contentDescription = "Guided View controls") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        Text("Page $pageNumber of $pageCount · $status", Modifier.widthIn(max = 280.dp).padding(12.dp))
                        Text(
                            if (partial) "Some panels or dialogue may be missed."
                            else "Tap an edge to move. Check the whole page for missed dialogue.",
                            Modifier.widthIn(max = 280.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        DropdownMenuItem(text = { Text("Whole page") }, onClick = { wholePage(); menuOpen = false })
                        if (panels.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text(if (topInsets) "Preview three insets" else "Start this page") },
                                enabled = !busy && !turningPage,
                                onClick = { finished = false; showLowerPage = false; selected = 0; menuOpen = false },
                            )
                        }
                        if (inspection != null) {
                            DropdownMenuItem(
                                text = { Text(if (showCandidates) "Hide candidates" else "Show candidates") },
                                onClick = { showCandidates = !showCandidates; wholePage(); menuOpen = false },
                            )
                            if (showCandidates) {
                                Text(
                                    "${inspection?.overlay?.size ?: 0} candidates · ${inspection?.reason.orEmpty().replace('_', ' ')}. Numbers identify boxes, not reading order.",
                                    Modifier.widthIn(max = 280.dp).padding(12.dp),
                                )
                            }
                        }
                        if (lowerPage != null) DropdownMenuItem(
                            text = { Text("View lower page") },
                            onClick = { showLowerPage = true; menuOpen = false },
                        )
                        DropdownMenuItem(text = { Text("Previous page") }, enabled = !busy && !turningPage && pageNumber > 1,
                            onClick = { onPreviousPage(); menuOpen = false })
                        DropdownMenuItem(text = { Text("Next page") }, enabled = !busy && !turningPage && pageNumber < pageCount,
                            onClick = { onNextPage(); menuOpen = false })
                        DropdownMenuItem(text = { Text("Report issue") }, enabled = !busy && !turningPage,
                            onClick = { showReport = true; menuOpen = false })
                        DropdownMenuItem(text = { Text("Back to reader") }, onClick = onClose)
                    }
                }
            }
        }
    }
}


private val PanelConverterForGuidedView =
    androidx.compose.animation.core.TwoWayConverter<Panel, androidx.compose.animation.core.AnimationVector4D>(
        convertToVector = { androidx.compose.animation.core.AnimationVector4D(it.left, it.top, it.right, it.bottom) },
        convertFromVector = { Panel(it.v1, it.v2, it.v3, it.v4) },
    )
