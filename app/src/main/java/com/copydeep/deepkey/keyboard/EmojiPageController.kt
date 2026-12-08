package com.copydeep.deepkey.keyboard

import android.view.MotionEvent
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.keyboard.emoji.EmojiHit
import com.copydeep.deepkey.keyboard.emoji.EmojiPageLayout
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import kotlin.math.abs

/**
 * Touch and scroll state for the continuous-scroll emoji picker:
 *  - Smooth column-major horizontal scrolling with inertia ([FlingScroller])
 *    and rubber-band overscroll bounce at both ends.
 *  - Nine bottom category icons supporting both tap-to-jump and press-and-drag
 *    scrubbing across categories.
 *  - Symmetric left Return and right Delete (with two-phase repeat) controls.
 *  - Vertical drags never scroll the grid; they only cancel a pending tap.
 */
internal class EmojiPageController(private val view: KeyboardView) {

    private enum class Control { RETURN, DELETE }

    var scrollPx = 0f
        private set

    var pressedHit: EmojiHit? = null
        private set

    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var dragOriginX = 0f
    private var dragOriginScrollPx = 0f
    private var isDragging = false
    private var verticalDrag = false
    private var pressedControl: Control? = null
    private var isCategoryDragging = false
    private var activeCategoryOverride: EmojiCategory? = null
    private var scrubCategoryIndex = -1

    val isReturnPressed: Boolean get() = pressedControl == Control.RETURN
    val isDeletePressed: Boolean get() = pressedControl == Control.DELETE

    private val bounceAnimator = FloatSettleAnimator()
    private val pressFeedbackTimer = DelayedTimer(view.handler)
    private var pressFeedbackFired = false
    private var enteredWhileEmpty = false
    private var pendingRestore: EmojiPageSnapshot? = null

    private val deleteRepeat = DeleteRepeatController(
        view.createDeleteRepeatHost(),
        view.tuning.deleteRepeat,
    )

    private val fling = FlingScroller(
        view = view,
        handler = view.handler,
        axis = FlingScroller.Axis.HORIZONTAL,
        fallbackFrameMs = view.tuning.animation.flingFrameMs,
        onScrollUpdate = { next ->
            scrollPx = next
            activeCategoryOverride = null
            view.onEmojiActiveCategoryUpdated(activeCategory())
            view.invalidate()
        },
    )

    private val layout: EmojiPageLayout? get() = view.emojiPageLayout

    /** Position preserved across orientation changes. */
    internal data class EmojiPageSnapshot(
        val category: EmojiCategory,
        val firstIndex: Int,
    )

    fun activeCategory(): EmojiCategory =
        activeCategoryOverride ?: layout?.activeCategory(scrollPx) ?: EmojiCategory.HISTORY

    fun isViewingHistory(): Boolean = activeCategory() == EmojiCategory.HISTORY

    fun resetForEntry() {
        cancel()
        pendingRestore = null
        val currentLayout = layout
        val hasCatalog = currentLayout?.hasCatalogEmoji == true
        enteredWhileEmpty = !hasCatalog
        scrollPx = currentLayout?.defaultScrollPx() ?: 0f
        activeCategoryOverride = null
        pressedHit = null
    }

    internal fun snapshot(): EmojiPageSnapshot {
        val currentLayout = layout
            ?: return EmojiPageSnapshot(EmojiCategory.SMILEYS_PEOPLE, 0)
        val (category, index) = currentLayout.visibleAnchor(scrollPx)
        return EmojiPageSnapshot(category = category, firstIndex = index)
    }

    internal fun restore(snapshot: EmojiPageSnapshot) {
        cancel()
        val currentLayout = layout
        if (currentLayout == null) {
            pendingRestore = snapshot
            return
        }
        if (snapshot.category != EmojiCategory.HISTORY && !currentLayout.hasCatalogEmoji) {
            pendingRestore = snapshot
            enteredWhileEmpty = true
            scrollPx = 0f
            activeCategoryOverride = null
            return
        }
        pendingRestore = null
        enteredWhileEmpty = false
        applyCategoryScroll(
            currentLayout = currentLayout,
            targetScrollPx = currentLayout.scrollForPosition(snapshot.category, snapshot.firstIndex),
            category = snapshot.category,
        )
    }

