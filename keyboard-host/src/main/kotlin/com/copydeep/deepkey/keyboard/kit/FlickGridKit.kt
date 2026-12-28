package com.copydeep.deepkey.keyboard.kit

import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.keyboard.tuning.GestureTuning
import com.copydeep.deepkey.keyboard.tuning.ResolvedCancelThresholds
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Pure-Kotlin axis-aligned bounds used by [FlickGridController] and cross-popup geometry. */
data class GridRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom

    fun squaredDistanceTo(x: Float, y: Float): Float {
        val dx = when {
            x < left -> left - x
            x > right -> x - right
            else -> 0f
        }
        val dy = when {
            y < top -> top - y
            y > bottom -> y - bottom
            else -> 0f
        }
        return dx * dx + dy * dy
    }
}

/** Cardinal direction for 4-way flick bubbles and cross / inverted-T long-press popups. */
enum class FlickDirection {
    LEFT,
    UP,
    RIGHT,
    DOWN,
}

/**
 * Character mapped to one direction of a flickable grid key.
 * [displayLabel] is rendered in the popup/bubble; [commitText] is dispatched on
 * release; [isLetterToken] indicates whether the option feeds a composing token
 * rather than committing a literal character.
 */
data class FlickOption(
    val displayLabel: String,
    val commitText: String,
    val isLetterToken: Boolean,
)

/**
 * Directional mapping for one flickable grid key.
 * 3-item keys leave [down] null (inverted-T popup, 3-way flick); 4-item keys
 * populate all 4 directions (full cross popup, 4-way flick).
 */
data class GridKeyDirections(
    val left: FlickOption,
    val up: FlickOption,
    val right: FlickOption,
    val down: FlickOption? = null,
) {
    operator fun get(direction: FlickDirection): FlickOption? = when (direction) {
        FlickDirection.LEFT -> left
        FlickDirection.UP -> up
        FlickDirection.RIGHT -> right
        FlickDirection.DOWN -> down
    }

    fun hasDirection(direction: FlickDirection): Boolean = get(direction) != null
}

/** Selection target inside an open cross / inverted-T long-press popup. */
enum class CrossPopupSelection {
    CENTER,
    LEFT,
    UP,
    RIGHT,
    DOWN,
    /** Finger dragged past the cancel threshold: popup remains visible with no blue highlight; lift cancels. */
    NONE,
    ;

    fun toDirectionOrNull(): FlickDirection? = when (this) {
        LEFT -> FlickDirection.LEFT
        UP -> FlickDirection.UP
        RIGHT -> FlickDirection.RIGHT
        DOWN -> FlickDirection.DOWN
        CENTER, NONE -> null
    }
}

