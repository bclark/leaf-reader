package net.digitalbc.leafreader.detection

/**
 * Computes neighbor- and margin-aware display crop bounds for selected guided panels without
 * altering the underlying detected [Panel] coordinates used for ordering or preview outlines.
 *
 * Each panel edge is classified independently against non-nested neighbor stops on the page:
 *  - **Outer margin** (no neighbor on that side, near page trim): expands into the page margin.
 *  - **Open background** (no neighbor on that side, interior inset edge): adds a modest border
 *    allowance without pulling large strips of background art.
 *  - **Straight gutter** (`gap >= 0` to nearest neighbor): claims the inter-panel gutter plus a
 *    tight proportional border allowance (`<= 0.8%` of page and `<= 5%` of the smaller panel span).
 *  - **Diagonal / overlapping junction** (`gap < 0` where AABBs already overlap): adds a bounded
 *    proportional allowance (`<= 2.2%` of page and `<= 4%` of panel span) for obtuse corners.
 */
object PanelFraming {
    private const val MARGIN_SNAP_THRESHOLD = 0.07f
    private const val MAX_MARGIN_PAD = 0.048f
    private const val OPEN_BG_PAD = 0.018f
    private const val OPEN_BG_SPAN_FRAC = 0.08f
    private const val STRAIGHT_GUTTER_BLEED = 0.008f
    private const val STRAIGHT_SPAN_FRAC = 0.05f
    private const val MAX_GUTTER_PAD = 0.038f
    private const val DIAGONAL_PAD = 0.022f
    private const val DIAGONAL_SPAN_FRAC = 0.04f
    private const val CORNER_GUARD = 0.02f

    fun frame(panels: List<Panel>): List<Panel> {
        if (panels.isEmpty()) return panels
        return panels.map { p ->
            val framed = computeCropBounds(p, panels)
            Panel(p.left, p.top, p.right, p.bottom).also { it.cropBounds = framed }
        }
    }

    internal fun computeCropBounds(panel: Panel, allPanels: List<Panel>): Panel {
        val selfArea = panel.area
        val bw = panel.width
        val bh = panel.height

        fun sideExpand(side: Side): Float {
            val span = if (side == Side.LEFT || side == Side.RIGHT) bw else bh
            var nearestGap: Float? = null
            var nearestNeighborSpan = 1f

            for (other in allPanels) {
                if (other === panel) continue
                val otherArea = other.area
                val interW = (minOf(panel.right, other.right) - maxOf(panel.left, other.left)).coerceAtLeast(0f)
                val interH = (minOf(panel.bottom, other.bottom) - maxOf(panel.top, other.top)).coerceAtLeast(0f)
                val inter = interW * interH
                // Ignore nested-inset / large-background containment pairs.
                if (inter >= 0.75f * minOf(selfArea, otherArea) &&
                    maxOf(selfArea, otherArea) >= 2.5f * minOf(selfArea, otherArea)
                ) {
                    continue
                }

                val ovY = minOf(panel.bottom + CORNER_GUARD, other.bottom) - maxOf(panel.top - CORNER_GUARD, other.top)
                val ovX = minOf(panel.right + CORNER_GUARD, other.right) - maxOf(panel.left - CORNER_GUARD, other.left)
                val nSpan = if (side == Side.LEFT || side == Side.RIGHT) other.width else other.height

                val gap: Float? = when (side) {
                    Side.LEFT -> if (ovY > 0.005f && other.left < panel.left - 0.01f && other.right < panel.right - 0.02f) {
                        panel.left - other.right
                    } else null
                    Side.RIGHT -> if (ovY > 0.005f && other.right > panel.right + 0.01f && other.left > panel.left + 0.02f) {
                        other.left - panel.right
                    } else null
                    Side.TOP -> if (ovX > 0.005f && other.top < panel.top - 0.01f && other.bottom < panel.bottom - 0.02f) {
                        panel.top - other.bottom
                    } else null
                    Side.BOTTOM -> if (ovX > 0.005f && other.bottom > panel.bottom + 0.01f && other.top > panel.top + 0.02f) {
                        other.top - panel.bottom
                    } else null
                }

                if (gap != null && (nearestGap == null || gap < nearestGap)) {
                    nearestGap = gap
                    nearestNeighborSpan = nSpan
                }
            }

            val g = nearestGap
            return when {
                g == null -> when {
                    side == Side.LEFT && panel.left <= MARGIN_SNAP_THRESHOLD -> minOf(MAX_MARGIN_PAD, panel.left)
                    side == Side.TOP && panel.top <= MARGIN_SNAP_THRESHOLD -> minOf(MAX_MARGIN_PAD, panel.top)
                    side == Side.RIGHT && 1f - panel.right <= MARGIN_SNAP_THRESHOLD -> minOf(MAX_MARGIN_PAD, 1f - panel.right)
                    side == Side.BOTTOM && 1f - panel.bottom <= MARGIN_SNAP_THRESHOLD -> minOf(MAX_MARGIN_PAD, 1f - panel.bottom)
                    else -> minOf(OPEN_BG_PAD, OPEN_BG_SPAN_FRAC * span)
                }
                g >= 0f -> {
                    val bleed = minOf(STRAIGHT_GUTTER_BLEED, STRAIGHT_SPAN_FRAC * minOf(span, nearestNeighborSpan))
                    minOf(MAX_GUTTER_PAD, g + bleed)
                }
                else -> minOf(DIAGONAL_PAD, DIAGONAL_SPAN_FRAC * span)
            }
        }

        val dl = sideExpand(Side.LEFT)
        val dt = sideExpand(Side.TOP)
        val dr = sideExpand(Side.RIGHT)
        val db = sideExpand(Side.BOTTOM)
        return Panel(
            left = (panel.left - dl).coerceAtLeast(0f),
            top = (panel.top - dt).coerceAtLeast(0f),
            right = (panel.right + dr).coerceAtMost(1f),
            bottom = (panel.bottom + db).coerceAtMost(1f),
        )
    }

    private enum class Side { LEFT, TOP, RIGHT, BOTTOM }
}
