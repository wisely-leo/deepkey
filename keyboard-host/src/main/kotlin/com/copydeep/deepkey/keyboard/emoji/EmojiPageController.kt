package com.copydeep.deepkey.keyboard.emoji

import android.os.Handler
import android.view.MotionEvent
import android.view.View
import com.copydeep.deepkey.core.model.EmojiCategory
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.core.DelayedTapFeedback
import com.copydeep.deepkey.keyboard.core.DragAxis
import com.copydeep.deepkey.keyboard.core.FeedbackEvent
import com.copydeep.deepkey.keyboard.core.FlingScroller
import com.copydeep.deepkey.keyboard.core.LatchingControlPress
import com.copydeep.deepkey.keyboard.core.resolveDragAxis
import com.copydeep.deepkey.keyboard.gesture.DeleteRepeatController
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning

/**
 * Touch and scroll state for the continuous-scroll emoji picker:
 *  - Smooth column-major horizontal scrolling with inertia ([FlingScroller])
 *    and rubber-band overscroll bounce at both ends.
 *  - Nine bottom category icons supporting both tap-to-jump and press-and-drag
 *    scrubbing across categories.
 *  - Symmetric left Return and right Delete (with two-phase repeat) controls.
 *  - Vertical drags never scroll the grid; they only cancel a pending tap.
 */
class EmojiPageController(private val host: Host) {

    interface Host {
        val hostView: View
        val handler: Handler
        val tuning: KeyboardTuning
        val metrics: KeyboardMetrics
        val moveSlopPx: Float
        val layout: EmojiPageLayout?

        fun createDeleteRepeatHost(feedbackEvent: FeedbackEvent): DeleteRepeatController.Host
        fun feedback(event: FeedbackEvent)
        fun invalidate()
        fun onActiveCategoryUpdated(category: EmojiCategory)
        fun onEmojiSelected(emoji: String)
        fun onCloseRequested()
    }

    private enum class Control { RETURN, DELETE }

    var scrollPx = 0f
        private set

    var pressedHit: EmojiHit? = null
        private set

    private var pointerId = -1
    private var downX = 0f
    private var downY = 0f
    private var isDragging = false
    private var verticalDrag = false
    private val controlPress = LatchingControlPress<Control>()
    private var isCategoryDragging = false
    private var activeCategoryOverride: EmojiCategory? = null
    private var scrubCategoryIndex = -1

    val isReturnPressed: Boolean get() = controlPress.pressedTarget == Control.RETURN
    val isDeletePressed: Boolean get() = controlPress.pressedTarget == Control.DELETE

    private val tapFeedback = DelayedTapFeedback(
        handler = host.handler,
        delayMs = host.tuning.gestures.fullPagePressFeedbackDelayMs,
        onTrigger = { host.feedback(FeedbackEvent.KEY_STANDARD) },
    )
    private var enteredWhileEmpty = false
    private var pendingRestore: EmojiPageSnapshot? = null

    private val deleteRepeat = DeleteRepeatController(
        host.createDeleteRepeatHost(FeedbackEvent.KEY_DELETE),
        host.tuning.deleteRepeat,
    )

    private val fling = FlingScroller(
        view = host.hostView,
        handler = host.handler,
        axis = FlingScroller.Axis.HORIZONTAL,
        fallbackFrameMs = host.tuning.animation.flingFrameMs,
        gestures = host.tuning.gestures,
        onScrollUpdate = { next ->
            scrollPx = next
            activeCategoryOverride = null
            host.onActiveCategoryUpdated(activeCategory())
            host.invalidate()
        },
    )

    private val layout: EmojiPageLayout? get() = host.layout

