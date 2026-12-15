package com.copydeep.deepkey.ime

import android.graphics.Matrix
import android.graphics.RectF
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.TextBoundsInfo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure geometry for the space-bar trackpad's preview cursor: which text
 * insertion offset the editor reported closest to a dragged point.
 *
 * The caller passes whatever coordinate space the boxes were mapped into
 * (screen pixels at runtime; simple rectangles in tests).
 */
internal object PreviewCursorLocator {

    /** One character box the editor reported, with its text offset. */
    data class CharBox(
        val index: Int,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    )

    /**
     * Returns the insertion offset nearest to ([x], [y]) among [boxes], or
     * null when no box was reported.
     *
     * The line whose vertical span is closest to [y] wins; on that line the
     * caret snaps to the nearest character boundary, so a preview cursor
     * dropped inside a word can land between two letters instead of only at
     * the ends.
     */
    fun locate(boxes: List<CharBox>, x: Float, y: Float): Int? =
        if (boxes.isEmpty()) null else PreviewCursorSnapIndex(boxes).locate(x, y)
}

/**
 * Pre-built, query-ready view of one anchor's character boxes. Grouping the
 * lines once turns every drag sample into an allocation-free scan instead of
 * a sort plus line grouping per frame.
 */
internal class PreviewCursorSnapIndex(boxes: List<PreviewCursorLocator.CharBox>) {

    private class Line(
        val boxes: Array<PreviewCursorLocator.CharBox>,
        val top: Float,
        val bottom: Float,
    )

    private val lines: Array<Line>

    init {
        val ordered = boxes.sortedBy { it.index }
        val built = ArrayList<Line>()
        var start = 0
        while (start < ordered.size) {
            var end = start + 1
            while (end < ordered.size && sameLine(ordered[start], ordered[end])) end++
            val lineBoxes = ordered.subList(start, end).toTypedArray()
            var top = Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            for (box in lineBoxes) {
                top = min(top, box.top)
                bottom = max(bottom, box.bottom)
            }
            built.add(Line(lineBoxes, top, bottom))
            start = end
        }
        lines = built.toTypedArray()
    }

    /** Nearest insertion offset to ([x], [y]), or null without boxes. */
    fun locate(x: Float, y: Float): Int? {
        if (lines.isEmpty()) return null
        var chosen = lines[0]
        var bestDistance = verticalDistance(chosen, y)
        for (i in 1 until lines.size) {
            val line = lines[i]
            val distance = verticalDistance(line, y)
            if (distance < bestDistance) {
                bestDistance = distance
                chosen = line
            }
        }
        return locateInLine(chosen, x)
    }

    private fun sameLine(first: PreviewCursorLocator.CharBox, box: PreviewCursorLocator.CharBox): Boolean {
        val height = max(first.bottom - first.top, box.bottom - box.top)
        if (height <= 0f) return abs(first.top - box.top) < 1f
        val firstCenter = (first.top + first.bottom) / 2f
        val center = (box.top + box.bottom) / 2f
        return abs(center - firstCenter) <= height * 0.6f
    }

    private fun verticalDistance(line: Line, y: Float): Float = when {
        y < line.top -> line.top - y
        y > line.bottom -> y - line.bottom
        else -> 0f
    }

    private fun locateInLine(line: Line, x: Float): Int {
        val first = line.boxes[0]
        var bestOffset = first.index
        var bestDx = abs(x - first.left)
        for (box in line.boxes) {
            val before = abs(x - box.left)
            if (before < bestDx) {
                bestDx = before
                bestOffset = box.index
            }
            val after = abs(x - box.right)
            if (after < bestDx) {
                bestDx = after
                bestOffset = box.index + 1
            }
        }
        return bestOffset
    }
}

/**
 * Reads the pieces of a [CursorAnchorInfo] the preview cursor needs, already
 * converted into screen pixels through the anchor's local-to-screen matrix.
 *
 * The character boxes are parsed once and cached: a drag samples the anchor
 * many times per second and must not re-probe the editor each frame.
 */
internal class PreviewCursorAnchor(private val info: CursorAnchorInfo) {
    private val matrix: Matrix? = info.matrix?.let { Matrix(it) }
    val selectionStart: Int = info.selectionStart
    val composingStart: Int = info.composingTextStart
    val composingText: String = info.composingText?.toString().orEmpty()
    val composingLength: Int = composingText.length

    private val boxes: List<PreviewCursorLocator.CharBox> by lazy(LazyThreadSafetyMode.NONE) {
        readCharBoxes()
    }
    private val snapIndex: PreviewCursorSnapIndex by lazy(LazyThreadSafetyMode.NONE) {
        PreviewCursorSnapIndex(boxes)
    }

    /** Where the editor's real caret is (screen pixels), or null if unreported. */
    val insertionMarker: RectF? = readInsertionMarker() ?: readFallbackMarker()