    /** Keeps the same logical emoji anchor when layout metrics or catalog change. */
    fun onLayoutChanged(previousAnchor: Pair<EmojiCategory, Int>) {
        val currentLayout = layout
        val hasCatalog = currentLayout?.hasCatalogEmoji == true
        cancel()
        if (currentLayout == null) {
            scrollPx = 0f
            activeCategoryOverride = null
            return
        }
        val restoreTarget = pendingRestore
        if (restoreTarget != null && (hasCatalog || restoreTarget.category == EmojiCategory.HISTORY)) {
            pendingRestore = null
            enteredWhileEmpty = false
            applyCategoryScroll(
                currentLayout = currentLayout,
                targetScrollPx = currentLayout.scrollForPosition(restoreTarget.category, restoreTarget.firstIndex),
                category = restoreTarget.category,
            )
            return
        }
        if (enteredWhileEmpty && hasCatalog) {
            enteredWhileEmpty = false
            scrollPx = currentLayout.defaultScrollPx()
            activeCategoryOverride = null
            return
        }
        scrollPx = currentLayout.scrollForPosition(previousAnchor.first, previousAnchor.second)
        activeCategoryOverride = null
    }

    fun currentAnchor(): Pair<EmojiCategory, Int> =
        layout?.visibleAnchor(scrollPx) ?: (EmojiCategory.SMILEYS_PEOPLE to 0)

    fun cancel() {
        pressFeedbackTimer.cancel()
        bounceAnimator.cancel()
        fling.reset()
        deleteRepeat.cancel()
        pointerId = -1
        pressedControl = null
        pressedHit = null
        isDragging = false
        verticalDrag = false
        isCategoryDragging = false
        scrubCategoryIndex = -1
        pressFeedbackFired = false
        val maxScroll = layout?.maxScrollPx ?: 0f
        scrollPx = scrollPx.coerceIn(0f, maxScroll)
    }

    fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> handleDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> Unit // one finger owns the page
            MotionEvent.ACTION_MOVE -> handleMove(event)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP,
            -> if (event.getPointerId(event.actionIndex) == pointerId) {
                handleUp(event)
            }
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    private fun handleDown(event: MotionEvent) {
        if (pointerId >= 0) return
        bounceAnimator.cancel()
        fling.stop()
        val index = event.actionIndex
        val id = event.getPointerId(index)
        val x = event.getX(index)
        val y = event.getY(index)
        pointerId = id
        downX = x
        downY = y
        verticalDrag = false
        isDragging = false
        isCategoryDragging = false
        pressedHit = null
        pressedControl = null
        scrubCategoryIndex = -1

        val pageMetrics = view.metrics.emojiPage
        val control = controlAt(x, y)
        if (control != null) {
            pressedControl = control
            view.feedback()
            if (control == Control.DELETE) deleteRepeat.start(id)
            fling.recycleTracker()
            view.invalidate()
            return
        }

        val currentLayout = layout
        val categoryCount = currentLayout?.categories?.size ?: 0
        val categoryIndex = pageMetrics.categoryIndexAt(x, y, categoryCount)
        if (categoryIndex >= 0) {
            isCategoryDragging = true
            scrubCategoryIndex = categoryIndex
            jumpToCategoryIndex(categoryIndex, vibrate = true)
            fling.recycleTracker()
            view.invalidate()
            return
        }

        val hit = currentLayout?.hitTest(scrollPx, x, y)
        if (hit != null) {
            pressedHit = hit
            // Delay the press haptic so a horizontal swipe starting on an
            // emoji does not trigger tap feedback.
            schedulePressFeedback()
        }
        fling.startTracking(event)
        view.invalidate()
    }

    private fun handleMove(event: MotionEvent) {
        val index = event.findPointerIndex(pointerId)
        if (index < 0) return
        val x = event.getX(index)
        val y = event.getY(index)
        val dx = x - downX
        val dy = y - downY
        fling.addMovement(event)

        if (isCategoryDragging) {
            val count = layout?.categories?.size ?: 0
            val catIndex = view.metrics.emojiPage.categoryIndexForX(x, count)
            if (catIndex >= 0 && catIndex != scrubCategoryIndex) {
                scrubCategoryIndex = catIndex
                jumpToCategoryIndex(catIndex, vibrate = true)
                view.invalidate()
            }
            return
        }

        val control = pressedControl
        if (control != null) {
            if (controlAt(x, y) != control) {
                if (control == Control.DELETE) deleteRepeat.cancel()
                pressedControl = null
                view.invalidate()
            }
            return
        }

        if (verticalDrag) return
        val slop = view.moveSlopPx
        if (!isDragging) {
            if (abs(dy) >= slop && abs(dy) > abs(dx)) {
                verticalDrag = true
                pressedHit = null
                pressFeedbackTimer.cancel()
                view.invalidate()
                return
            }
            if (abs(dx) >= slop && abs(dx) >= abs(dy)) {
                isDragging = true
                pressedHit = null
                pressFeedbackTimer.cancel()
                dragOriginX = x
                dragOriginScrollPx = scrollPx
                activeCategoryOverride = null
            }
        }
        if (isDragging) {
            val raw = dragOriginScrollPx - (x - dragOriginX)
            val next = applyOverscroll(raw)
            if (next != scrollPx) {
                scrollPx = next
                view.onEmojiActiveCategoryUpdated(activeCategory())
                view.invalidate()
            }
        }
    }

