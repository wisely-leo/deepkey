package com.copydeep.deepkey.keyboard.gesture

import com.copydeep.deepkey.core.model.KeyType
/**
 * Temporary page/plane switch (holding 123 / #+= / #@¥ / ABC and sliding to a key).
 *
 * Parameterized by page token [P] so any keyboard pack's pages
 * ([com.copydeep.deepkey.core.model.KeyPageId] or [com.copydeep.deepkey.core.model.Plane])
 * share one state machine without collapsing multi-page packs onto 3 planes.
 */
class PlaneSwitchController<P : Any>(private val host: Host<P>) {

    interface Host<P : Any> {
        /** Movement threshold in pixels (`moveSlopPt * visualPtPx`). */
        val moveSlopPx: Float

        /** Page/plane before the switch key was pressed. */
        val currentPage: P

        /** Index of the key under (x, y), or -1. */
        fun keyIndexAt(x: Float, y: Float): Int

        fun keyTypeAt(index: Int): KeyType
        fun dismissPopup()
        fun setPage(page: P)

        /** Shows the character callout and schedules its long-press menu when present. */
        fun previewCharKey(pointerId: Int, keyIndex: Int, x: Float, y: Float)

        /** Cancels any pending long-press menu and dismisses a callout owned by [pointerId]. */
        fun clearPreview(pointerId: Int)
        fun updatePendingAccentX(pointerId: Int, x: Float) {}
        fun performKey(keyIndex: Int)
        fun invalidate()
    }

    /** Explicit interaction mode of an active temporary page/plane switch. */
    enum class Mode {
        /** Switch key held inside moveSlop, no second-finger interaction yet (lift stays on target page). */
        PENDING,
        /** Primary switch finger dragged past moveSlop to pick one target on the temporary page. */
        SLIDE,
        /** Primary switch finger held as a chord modifier while another finger interacts with the temporary page. */
        CHORD,
    }

    private data class State<P : Any>(
        val pointerId: Int,
        val returnPage: P,
        val downX: Float,
        val downY: Float,
        val originLeftPx: Float = Float.NaN,
        val originTopPx: Float = Float.NaN,
        val originRightPx: Float = Float.NaN,
        val originBottomPx: Float = Float.NaN,
        var mode: Mode = Mode.PENDING,
        var targetIndex: Int = -1,
        var onExcluded: Boolean = false,
    ) {
        fun containsOrigin(x: Float, y: Float): Boolean =
            originLeftPx.isFinite() &&
                x >= originLeftPx && x <= originRightPx &&
                y >= originTopPx && y <= originBottomPx
    }

    private var state: State<P>? = null

    /** Current interaction mode, or null when no temporary page switch is active. */
    val mode: Mode? get() = state?.mode

    val isActive: Boolean get() = state != null

    /** True while the switch finger itself is sliding across keys to pick a target. */
    val isSliding: Boolean get() = state?.mode == Mode.SLIDE

    /** True once a second finger has interacted with the temporary page (chord hold). */
    val isChordActive: Boolean get() = state?.mode == Mode.CHORD

    val activePointerId: Int get() = state?.pointerId ?: -1

    /** Key index currently previewed by the slide, or -1. */
    val targetKeyIndex: Int get() = state?.targetIndex ?: -1

    fun begin(
        pointerId: Int,
        targetPage: P,
        x: Float,
        y: Float,
        originLeftPx: Float = Float.NaN,
        originTopPx: Float = Float.NaN,
        originRightPx: Float = Float.NaN,
        originBottomPx: Float = Float.NaN,
    ) {
        host.dismissPopup()
        state = State(
            pointerId = pointerId,
            returnPage = host.currentPage,
            downX = x,
            downY = y,
            originLeftPx = originLeftPx,
            originTopPx = originTopPx,
            originRightPx = originRightPx,
            originBottomPx = originBottomPx,
        )
        host.setPage(targetPage)
        host.invalidate()
    }

    /**
     * Another finger interacted with the temporary page (key, candidate strip,
     * or pinyin bar) while the switch key was held. Promotes [Mode.PENDING] to
     * [Mode.CHORD] so minor drift on the switch finger never starts a slide,
     * and releasing the switch finger returns to the start page.
     */
    fun onChordInteraction() {
        val current = state ?: return
        if (current.mode == Mode.SLIDE) return
        current.mode = Mode.CHORD
        if (current.targetIndex >= 0) {
            current.targetIndex = -1
            host.clearPreview(current.pointerId)
        }
        current.onExcluded = false
    }