/** Resolved rectangles for the center cell and valid arms of a cross / inverted-T popup. */
data class CrossPopupCells(
    val center: GridRect,
    val left: GridRect,
    val up: GridRect,
    val right: GridRect,
    val down: GridRect?,
) {
    fun rectFor(selection: CrossPopupSelection): GridRect? = when (selection) {
        CrossPopupSelection.CENTER -> center
        CrossPopupSelection.LEFT -> left
        CrossPopupSelection.UP -> up
        CrossPopupSelection.RIGHT -> right
        CrossPopupSelection.DOWN -> down
        CrossPopupSelection.NONE -> null
    }

    /**
     * Resolves the active cell of an open cross / inverted-T popup:
     * - Inside any valid cell selects that cell.
     * - Outside all cells, evaluates the smooth elliptical overflow past each
     *   valid cell's boundary using [cancelThresholds]:
     *   - Inside at least one valid cell's cancel envelope (`normSq < 1f`), snaps
     *     to the cell with the smallest normalized overflow.
     *   - Outside every valid cell's cancel envelope, returns [CrossPopupSelection.NONE].
     */
    fun hitTest(
        x: Float,
        y: Float,
        cancelThresholds: ResolvedCancelThresholds,
    ): CrossPopupSelection {
        if (center.contains(x, y)) return CrossPopupSelection.CENTER
        if (left.width > 0f && left.contains(x, y)) return CrossPopupSelection.LEFT
        if (up.contains(x, y)) return CrossPopupSelection.UP
        if (right.width > 0f && right.contains(x, y)) return CrossPopupSelection.RIGHT
        if (down != null && down.contains(x, y)) return CrossPopupSelection.DOWN

        var bestNearest = CrossPopupSelection.CENTER
        var bestDistSq = Float.POSITIVE_INFINITY
        var bestInEnvelope: CrossPopupSelection? = null
        var bestNormSq = 1f

        for (i in 0..4) {
            val sel: CrossPopupSelection
            val rect: GridRect?
            when (i) {
                0 -> {
                    sel = CrossPopupSelection.CENTER
                    rect = center
                }
                1 -> {
                    sel = CrossPopupSelection.LEFT
                    rect = left
                }
                2 -> {
                    sel = CrossPopupSelection.UP
                    rect = up
                }
                3 -> {
                    sel = CrossPopupSelection.RIGHT
                    rect = right
                }
                else -> {
                    sel = CrossPopupSelection.DOWN
                    rect = down
                }
            }
            if (rect == null || rect.width <= 0f || rect.height <= 0f) continue
            val d = rect.squaredDistanceTo(x, y)
            if (d < bestDistSq) {
                bestDistSq = d
                bestNearest = sel
            }
            if (cancelThresholds.hasAny) {
                val normSq = cancelThresholds.normalizedOverflowSquared(
                    overflowLeft = rect.left - x,
                    overflowRight = x - rect.right,
                    overflowUp = rect.top - y,
                    overflowDown = y - rect.bottom,
                )
                if (normSq < bestNormSq) {
                    bestNormSq = normSq
                    bestInEnvelope = sel
                }
            }
        }

        return if (cancelThresholds.hasAny) {
            bestInEnvelope ?: CrossPopupSelection.NONE
        } else {
            bestNearest
        }
    }

    companion object {
        /**
         * Builds the fused cross / inverted-T cell geometry aligned to the grid
         * pitch (`colPitchPx` horizontally, `rowPitchPx` vertically), shifting
         * horizontally into `[contentLeftPx, contentRightPx]` when a flick key
         * sits near the first/last column so side arms never collapse to zero width.
         */
        fun compute(
            keyBounds: GridRect,
            directions: GridKeyDirections,
            colPitchPx: Float,
            rowPitchPx: Float,
            contentLeftPx: Float,
            contentRightPx: Float,
        ): CrossPopupCells {
            val safePitch = max(0f, colPitchPx)
            val availableWidth = max(0f, contentRightPx - contentLeftPx)
            val armWidth = if (availableWidth > 0f) {
                min(safePitch, max(0f, (availableWidth - keyBounds.width) * 0.5f))
            } else {
                safePitch
            }
            val rawLeft = keyBounds.left - armWidth
            val rawRight = keyBounds.right + armWidth
            val shiftX = when {
                rawLeft < contentLeftPx -> contentLeftPx - rawLeft
                rawRight > contentRightPx -> contentRightPx - rawRight
                else -> 0f
            }
            val centerRect = if (shiftX == 0f) {
                keyBounds
            } else {
                GridRect(
                    left = keyBounds.left + shiftX,
                    top = keyBounds.top,
                    right = keyBounds.right + shiftX,
                    bottom = keyBounds.bottom,
                )
            }
            val leftRect = GridRect(centerRect.left - armWidth, centerRect.top, centerRect.left, centerRect.bottom)
            val rightRect = GridRect(centerRect.right, centerRect.top, centerRect.right + armWidth, centerRect.bottom)
            val upRect = GridRect(centerRect.left, centerRect.top - rowPitchPx, centerRect.right, centerRect.top)
            val downRect = if (directions.down != null) {
                GridRect(centerRect.left, centerRect.bottom, centerRect.right, centerRect.bottom + rowPitchPx)
            } else {
                null
            }
            return CrossPopupCells(
                center = centerRect,
                left = leftRect,
                up = upRect,
                right = rightRect,
                down = downRect,
            )
        }
    }
}

