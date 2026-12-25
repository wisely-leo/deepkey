package com.copydeep.deepkey.ime
import android.annotation.SuppressLint
import android.graphics.Matrix
import android.graphics.RectF
import android.os.Build
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.TextBoundsInfo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Screen-space rectangle of the editor's text box, used to keep drags inside it. */
data class CursorBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val isValid: Boolean get() = right > left && bottom > top
    fun clampX(x: Float): Float = x.coerceIn(left, right)
    fun clampY(y: Float): Float = y.coerceIn(top, bottom)

    /** Top of a bar of [height] centered on [centerY], kept fully inside the box. */
    fun clampBarTop(centerY: Float, height: Float): Float {
        val maxTop = (bottom - height).coerceAtLeast(top)
        return (centerY - height / 2f).coerceIn(top, maxTop)
    }
}

/** Side of the text box that an edge drag scrolls toward. */
enum class CursorEdgeDirection(val step: Int) {
    LEFT(-1),
    RIGHT(1),
    UP(-1),
    DOWN(1);

    val isVertical: Boolean get() = this == UP || this == DOWN
}

/**
 * Pure edge-scroll trigger: as soon as the preview cursor sits at an edge of
 * the text box and the drag is still pushing that way (`trendX` < 0 left,
 * > 0 right; `trendY` < 0 up, > 0 down), that edge scrolls. Merely being at
 * an edge without the outward push does not scroll, and no distance has to be
 * travelled from where the gesture started. When two edges are in reach (a
 * corner) the closer edge wins.
 */
object PreviewCursorScroll {
    fun direction(
        dragX: Float,
        dragY: Float,
        trendX: Int,
        trendY: Int,
        box: CursorBox?,
        edgeMarginX: Float,
        edgeMarginY: Float,
    ): CursorEdgeDirection? {
        if (box == null || !box.isValid) return null
        var best: CursorEdgeDirection? = null
        var bestDistance = Float.MAX_VALUE
        // On each axis only the edge the cursor sits nearer to can scroll;
        // when two axes are in reach (a corner) the closer edge wins. Written
        // without a capturing helper so a drag sample allocates nothing.
        val leftDistance = dragX - box.left
        val rightDistance = box.right - dragX
        if (leftDistance <= rightDistance) {
            if (trendX < 0 && leftDistance <= edgeMarginX) {
                best = CursorEdgeDirection.LEFT
                bestDistance = leftDistance
            }
        } else if (trendX > 0 && rightDistance <= edgeMarginX) {
            best = CursorEdgeDirection.RIGHT
            bestDistance = rightDistance
        }
        val topDistance = dragY - box.top
        val bottomDistance = box.bottom - dragY
        if (topDistance <= bottomDistance) {
            if (trendY < 0 && topDistance <= edgeMarginY && topDistance < bestDistance) {
                best = CursorEdgeDirection.UP
            }
        } else if (trendY > 0 && bottomDistance <= edgeMarginY && bottomDistance < bestDistance) {
            best = CursorEdgeDirection.DOWN
        }
        return best
    }
}

/**
 * Pure vertical edge-scroll step, driven by the visible range the editor
 * reported through API34 text bounds.
 *
 * The caret is landed just outside the visible range — the first character
 * below it when scrolling down, the character just above it when scrolling
 * up — so the editor scrolls exactly one line into view. A step that did not
 * widen the range toward the scroll direction means the text's edge is
 * already on screen, and the scroll must stop. Placing the caret this way
 * needs no vertical DPAD key, so the key can never escape the focused
 * editor.
 */
object PreviewCursorLineScroll {
    /**
     * Offset to place the caret on for one vertical scroll step, or null when
     * the visible range [visibleStart, visibleEnd) shows the text boundary.
     * [previousStart]/[previousEnd] are the range the previous step was
     * issued against; pass negative values before the first step.
     */
    fun target(
        visibleStart: Int,
        visibleEnd: Int,
        previousStart: Int,
        previousEnd: Int,
        down: Boolean,
    ): Int? {
        if (visibleEnd <= visibleStart) return null
        if (previousStart >= 0 && previousEnd >= previousStart) {
            val progressed = if (down) visibleEnd > previousEnd else visibleStart < previousStart
            if (!progressed) return null
        }
        val offset = if (down) visibleEnd else visibleStart - 1
        return if (offset < 0) null else offset
    }
}

/**
 * Distance-based acceleration for the dragged cursor: short drags stay 1:1 so
 * precise character placement still feels glued to the finger; once the drag
 * passes [flatDistance] the cursor travels faster, ramping smoothly from 1x
 * to [maxGain] over [rampDistance]. The travel is a pure function of the
 * total drag displacement, so the cursor responds on the same frame and
 * retraces its exact path when the finger moves back.
 */
object PreviewCursorAcceleration {
    fun travel(dx: Float, flatDistance: Float, rampDistance: Float, maxGain: Float): Float {
        val magnitude = abs(dx)
        if (magnitude <= flatDistance || rampDistance <= 0f || maxGain <= 1f) return dx
        val extra = magnitude - flatDistance
        val gainRange = maxGain - 1f
        val accelerated = if (extra <= rampDistance) {
            flatDistance + extra + gainRange * extra * extra / (2f * rampDistance)
        } else {
            flatDistance + rampDistance + gainRange * rampDistance / 2f +
                maxGain * (extra - rampDistance)
        }
        return if (dx < 0f) -accelerated else accelerated
    }
}