    fun update(pointerId: Int, x: Float, y: Float) {
        val current = state ?: return
        if (current.pointerId != pointerId) return
        if (current.mode == Mode.CHORD) return

        // The new page has a different key under the same finger (123 becomes
        // ABC / 拼音, or T9 `更多` stays in the same wide slot); a tap with slight
        // jitter inside slop or remaining on a switch key inside the origin key
        // bounds must stay PENDING instead of sliding and bouncing back.
        val dx = x - current.downX
        val dy = y - current.downY
        val slop = host.moveSlopPx
        val insideSlop = dx * dx + dy * dy < slop * slop
        val rawIndex = if (insideSlop) -1 else host.keyIndexAt(x, y)
        val stayPendingInOrigin = !insideSlop &&
            current.containsOrigin(x, y) &&
            rawIndex >= 0 &&
            isPageSwitchKeyType(host.keyTypeAt(rawIndex))
        if (insideSlop || stayPendingInOrigin) {
            val hadTarget = current.targetIndex >= 0
            current.mode = Mode.PENDING
            current.onExcluded = false
            current.targetIndex = -1
            if (hadTarget) {
                host.clearPreview(pointerId)
                host.invalidate()
            }
            return
        }

        current.mode = Mode.SLIDE
        val excluded = rawIndex >= 0 &&
            GesturePolicy.isPlaneSwitchSlideExcluded(host.keyTypeAt(rawIndex))
        current.onExcluded = excluded
        val target = if (excluded) -1 else rawIndex
        if (target == current.targetIndex) {
            if (target >= 0) host.updatePendingAccentX(pointerId, x)
            return
        }

        current.targetIndex = target
        val targetType = if (target >= 0) host.keyTypeAt(target) else null
        if (targetType == KeyType.CHAR ||
            targetType == KeyType.KAOMOJI ||
            targetType == KeyType.T9_LETTER ||
            targetType == KeyType.T9_PUNCT_CYCLE
        ) {
            host.previewCharKey(pointerId, target, x, y)
        } else {
            host.clearPreview(pointerId)
        }
        host.invalidate()
    }

    fun commit(pointerId: Int) {
        val current = state ?: return
        if (current.pointerId != pointerId) return

        val mode = current.mode
        val target = current.targetIndex
        val returnPage = current.returnPage
        val onExcluded = current.onExcluded
        state = null
        host.clearPreview(pointerId)

        when (mode) {
            Mode.CHORD -> {
                if (host.currentPage != returnPage) {
                    host.setPage(returnPage)
                }
            }
            Mode.PENDING -> Unit // Released on the switch key itself: stay on the new page.
            Mode.SLIDE -> {
                if (target < 0 || onExcluded) {
                    // Excluded key or outside the keys: no output, go back.
                    host.setPage(returnPage)
                } else {
                    when (host.keyTypeAt(target)) {
                        KeyType.SWITCH_NUMBERS,
                        KeyType.SWITCH_ALPHA,
                        KeyType.KAOMOJI,
                        -> host.performKey(target)
                        else -> {
                            val pageBefore = host.currentPage
                            host.performKey(target)
                            // Respect an auto-return page transition already performed by
                            // the committed character (e.g. jump punctuation returning to
                            // LETTERS) instead of overwriting it and rebuilding twice.
                            if (host.currentPage == pageBefore) {
                                host.setPage(returnPage)
                            }
                        }
                    }
                }
            }
        }
        host.invalidate()
    }

    fun cancel(revert: Boolean) {
        val current = state ?: return
        state = null
        host.clearPreview(current.pointerId)
        if (revert) host.setPage(current.returnPage)
        host.invalidate()
    }

    private fun isPageSwitchKeyType(type: KeyType): Boolean = when (type) {
        KeyType.SWITCH_ALPHA,
        KeyType.SWITCH_NUMBERS,
        KeyType.SWITCH_SYMBOLS,
        KeyType.T9_MORE,
        -> true
        else -> false
    }
}