    private fun handleUp(event: MotionEvent) {
        val index = event.findPointerIndex(pointerId)
        val id = pointerId
        if (index < 0) {
            cancel()
            return
        }
        val x = event.getX(index)
        val y = event.getY(index)
        fling.addMovement(event)
        pressFeedbackTimer.cancel()

        if (isCategoryDragging) {
            isCategoryDragging = false
            cleanupPointer()
            return
        }

        val control = pressedControl
        pressedControl = null

        if (control != null) {
            deleteRepeat.cancel()
            if (controlAt(x, y) == control && control == Control.RETURN) {
                view.closeEmojiPage()
            }
            cleanupPointer()
            return
        }

        if (isDragging) {
            val maxScroll = layout?.maxScrollPx ?: 0f
            val (vx, _) = fling.computeVelocity(id)
            cleanupPointer()
            if (scrollPx < 0f || scrollPx > maxScroll) {
                bounceTo(scrollPx.coerceIn(0f, maxScroll))
            } else {
                fling.fling(scrollPx, -vx, maxScroll)
            }
            return
        }

        val initialHit = pressedHit
        if (!verticalDrag && initialHit != null) {
            val currentHit = layout?.hitTest(scrollPx, x, y)
            if (currentHit != null &&
                currentHit.sectionIndex == initialHit.sectionIndex &&
                currentHit.itemIndex == initialHit.itemIndex
            ) {
                if (!pressFeedbackFired) view.feedbackVibrate()
                view.listener?.onEmoji(initialHit.emoji)
            }
        }
        cleanupPointer()
    }

    private fun cleanupPointer() {
        pointerId = -1
        pressFeedbackTimer.cancel()
        fling.recycleTracker()
        isDragging = false
        verticalDrag = false
        pressedHit = null
        scrubCategoryIndex = -1
        pressFeedbackFired = false
        view.invalidate()
    }

    private fun schedulePressFeedback() {
        pressFeedbackFired = false
        pressFeedbackTimer.schedule(view.tuning.gestures.emojiPressFeedbackDelayMs) {
            if (pointerId >= 0 &&
                pressedHit != null &&
                !isDragging &&
                !verticalDrag &&
                !isCategoryDragging &&
                pressedControl == null
            ) {
                pressFeedbackFired = true
                view.feedbackVibrate()
            }
        }
    }

    private fun jumpToCategoryIndex(index: Int, vibrate: Boolean) {
        val currentLayout = layout ?: return
        val category = currentLayout.categories.getOrNull(index) ?: return
        val target = currentLayout.scrollForCategory(category)
        if (target < 0f) return
        enteredWhileEmpty = false
        bounceAnimator.cancel()
        fling.stop()
        pressedHit = null
        applyCategoryScroll(currentLayout, target, category)
        view.onEmojiActiveCategoryUpdated(category)
        if (vibrate) view.feedbackVibrate()
    }

    private fun applyCategoryScroll(
        currentLayout: EmojiPageLayout,
        targetScrollPx: Float,
        category: EmojiCategory,
    ) {
        scrollPx = targetScrollPx
        activeCategoryOverride = if (currentLayout.activeCategory(targetScrollPx) == category) {
            null
        } else {
            category
        }
    }

    private fun applyOverscroll(raw: Float): Float {
        val maxScroll = layout?.maxScrollPx ?: 0f
        val resist = view.tuning.gestures.emojiOverscrollResistance
        return when {
            raw < 0f -> raw * resist
            raw > maxScroll -> maxScroll + (raw - maxScroll) * resist
            else -> raw
        }
    }

    private fun bounceTo(target: Float) {
        bounceAnimator.animate(
            from = scrollPx,
            to = target,
            durationMs = view.tuning.animation.emojiPageSettleMs,
            onUpdate = { value ->
                scrollPx = value
                view.invalidate()
            },
            onEnd = {
                scrollPx = target
                view.invalidate()
            },
        )
    }

    private fun controlAt(x: Float, y: Float): Control? {
        val pageMetrics = view.metrics.emojiPage
        return when {
            pageMetrics.hitReturnControl(x, y) -> Control.RETURN
            pageMetrics.hitDeleteControl(x, y) -> Control.DELETE
            else -> null
        }
    }

    internal fun scrollPxForTest(): Float = scrollPx

    internal fun activeCategoryForTest(): EmojiCategory = activeCategory()

    internal fun pressedHitForTest(): EmojiHit? = pressedHit

    internal fun isAnimatingForTest(): Boolean = bounceAnimator.isRunning
}