/** Snapshot of an open cross / inverted-T long-press popup for rendering. */
data class CrossPopupState(
    val keyId: String,
    val keyLabel: String,
    val directions: GridKeyDirections,
    val cells: CrossPopupCells,
    val selection: CrossPopupSelection,
)

/** Snapshot of an active 4-way flick pointed bubble for rendering. */
data class FlickBubbleState(
    val keyId: String,
    val keyBounds: GridRect,
    val direction: FlickDirection,
    val option: FlickOption,
)

/**
 * Pack-supplied key role and directional option lookup for [FlickGridController].
 * Keeps the gesture engine completely language- and layout-agnostic so T9,
 * Japanese Kana flick, or custom 3x4 grids can all reuse one state machine.
 */
interface FlickGridSpec {
    /** True for keys that lock on press and commit unconditionally on release. */
    fun isLockOnPressKey(type: KeyType): Boolean

    /** Returns the directional options for a flickable key, or null if not flickable. */
    fun directionsFor(type: KeyType, keyId: String): GridKeyDirections?

    /**
     * True when releasing on the center cell of an open cross popup should
     * directly commit `directions.left` instead of invoking `onCommitTap`
     * (e.g. cycling punctuation keys).
     */
    fun centerReleaseCommitsPrimaryOption(type: KeyType): Boolean = false
}

/**
 * Pure-Kotlin generic 4-way flick & cross / inverted-T long-press gesture
 * state machine for grid keyboard layouts (reused by Chinese T9 and available
 * to any third-party grid pack):
 *
 * - **Lock-on keys**: lock on press, stay highlighted regardless of finger
 *   travel, and always commit the locked key on release.
 * - **Flickable keys**:
 *   1. `PRESSED_INSIDE`: locked on press, highlighted, long-press timer armed.
 *   2. `OUTSIDE_CANCELLED`: outside key in an invalid direction; returning
 *      inside restores `PRESSED_INSIDE` without re-arming long-press.
 *   3. `FLICKING(dir)`: crossed edge into a valid direction sector; key blanks
 *      to pressed gray with a directional bubble; lifting commits the option.
 *   4. `CROSS_POPUP`: opened after holding in `PRESSED_INSIDE`; exclusive modal
 *      gesture with boundary-overflow elliptical deselection/cancellation.
 */