    /** Position preserved across orientation changes. */
    data class EmojiPageSnapshot(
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

    fun snapshot(): EmojiPageSnapshot {
        val currentLayout = layout
            ?: return EmojiPageSnapshot(EmojiCategory.SMILEYS_PEOPLE, 0)
        val (category, index) = currentLayout.visibleAnchor(scrollPx)
        return EmojiPageSnapshot(category = category, firstIndex = index)
    }

    fun restore(snapshot: EmojiPageSnapshot) {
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

    fun emptyHistoryLabel(languageTag: String): String =
        KeyboardStrings.locale(languageTag).emojiRecentEmpty

    fun currentAnchor(): Pair<EmojiCategory, Int> =
        layout?.visibleAnchor(scrollPx) ?: (EmojiCategory.SMILEYS_PEOPLE to 0)

    fun cancel(notifyDeleteEnded: Boolean = true) {
        tapFeedback.cancel()
        fling.reset()
        deleteRepeat.cancel(notifyEnded = notifyDeleteEnded)
        pointerId = -1
        controlPress.reset()
        pressedHit = null
        isDragging = false
        verticalDrag = false
        isCategoryDragging = false
        scrubCategoryIndex = -1
        val maxScroll = layout?.maxScrollPx ?: 0f
        scrollPx = scrollPx.coerceIn(0f, maxScroll)
        host.invalidate()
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
        if (pointerId >= 0) {
            cancel(notifyDeleteEnded = true)
        }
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
        controlPress.reset()
        pressedHit = null
        scrubCategoryIndex = -1

        val pageMetrics = host.metrics.fullPage
        val control = controlAt(x, y)
        if (control != null) {
            controlPress.start(control)
            host.feedback(
                if (control == Control.DELETE) FeedbackEvent.KEY_DELETE else FeedbackEvent.KEY_STANDARD,
            )
            if (control == Control.DELETE) deleteRepeat.start(id)
            fling.recycleTracker()
            host.invalidate()
            return
        }

        val currentLayout = layout
        val categoryCount = currentLayout?.categories?.size ?: 0
        val categoryIndex = pageMetrics.categoryIndexAt(x, y, categoryCount)
        if (categoryIndex >= 0) {
            isCategoryDragging = true
            scrubCategoryIndex = categoryIndex
            jumpToCategoryIndex(categoryIndex, FeedbackEvent.KEY_STANDARD)
            fling.recycleTracker()
            host.invalidate()
            return
        }

        val hit = currentLayout?.hitTest(scrollPx, x, y)
        if (hit != null) {
            pressedHit = hit
            schedulePressFeedback()
        }
        fling.startTracking(event)
        host.invalidate()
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
            val catIndex = host.metrics.fullPage.categoryIndexForX(x, count)
            if (catIndex >= 0 && catIndex != scrubCategoryIndex) {
                scrubCategoryIndex = catIndex
                jumpToCategoryIndex(catIndex, FeedbackEvent.SELECTION_TICK)
                host.invalidate()
            }
            return
        }

        if (controlPress.isActive) {
            val previous = controlPress.pressedTarget
            if (controlPress.update(controlAt(x, y))) {
                if (previous == Control.DELETE) deleteRepeat.cancel()
                host.invalidate()
            }
            return
        }

        if (verticalDrag) return
        val slop = host.moveSlopPx
        if (!isDragging) {
            when (resolveDragAxis(dx, dy, slop)) {
                DragAxis.VERTICAL -> {
                    verticalDrag = true
                    pressedHit = null
                    tapFeedback.cancel()
                    host.invalidate()
                    return
                }
                DragAxis.HORIZONTAL -> {
                    isDragging = true
                    pressedHit = null
                    tapFeedback.cancel()
                    fling.beginDrag(
                        currentScrollPx = scrollPx,
                        downCoordPx = downX,
                        currentCoordPx = x,
                        slopPx = slop,
                        maxScrollPx = layout?.maxScrollPx ?: 0f,
                        viewportSpanPx = host.metrics.fullPage.gridWidthPx,
                    )
                    activeCategoryOverride = null
                }
                DragAxis.NONE -> Unit
            }
        }
        if (isDragging) {
            val next = fling.dragTo(
                coordPx = x,
                maxScrollPx = layout?.maxScrollPx ?: 0f,
                viewportSpanPx = host.metrics.fullPage.gridWidthPx,
            )
            if (next != scrollPx) {
                scrollPx = next
                host.onActiveCategoryUpdated(activeCategory())
                host.invalidate()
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

        if (isCategoryDragging) {
            isCategoryDragging = false
            cleanupPointer()
            fling.springBackIfOverscrolled(scrollPx, layout?.maxScrollPx ?: 0f)
            return
        }

        if (controlPress.isActive) {
            deleteRepeat.cancel()
            val closed = controlPress.finish(controlAt(x, y)) == Control.RETURN
            if (closed) {
                host.onCloseRequested()
            }
            cleanupPointer()
            if (!closed) {
                fling.springBackIfOverscrolled(scrollPx, layout?.maxScrollPx ?: 0f)
            }
            return
        }

        if (isDragging) {
            val maxScroll = layout?.maxScrollPx ?: 0f
            val velocity = fling.dominantAxisVelocity(id)
            cleanupPointer()
            fling.endDrag(
                currentScrollPx = scrollPx,
                velocityPxPerSec = velocity,
                maxScrollPx = maxScroll,
                viewportSpanPx = host.metrics.fullPage.gridWidthPx,
            )
            return
        }

        val initialHit = pressedHit
        if (!verticalDrag && initialHit != null) {
            val currentHit = layout?.hitTest(scrollPx, x, y)
            if (currentHit != null &&
                currentHit.sectionIndex == initialHit.sectionIndex &&
                currentHit.itemIndex == initialHit.itemIndex
            ) {
                tapFeedback.triggerIfNeeded()
                host.onEmojiSelected(initialHit.emoji)
            }
        }
        cleanupPointer()
        fling.springBackIfOverscrolled(scrollPx, layout?.maxScrollPx ?: 0f)
    }

    private fun cleanupPointer() {
        pointerId = -1
        tapFeedback.cancel()
        fling.recycleTracker()
        isDragging = false
        verticalDrag = false
        controlPress.reset()
        pressedHit = null
        scrubCategoryIndex = -1
        host.invalidate()
    }

    private fun schedulePressFeedback() {
        tapFeedback.schedule {
            pointerId >= 0 &&
                pressedHit != null &&
                !isDragging &&
                !verticalDrag &&
                !isCategoryDragging &&
                !controlPress.isActive
        }
    }

    private fun jumpToCategoryIndex(index: Int, feedback: FeedbackEvent?) {
        val currentLayout = layout ?: return
        val category = currentLayout.categories.getOrNull(index) ?: return
        val target = currentLayout.scrollForCategory(category)
        if (target < 0f) return
        enteredWhileEmpty = false
        fling.stop()
        pressedHit = null
        applyCategoryScroll(currentLayout, target, category)
        host.onActiveCategoryUpdated(category)
        feedback?.let(host::feedback)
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

    private fun controlAt(x: Float, y: Float): Control? {
        val pageMetrics = host.metrics.fullPage
        return when {
            pageMetrics.hitReturnControl(x, y) -> Control.RETURN
            pageMetrics.hitDeleteControl(x, y) -> Control.DELETE
            else -> null
        }
    }

    fun scrollPxForTest(): Float = scrollPx

    fun activeCategoryForTest(): EmojiCategory = activeCategory()

    fun pressedHitForTest(): EmojiHit? = pressedHit

    fun isAnimatingForTest(): Boolean = fling.isRunning
}