/**
 * Pure geometry for the space-bar trackpad's preview cursor: which text
 * insertion offset the editor reported closest to a dragged point.
 *
 * The caller passes whatever coordinate space the boxes were mapped into
 * (screen pixels at runtime; simple rectangles in tests).
 */
object PreviewCursorLocator {

    /** One character box the editor reported, with its text offset. */
    data class CharBox(
        val index: Int,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    )

    /** A caret position the preview cursor can sit at, inside the reported text. */
    data class Insertion(
        val offset: Int,
        val x: Float,
        val top: Float,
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
class PreviewCursorSnapIndex(boxes: List<PreviewCursorLocator.CharBox>) {

    private class Line(
        val boxes: Array<PreviewCursorLocator.CharBox>,
        val top: Float,
        val bottom: Float,
    )

    private val lines: Array<Line>
    /** Union of every reported character box, or null without boxes. */
    val bounds: CursorBox? = if (boxes.isEmpty()) {
        null
    } else {
        CursorBox(
            left = boxes.minOf { it.left },
            top = boxes.minOf { it.top },
            right = boxes.maxOf { it.right },
            bottom = boxes.maxOf { it.bottom },
        ).takeIf { it.isValid }
    }
    init {
        // Text bounds snapshots already list boxes by ascending index; skip
        // the extra copy/sort for them, since edge scrolling rebuilds an index
        // every 50ms tick.
        val ordered = if (isIndexOrdered(boxes)) boxes else boxes.sortedBy { it.index }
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
    fun locate(x: Float, y: Float): Int? = locateInsertion(x, y)?.offset

    /**
     * Nearest caret position to ([x], [y]): the insertion offset a drop
     * lands on, together with the geometry of the reported text line there.
     */
    fun locateInsertion(x: Float, y: Float): PreviewCursorLocator.Insertion? {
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

    private fun isIndexOrdered(boxes: List<PreviewCursorLocator.CharBox>): Boolean {
        for (i in 1 until boxes.size) {
            if (boxes[i].index < boxes[i - 1].index) return false
        }
        return true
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

    private fun locateInLine(line: Line, x: Float): PreviewCursorLocator.Insertion {
        val first = line.boxes[0]
        var bestOffset = first.index
        var bestX = first.left
        var bestDx = abs(x - bestX)
        for (box in line.boxes) {
            val beforeDx = abs(x - box.left)
            if (beforeDx < bestDx) {
                bestDx = beforeDx
                bestX = box.left
                bestOffset = box.index
            }
            val afterDx = abs(x - box.right)
            if (afterDx < bestDx) {
                bestDx = afterDx
                bestX = box.right
                bestOffset = box.index + 1
            }
        }
        return PreviewCursorLocator.Insertion(bestOffset, bestX, line.top, line.bottom)
    }
}

/**
 * Reads the pieces of a [CursorAnchorInfo] the trackpad cursor needs, already
 * converted into screen pixels through the anchor's local-to-screen matrix:
 * the caret marker a drag starts from, the editor's text box, and the
 * composing span a drop is mapped into.
 */
class PreviewCursorAnchor(private val info: CursorAnchorInfo) {
    private val matrix: Matrix? = info.matrix?.let { Matrix(it) }
    val composingStart: Int = info.composingTextStart
    val composingText: String = info.composingText?.toString().orEmpty()
    val composingLength: Int = composingText.length

    /** Where the editor's real caret is (screen pixels), or null if unreported. */
    val insertionMarker: RectF? = readInsertionMarker()

    /** Bounds of the editor's text box (screen pixels), when the editor reports it. */
    val editorBox: CursorBox? = readEditorBox()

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

    private fun readEditorBox(): CursorBox? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val raw = info.editorBoundsInfo?.editorBounds ?: return null
        val mapped = if (matrix == null) RectF(raw) else mapRect(raw)
        if (mapped.width() <= 0f || mapped.height() <= 0f) return null
        return CursorBox(mapped.left, mapped.top, mapped.right, mapped.bottom)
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
@SuppressLint("NewApi") // TextBoundsInfo 为 API 34+；唯一构造点由 TrackpadCursorController 的 SDK_INT 守卫覆盖
class TextBoundsAnchor(private val info: TextBoundsInfo) {
    private val matrix = Matrix().also { info.getMatrix(it) }

    /** First text offset covered by this snapshot. */
    val startIndex: Int = info.startIndex

    /** Text offset just past the last character covered by this snapshot. */
    val endIndex: Int = info.endIndex
    private val snapIndex: PreviewCursorSnapIndex? by lazy(LazyThreadSafetyMode.NONE) {
        runCatching { buildIndex() }.getOrNull()
    }

    /** The insertion offset nearest to a screen point, or null without boxes. */
    fun locate(x: Float, y: Float): Int? = snapIndex?.locate(x, y)

    /** The caret bar nearest to a screen point, or null without boxes. */
    fun locateInsertion(x: Float, y: Float): PreviewCursorLocator.Insertion? =
        snapIndex?.locateInsertion(x, y)

    /** Union of the boxes this snapshot reported, or null without boxes. */
    val contentBox: CursorBox? get() = snapIndex?.bounds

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