open class FlickGridController(
    private val host: Host,
    private val spec: FlickGridSpec,
    private val longPressMs: Long = GestureTuning().longPressMs,
) {

    interface Host {
        val moveSlopPx: Float
        val colPitchPx: Float
        val rowPitchPx: Float
        val contentLeftPx: Float
        val contentRightPx: Float

        fun crossPopupCancelThresholds(keyBounds: GridRect): ResolvedCancelThresholds

        fun canOpenCrossPopup(): Boolean
        fun isSlideCrossPopupStillTargeted(pointerId: Int, keyId: String): Boolean = true
        fun scheduleLongPress(pointerId: Int, delayMs: Long, action: () -> Unit)
        fun cancelLongPress(pointerId: Int)
        fun onCrossPopupOpened(pointerId: Int)
        fun onPressFeedback(type: KeyType)
        fun onLongPressOpenFeedback()
        fun onSelectionTickFeedback()
        fun onCommitTap(keyId: String, type: KeyType, commitText: String)
        fun onCommitFlickOption(option: FlickOption)
        fun invalidate()
    }

    private sealed interface Phase {
        data object LockedChar : Phase
        data object PressedInside : Phase
        data object OutsideCancelled : Phase
        data class Flicking(val direction: FlickDirection) : Phase
        data class CrossPopup(
            val cells: CrossPopupCells,
            val cancelThresholds: ResolvedCancelThresholds,
            var selection: CrossPopupSelection,
            val anchorX: Float,
            val anchorY: Float,
            var trackingStarted: Boolean,
        ) : Phase
    }

    private class Entry(
        val pointerId: Int,
        val keyId: String,
        val keyType: KeyType,
        val keyLabel: String,
        val tapCommitText: String,
        val bounds: GridRect,
        val hitBounds: GridRect,
        val directions: GridKeyDirections?,
        val downX: Float,
        val downY: Float,
        var phase: Phase,
        var longPressArmed: Boolean,
        var lastX: Float = downX,
        var lastY: Float = downY,
    )

    private class PendingSlideCrossPopup(
        val pointerId: Int,
        val keyId: String,
        val keyType: KeyType,
        val keyLabel: String,
        val tapCommitText: String,
        val bounds: GridRect,
        val directions: GridKeyDirections,
        var lastX: Float,
        var lastY: Float,
    )

    private val entries = ArrayList<Entry>(4)
    private val pendingSlidePopups = ArrayList<PendingSlideCrossPopup>(2)
    private var crossPopupPointerId = -1
    private var popupCacheDirty = true
    private var cachedCrossPopupState: CrossPopupState? = null
    private var cachedFlickBubbleState: FlickBubbleState? = null

    private fun findEntryIndex(pointerId: Int): Int {
        for (i in 0 until entries.size) {
            if (entries[i].pointerId == pointerId) return i
        }
        return -1
    }

    private fun findEntry(pointerId: Int): Entry? {
        val index = findEntryIndex(pointerId)
        return if (index >= 0) entries[index] else null
    }

    private fun putEntry(entry: Entry) {
        val index = findEntryIndex(entry.pointerId)
        if (index >= 0) {
            entries[index] = entry
        } else {
            entries.add(entry)
        }
    }

    private fun removeEntry(pointerId: Int): Entry? {
        val index = findEntryIndex(pointerId)
        return if (index >= 0) entries.removeAt(index) else null
    }

    private fun findPendingSlideIndex(pointerId: Int): Int {
        for (i in 0 until pendingSlidePopups.size) {
            if (pendingSlidePopups[i].pointerId == pointerId) return i
        }
        return -1
    }

    private fun putPendingSlide(pending: PendingSlideCrossPopup) {
        val index = findPendingSlideIndex(pending.pointerId)
        if (index >= 0) {
            pendingSlidePopups[index] = pending
        } else {
            pendingSlidePopups.add(pending)
        }
    }

    private fun removePendingSlide(pointerId: Int): PendingSlideCrossPopup? {
        val index = findPendingSlideIndex(pointerId)
        return if (index >= 0) pendingSlidePopups.removeAt(index) else null
    }

    val isCrossPopupActive: Boolean
        get() = crossPopupPointerId >= 0 && findEntry(crossPopupPointerId)?.phase is Phase.CrossPopup

    fun isCrossPopupActiveFor(pointerId: Int): Boolean =
        crossPopupPointerId == pointerId && findEntry(pointerId)?.phase is Phase.CrossPopup

    val crossPopupState: CrossPopupState?
        get() {
            ensurePopupCache()
            return cachedCrossPopupState
        }

    val flickBubbleState: FlickBubbleState?
        get() {
            ensurePopupCache()
            return cachedFlickBubbleState
        }

    private fun ensurePopupCache() {
        if (!popupCacheDirty) return
        popupCacheDirty = false
        val crossEntry = if (crossPopupPointerId >= 0) findEntry(crossPopupPointerId) else null
        val crossPhase = crossEntry?.phase as? Phase.CrossPopup
        val crossDirs = crossEntry?.directions
        if (crossEntry != null && crossPhase != null && crossDirs != null) {
            cachedCrossPopupState = CrossPopupState(
                keyId = crossEntry.keyId,
                keyLabel = crossEntry.keyLabel,
                directions = crossDirs,
                cells = crossPhase.cells,
                selection = crossPhase.selection,
            )
            cachedFlickBubbleState = null
            return
        }
        cachedCrossPopupState = null
        var flickResult: FlickBubbleState? = null
        for (i in 0 until entries.size) {
            val entry = entries[i]
            val flick = entry.phase as? Phase.Flicking ?: continue
            val option = entry.directions?.get(flick.direction) ?: continue
            flickResult = FlickBubbleState(
                keyId = entry.keyId,
                keyBounds = entry.bounds,
                direction = flick.direction,
                option = option,
            )
            break
        }
        cachedFlickBubbleState = flickResult
    }

    private fun invalidatePopupState() {
        popupCacheDirty = true
        host.invalidate()
    }

    /** Key ID whose cap should render blank pressed gray under a flick bubble. */
    val blankKeyId: String?
        get() = flickBubbleState?.keyId

    /** True when [keyId] should paint its pressed highlight. */
    fun isKeyHighlighted(keyId: String): Boolean {
        val count = entries.size
        if (count == 0) return false
        for (i in 0 until count) {
            val entry = entries[i]
            if (entry.keyId != keyId) continue
            when (entry.phase) {
                Phase.LockedChar,
                Phase.PressedInside,
                is Phase.Flicking,
                -> return true
                Phase.OutsideCancelled,
                is Phase.CrossPopup,
                -> Unit
            }
        }
        return false
    }

    fun ownsPointer(pointerId: Int): Boolean = findEntryIndex(pointerId) >= 0

    /** Invokes [action] for each active pointer ID; returns true if [action] short-circuited. */
    fun forEachActivePointer(action: (Int) -> Boolean): Boolean {
        for (i in 0 until entries.size) {
            if (action(entries[i].pointerId)) return true
        }
        return false
    }

    private fun hasOtherFlickingPointer(pointerId: Int): Boolean {
        for (i in 0 until entries.size) {
            val entry = entries[i]
            if (entry.pointerId != pointerId && entry.phase is Phase.Flicking) return true
        }
        return false
    }

    fun onPointerDown(
        pointerId: Int,
        keyId: String,
        keyType: KeyType,
        keyLabel: String,
        tapCommitText: String,
        bounds: GridRect,
        x: Float,
        y: Float,
        hitBounds: GridRect = bounds,
    ): Boolean {
        val lockOn = spec.isLockOnPressKey(keyType)
        val directions = spec.directionsFor(keyType, keyId)
        if (!lockOn && directions == null) return false

        // Ignore secondary touches while an exclusive cross popup is open.
        if (isCrossPopupActive) return true

        cancelSlideCrossPopup(pointerId)
        cancelEntryTimer(pointerId)
        val phase: Phase = if (lockOn) Phase.LockedChar else Phase.PressedInside
        val entry = Entry(
            pointerId = pointerId,
            keyId = keyId,
            keyType = keyType,
            keyLabel = keyLabel,
            tapCommitText = tapCommitText,
            bounds = bounds,
            hitBounds = hitBounds,
            directions = directions,
            downX = x,
            downY = y,
            phase = phase,
            longPressArmed = !lockOn,
        )
        putEntry(entry)
        host.onPressFeedback(keyType)

        if (!lockOn && directions != null) {
            host.scheduleLongPress(pointerId, longPressMs) {
                openCrossPopup(pointerId)
            }
        }
        invalidatePopupState()
        return true
    }

    fun onPointerMove(pointerId: Int, x: Float, y: Float) {
        val entry = findEntry(pointerId) ?: return
        entry.lastX = x
        entry.lastY = y
        when (val phase = entry.phase) {
            Phase.LockedChar -> return

            is Phase.CrossPopup -> {
                if (!phase.trackingStarted) {
                    if (hypot(x - phase.anchorX, y - phase.anchorY) < host.moveSlopPx) {
                        return
                    }
                    phase.trackingStarted = true
                }
                val next = phase.cells.hitTest(
                    x = x,
                    y = y,
                    cancelThresholds = phase.cancelThresholds,
                )
                if (next != phase.selection) {
                    phase.selection = next
                    if (next != CrossPopupSelection.NONE) {
                        host.onSelectionTickFeedback()
                    }
                    invalidatePopupState()
                }
                return
            }

            Phase.PressedInside -> {
                val dirs = entry.directions ?: return
                val dx = x - entry.downX
                val dy = y - entry.downY
                val dist = hypot(dx, dy)
                if (entry.longPressArmed && dist >= host.moveSlopPx) {
                    disarmLongPress(entry)
                }
                if (entry.hitBounds.contains(x, y)) {
                    return
                }
                disarmLongPress(entry)
                val dir = sectorOutsideBounds(entry.hitBounds, x, y)
                entry.phase = if (dirs.hasDirection(dir) && !hasOtherFlickingPointer(pointerId)) {
                    Phase.Flicking(dir)
                } else {
                    Phase.OutsideCancelled
                }
                invalidatePopupState()
            }

            Phase.OutsideCancelled -> {
                val dirs = entry.directions ?: return
                if (entry.hitBounds.contains(x, y)) {
                    entry.phase = Phase.PressedInside
                    invalidatePopupState()
                    return
                }
                val dir = sectorOutsideBounds(entry.hitBounds, x, y)
                if (dirs.hasDirection(dir) && !hasOtherFlickingPointer(pointerId)) {
                    entry.phase = Phase.Flicking(dir)
                    invalidatePopupState()
                }
            }

            is Phase.Flicking -> {
                val dirs = entry.directions ?: return
                if (entry.hitBounds.contains(x, y)) {
                    entry.phase = Phase.PressedInside
                    invalidatePopupState()
                    return
                }
                val nextDir = sectorOutsideBounds(entry.hitBounds, x, y).takeIf(dirs::hasDirection)
                if (nextDir == null) {
                    entry.phase = Phase.OutsideCancelled
                    invalidatePopupState()
                } else if (nextDir != phase.direction) {
                    entry.phase = Phase.Flicking(nextDir)
                    invalidatePopupState()
                }
            }
        }
    }

    fun onPointerUp(pointerId: Int): Boolean {
        val entry = removeEntry(pointerId) ?: return false
        popupCacheDirty = true
        disarmLongPress(entry)
        if (crossPopupPointerId == pointerId) {
            crossPopupPointerId = -1
        }
        when (val phase = entry.phase) {
            Phase.LockedChar,
            Phase.PressedInside,
            -> host.onCommitTap(entry.keyId, entry.keyType, entry.tapCommitText)

            Phase.OutsideCancelled -> Unit

            is Phase.Flicking -> {
                val option = entry.directions?.get(phase.direction)
                if (option != null) {
                    host.onCommitFlickOption(option)
                }
            }

            is Phase.CrossPopup -> when (val selected = phase.selection) {
                CrossPopupSelection.NONE -> Unit
                CrossPopupSelection.CENTER -> {
                    if (spec.centerReleaseCommitsPrimaryOption(entry.keyType)) {
                        val primaryOption = entry.directions?.left
                        if (primaryOption != null) {
                            host.onCommitFlickOption(primaryOption)
                        }
                    } else {
                        host.onCommitTap(entry.keyId, entry.keyType, entry.tapCommitText)
                    }
                }
                else -> {
                    val option = selected.toDirectionOrNull()?.let { entry.directions?.get(it) }
                    if (option != null) {
                        host.onCommitFlickOption(option)
                    }
                }
            }
        }
        host.invalidate()
        return true
    }

    fun scheduleSlideCrossPopup(
        pointerId: Int,
        keyId: String,
        keyType: KeyType,
        keyLabel: String,
        tapCommitText: String,
        bounds: GridRect,
        x: Float,
        y: Float,
    ) {
        cancelSlideCrossPopup(pointerId)
        if (isCrossPopupActive) return
        val directions = spec.directionsFor(keyType, keyId) ?: return
        putPendingSlide(
            PendingSlideCrossPopup(
                pointerId = pointerId,
                keyId = keyId,
                keyType = keyType,
                keyLabel = keyLabel,
                tapCommitText = tapCommitText,
                bounds = bounds,
                directions = directions,
                lastX = x,
                lastY = y,
            ),
        )
        host.scheduleLongPress(pointerId, longPressMs) {
            openSlideCrossPopup(pointerId)
        }
    }

    fun updateSlideCrossPopupPosition(pointerId: Int, x: Float, y: Float) {
        val idx = findPendingSlideIndex(pointerId)
        if (idx < 0) return
        val pending = pendingSlidePopups[idx]
        pending.lastX = x
        pending.lastY = y
    }

    fun cancelSlideCrossPopup(pointerId: Int) {
        if (removePendingSlide(pointerId) != null) {
            host.cancelLongPress(pointerId)
        }
    }

    fun clearOtherPointers(keepPointerId: Int = -1) {
        var changed = false
        for (i in pendingSlidePopups.size - 1 downTo 0) {
            val id = pendingSlidePopups[i].pointerId
            if (id == keepPointerId) continue
            host.cancelLongPress(id)
            pendingSlidePopups.removeAt(i)
        }
        if (entries.isEmpty()) return
        for (i in entries.size - 1 downTo 0) {
            val entry = entries[i]
            val id = entry.pointerId
            if (id == keepPointerId) continue
            disarmLongPress(entry)
            if (crossPopupPointerId == id) crossPopupPointerId = -1
            entries.removeAt(i)
            changed = true
        }
        if (changed) invalidatePopupState()
    }

    fun clear() {
        clearOtherPointers(keepPointerId = -1)
    }

    private fun openSlideCrossPopup(pointerId: Int) {
        val pending = removePendingSlide(pointerId) ?: return
        if (!host.canOpenCrossPopup()) return
        if (!host.isSlideCrossPopupStillTargeted(pointerId, pending.keyId)) return
        val entry = Entry(
            pointerId = pointerId,
            keyId = pending.keyId,
            keyType = pending.keyType,
            keyLabel = pending.keyLabel,
            tapCommitText = pending.tapCommitText,
            bounds = pending.bounds,
            hitBounds = pending.bounds,
            directions = pending.directions,
            downX = pending.lastX,
            downY = pending.lastY,
            phase = Phase.PressedInside,
            longPressArmed = false,
        )
        putEntry(entry)
        activateCrossPopup(pointerId, entry, pending.directions)
    }

    private fun openCrossPopup(pointerId: Int) {
        val entry = findEntry(pointerId) ?: return
        if (entry.phase != Phase.PressedInside) return
        val dirs = entry.directions ?: return
        if (!host.canOpenCrossPopup()) return
        entry.longPressArmed = false
        activateCrossPopup(pointerId, entry, dirs)
    }

    private fun activateCrossPopup(pointerId: Int, entry: Entry, dirs: GridKeyDirections) {
        val cells = CrossPopupCells.compute(
            keyBounds = entry.bounds,
            directions = dirs,
            colPitchPx = host.colPitchPx,
            rowPitchPx = host.rowPitchPx,
            contentLeftPx = host.contentLeftPx,
            contentRightPx = host.contentRightPx,
        )
        val anchorX = entry.lastX
        val anchorY = entry.lastY
        crossPopupPointerId = pointerId
        entry.phase = Phase.CrossPopup(
            cells = cells,
            cancelThresholds = host.crossPopupCancelThresholds(entry.bounds),
            selection = CrossPopupSelection.CENTER,
            anchorX = anchorX,
            anchorY = anchorY,
            trackingStarted = cells.center.contains(anchorX, anchorY),
        )
        popupCacheDirty = true
        clearOtherPointers(keepPointerId = pointerId)
        host.onCrossPopupOpened(pointerId)
        host.onLongPressOpenFeedback()
        invalidatePopupState()
    }

    private fun disarmLongPress(entry: Entry) {
        if (!entry.longPressArmed) return
        entry.longPressArmed = false
        host.cancelLongPress(entry.pointerId)
    }

    private fun cancelEntryTimer(pointerId: Int) {
        findEntry(pointerId)?.let(::disarmLongPress)
    }

    companion object {
        fun dominantDirection(dx: Float, dy: Float): FlickDirection =
            if (abs(dx) >= abs(dy)) {
                if (dx < 0f) FlickDirection.LEFT else FlickDirection.RIGHT
            } else {
                if (dy < 0f) FlickDirection.UP else FlickDirection.DOWN
            }

        /**
         * Resolves the cardinal sector of a point outside [bounds] using
         * aspect-normalized offsets so the 4 sector rays pass cleanly through
         * the 4 corners of [bounds].
         */
        fun sectorOutsideBounds(bounds: GridRect, x: Float, y: Float): FlickDirection {
            val halfW = max(1f, bounds.width * 0.5f)
            val halfH = max(1f, bounds.height * 0.5f)
            val nx = (x - bounds.centerX) / halfW
            val ny = (y - bounds.centerY) / halfH
            return dominantDirection(nx, ny)
        }
    }
}
