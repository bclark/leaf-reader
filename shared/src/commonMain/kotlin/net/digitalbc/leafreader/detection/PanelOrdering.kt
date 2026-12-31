package net.digitalbc.leafreader.detection

/**
 * Sorts detected panels into reading order using a **recursive X-Y cut with group-bounded straddle
 * tolerance**, plus side-by-side row clustering and nested-inset entry-corner ordering when a large
 * background panel overlaps everything.
 */
object PanelOrdering {

    /** A panel may cross a cut line by up to this fraction of its own length, provided that poke
     *  does not also span more than [GROUP_SPAN_TOLERANCE] of the crossed group's extent. */
    private const val STRADDLE_TOLERANCE = 0.25f
    private const val GROUP_SPAN_TOLERANCE = 0.50f

    /** In the no-clean-cut fallback, side-by-side panels (horizontal overlap <= [MAX_ROW_OVERLAP])
     *  whose tops lie within [ROW_BAND] of the row start read as a single horizontal row. */
    private const val ROW_BAND = 0.12f
    private const val MAX_ROW_OVERLAP = 0.35f

    fun order(panels: List<Panel>, rightToLeft: Boolean = false): List<Panel> {
        if (panels.size <= 1) return panels
        return cut(panels, rightToLeft)
    }

    private fun cut(panels: List<Panel>, rightToLeft: Boolean): List<Panel> {
        if (panels.size <= 1) return panels

        // Prefer a horizontal cut → rows, read top to bottom.
        findCut(panels, vertical = false, rightToLeft = rightToLeft)?.let { (top, bottom) ->
            return cut(top, rightToLeft) + cut(bottom, rightToLeft)
        }

        // Otherwise a vertical cut → columns, read by direction (right group first for manga).
        findCut(panels, vertical = true, rightToLeft = rightToLeft)?.let { (left, right) ->
            return if (rightToLeft) cut(right, rightToLeft) + cut(left, rightToLeft)
            else cut(left, rightToLeft) + cut(right, rightToLeft)
        }

        return fallbackOrder(panels, rightToLeft)
    }

    private fun findCut(
        panels: List<Panel>,
        vertical: Boolean,
        rightToLeft: Boolean,
    ): Pair<List<Panel>, List<Panel>>? {
        val start = { p: Panel -> if (vertical) p.left else p.top }
        val end = { p: Panel -> if (vertical) p.right else p.bottom }

        val minStart = panels.minOf(start)
        val maxEnd = panels.maxOf(end)
        val candidates = if (vertical && rightToLeft) {
            panels.map(start).distinct().sortedDescending()
        } else {
            panels.map(end).distinct().sorted()
        }

        for (line in candidates) {
            if (line <= minStart || line >= maxEnd) continue
            val first = mutableListOf<Panel>()
            val second = mutableListOf<Panel>()
            val intoFirst = mutableListOf<Float>()
            val intoSecond = mutableListOf<Float>()
            var valid = true
            for (p in panels) {
                val s = start(p)
                val e = end(p)
                when {
                    e <= line -> first.add(p)
                    s >= line -> second.add(p)
                    else -> {
                        val len = (e - s).coerceAtLeast(1e-4f)
                        val leftPart = line - s
                        val rightPart = e - line
                        val crossDepth = minOf(leftPart, rightPart)
                        if (crossDepth / len > STRADDLE_TOLERANCE) {
                            valid = false
                            break
                        }
                        val goFirst = if (vertical && rightToLeft) leftPart > rightPart else leftPart >= rightPart
                        if (goFirst) {
                            first.add(p)
                            intoSecond.add(rightPart)
                        } else {
                            second.add(p)
                            intoFirst.add(leftPart)
                        }
                    }
                }
            }
            if (!valid || first.isEmpty() || second.isEmpty()) continue
            val firstSpan = (line - first.minOf(start)).coerceAtLeast(1e-4f)
            val secondSpan = (second.maxOf(end) - line).coerceAtLeast(1e-4f)
            if (intoFirst.any { it / firstSpan > GROUP_SPAN_TOLERANCE }) continue
            if (intoSecond.any { it / secondSpan > GROUP_SPAN_TOLERANCE }) continue
            return first to second
        }
        return null
    }

    private fun fallbackOrder(panels: List<Panel>, rightToLeft: Boolean): List<Panel> {
        val n = panels.size
        val byTop = panels.indices.sortedWith(
            compareBy<Int> { panels[it].top }
                .thenBy { if (rightToLeft) -panels[it].right else panels[it].left },
        )
        val rows = ArrayList<MutableList<Int>>()
        for (idx in byTop) {
            val p = panels[idx]
            val row = rows.lastOrNull()
            val canJoin = row != null &&
                p.top - panels[row.first()].top <= ROW_BAND &&
                row.none { k ->
                    val other = panels[k]
                    val overlapX = minOf(p.right, other.right) - maxOf(p.left, other.left)
                    overlapX > MAX_ROW_OVERLAP * minOf(p.width, other.width)
                }
            if (canJoin && row != null) row.add(idx) else rows.add(mutableListOf(idx))
        }

        val baseSeq = rows.flatMap { row ->
            row.sortedBy { if (rightToLeft) -panels[it].right else panels[it].left }
        }
        val rank = IntArray(n)
        for (pos in baseSeq.indices) rank[baseSeq[pos]] = pos

        val adj = Array(n) { LinkedHashSet<Int>() }
        val indeg = IntArray(n)
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val rel = insetRelation(panels[i], panels[j], rightToLeft)
                if (rel < 0 && adj[i].add(j)) {
                    indeg[j]++
                } else if (rel > 0 && adj[j].add(i)) {
                    indeg[i]++
                }
            }
        }

        val ready = (0 until n).filterTo(ArrayList()) { indeg[it] == 0 }
        val out = ArrayList<Panel>(n)
        while (ready.isNotEmpty()) {
            ready.sortBy { rank[it] }
            val u = ready.removeAt(0)
            out.add(panels[u])
            for (v in adj[u]) {
                if (--indeg[v] == 0) ready.add(v)
            }
        }
        return if (out.size == n) out else baseSeq.map { panels[it] }
    }

    /**
     * When a smaller inset is contained inside (>=75% of its area) a >=2x larger background panel,
     * an inset positioned in the entry corner or top edge reads before the background; an inset in
     * the exit side or bottom strip reads after the background.
     */
    private fun insetRelation(a: Panel, b: Panel, rightToLeft: Boolean): Int {
        val interW = (minOf(a.right, b.right) - maxOf(a.left, b.left)).coerceAtLeast(0f)
        val interH = (minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)).coerceAtLeast(0f)
        val inter = interW * interH
        if (inter <= 0f) return 0
        val areaA = a.area
        val areaB = b.area
        val (small, large, aIsSmall) = if (areaA <= areaB) Triple(a, b, true) else Triple(b, a, false)
        val smallArea = minOf(areaA, areaB)
        val largeArea = maxOf(areaA, areaB)
        if (largeArea < 2f * smallArea || inter < 0.75f * smallArea) return 0

        val lw = large.width.coerceAtLeast(1e-4f)
        val lh = large.height.coerceAtLeast(1e-4f)
        val entryX = if (rightToLeft) (large.right - small.centerX) / lw else (small.centerX - large.left) / lw
        val relY = (small.centerY - large.top) / lh
        val smallFirst = (entryX < 0.40f && relY < 0.65f) || relY < 0.15f
        return if (aIsSmall) {
            if (smallFirst) -1 else 1
        } else {
            if (smallFirst) 1 else -1
        }
    }
}