    /** The insertion offset nearest to a screen point, or null without boxes. */
    fun locate(x: Float, y: Float): Int? = snapIndex.locate(x, y)

    /**
     * Every character box the editor reported around the caret, in screen
     * pixels. Editors report a contiguous block around the cursor; probing
     * stops after [PROBE_MISS_GAP] consecutive missing indices so a sparse
     * report cannot turn into an unbounded scan.
     */
    private fun readCharBoxes(): List<PreviewCursorLocator.CharBox> {
        val out = ArrayList<PreviewCursorLocator.CharBox>()
        val center = if (selectionStart >= 0) selectionStart else composingStart.coerceAtLeast(0)
        var misses = 0
        var index = center - 1
        var steps = 0
        while (index >= 0 && misses < PROBE_MISS_GAP && steps < PROBE_MAX_STEPS) {
            if (readBox(index, out)) misses = 0 else misses++
            index--
            steps++
        }
        misses = 0
        index = center
        steps = 0
        while (steps < PROBE_MAX_STEPS && misses < PROBE_MISS_GAP) {
            if (readBox(index, out)) misses = 0 else misses++
            index++
            steps++
        }
        return out
    }

    private fun readBox(index: Int, out: MutableList<PreviewCursorLocator.CharBox>): Boolean {
        val bounds = info.getCharacterBounds(index) ?: return false
        if (bounds.width() <= 0f || bounds.height() <= 0f) return false
        val mapped = if (matrix == null) bounds else mapRect(bounds)
        if (mapped.width() <= 0f || mapped.height() <= 0f) return false
        out.add(
            PreviewCursorLocator.CharBox(
                index = index,
                left = mapped.left,
                top = mapped.top,
                right = mapped.right,
                bottom = mapped.bottom,
            ),
        )
        return true
    }

    private fun readInsertionMarker(): RectF? {
        val top = info.insertionMarkerTop
        val bottom = info.insertionMarkerBottom
        if (bottom <= top) return null
        val horizontal = info.insertionMarkerHorizontal
        val start = mapPoint(horizontal, top)
        val end = mapPoint(horizontal, bottom)
        val rect = RectF(
            min(start.first, end.first),
            min(start.second, end.second),
            max(start.first, end.first),
            max(start.second, end.second),
        )
        if (rect.height() <= 0f) return null
        return rect
    }

    private fun readFallbackMarker(): RectF? {
        if (boxes.isEmpty()) return null
        val at = boxes.firstOrNull { it.index == selectionStart }
        if (at != null) return RectF(at.left, at.top, at.left, at.bottom)
        val before = boxes.firstOrNull { it.index == selectionStart - 1 }
        if (before != null) return RectF(before.right, before.top, before.right, before.bottom)
        val any = boxes.first()
        return RectF(any.left, any.top, any.left, any.bottom)
    }

    private fun mapPoint(x: Float, y: Float): Pair<Float, Float> {
        val current = matrix ?: return x to y
        val point = floatArrayOf(x, y)
        current.mapPoints(point)
        return point[0] to point[1]
    }

    private fun mapRect(source: RectF): RectF {
        val mapped = RectF(source)
        matrix?.mapRect(mapped)
        return mapped
    }

    private companion object {
        const val PROBE_MISS_GAP = 64
        const val PROBE_MAX_STEPS = 4096
    }
}

/**
 * Character boxes reported by `InputConnection.requestTextBoundsInfo` (API 34+).
 * Unlike [CursorAnchorInfo], that call covers plain text as well, so editors
 * that implement it need no composing span for the trackpad drag to snap.
 *
 * The bounds come in the editor's coordinates and its matrix maps them to
 * screen pixels, the same contract [PreviewCursorAnchor] relies on. The whole
 * range is parsed once per request so drag samples reuse the built index.
 */
internal class TextBoundsAnchor(private val info: TextBoundsInfo) {
    private val matrix = Matrix().also { info.getMatrix(it) }
    private val startIndex: Int = info.startIndex
    private val endIndex: Int = info.endIndex
    private val snapIndex: PreviewCursorSnapIndex? by lazy(LazyThreadSafetyMode.NONE) {
        runCatching { buildIndex() }.getOrNull()
    }

    /** The insertion offset nearest to a screen point, or null without boxes. */
    fun locate(x: Float, y: Float): Int? = snapIndex?.locate(x, y)

    private fun buildIndex(): PreviewCursorSnapIndex {
        val boxes = ArrayList<PreviewCursorLocator.CharBox>()
        val rect = RectF()
        for (index in startIndex until endIndex) {
            info.getCharacterBounds(index, rect)
            if (rect.width() <= 0f || rect.height() <= 0f) continue
            matrix.mapRect(rect)
            boxes.add(
                PreviewCursorLocator.CharBox(
                    index = index,
                    left = rect.left,
                    top = rect.top,
                    right = rect.right,
                    bottom = rect.bottom,
                ),
            )
        }
        return PreviewCursorSnapIndex(boxes)
    }
}