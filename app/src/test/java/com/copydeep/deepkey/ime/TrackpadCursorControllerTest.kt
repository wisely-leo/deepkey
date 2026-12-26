package com.copydeep.deepkey.ime

import android.view.View
import android.view.inputmethod.InputConnection
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * [TrackpadCursorController] 的守卫与回退路径单测。
 *
 * 完整的拖动几何依赖 API34 的 `CursorAnchorInfo` / `RectF`，JVM 单测里无法构造，
 * 这里覆盖不启动会话、请求前不触碰编辑器、SDK 不支持时回退原生步进等分支。
 */
class TrackpadCursorControllerTest {

    private class FakeHost : TrackpadCursorController.Host {
        override var dragMode: TrackpadDragMode = TrackpadDragMode.PREVIEW
        override val connection: InputConnection? = null
        override var chineseComposing: Boolean = false
        override var trackpadCursorEnabled: Boolean = true
        override var cursorIndex: Int = -1
        override var hasSelection: Boolean = false
        override val overlayHost: View? = null
        override val accentColor: Int = 0xFF007AFF.toInt()

        var unsupportedCount = 0
        val posted = mutableListOf<Runnable>()
        val delayed = mutableListOf<Pair<Runnable, Long>>()
        val removed = mutableListOf<Runnable>()
        val appliedOffsets = mutableListOf<Int>()
        val scrollOffsets = mutableListOf<Int>()

        override fun post(runnable: Runnable) {
            posted += runnable
        }

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            delayed += runnable to delayMs
        }

        override fun removeCallbacks(runnable: Runnable) {
            removed += runnable
        }

        override fun applyOffset(anchor: PreviewCursorAnchor, offset: Int, refresh: Boolean) {
            appliedOffsets += offset
        }

        override fun scrollCaretTo(offset: Int, direction: CursorEdgeDirection): Boolean {
            scrollOffsets += offset
            return false
        }

        override fun onBoundsUnsupported() {
            unsupportedCount++
        }
    }

    @Test
    fun dragModeNoneNeverStartsSession() {
        val host = FakeHost().apply { dragMode = TrackpadDragMode.NONE }
        val controller = TrackpadCursorController(host)

        controller.onStarted()

        assertFalse(controller.onDrag(4f, 4f))
        assertEquals(0, host.unsupportedCount)
        assertEquals(0, host.delayed.size)
    }

    @Test
    fun disabledFlagNeverStartsSession() {
        val host = FakeHost().apply { trackpadCursorEnabled = false }
        val controller = TrackpadCursorController(host)

        controller.onStarted()

        assertFalse(controller.onDrag(4f, 4f))
        assertEquals(0, host.unsupportedCount)
        assertEquals(0, host.delayed.size)
    }

    @Test
    fun startWithoutApi34FallsBackToNativeImmediately() {
        val host = FakeHost()
        val controller = TrackpadCursorController(host)

        controller.onStarted()

        // JVM 单测里 SDK_INT 为 0：requestTextBoundsInfo 不可用，应立刻把拖拽交还原生步进，
        // 且不注册 120ms 的超时回退计时器。
        assertEquals(1, host.unsupportedCount)
        assertEquals(0, host.delayed.size)
        assertFalse(controller.onDrag(4f, 4f))
    }

    @Test
    fun pendingWithoutConnectionDoesNothing() {
        val host = FakeHost()
        val controller = TrackpadCursorController(host)

        controller.onPending()

        assertEquals(0, host.posted.size)
        assertEquals(0, host.delayed.size)
    }

    @Test
    fun stoppedBeforeStartDoesNothing() {
        val host = FakeHost()
        val controller = TrackpadCursorController(host)

        controller.onStopped()
        controller.discard()

        assertEquals(0, host.appliedOffsets.size)
        assertEquals(0, host.removed.size)
        assertFalse(controller.onDrag(4f, 4f))
    }

    @Test
    fun dragWithoutSessionIsNotConsumed() {
        val host = FakeHost()
        val controller = TrackpadCursorController(host)

        assertFalse(controller.onDrag(0f, 0f))
    }
}