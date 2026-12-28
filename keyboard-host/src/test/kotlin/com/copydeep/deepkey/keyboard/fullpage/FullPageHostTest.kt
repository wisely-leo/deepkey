package com.copydeep.deepkey.keyboard.fullpage

import android.graphics.Canvas
import android.view.MotionEvent
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FullPageHostTest {

    private class RecordingFullPage(override val id: FullPageId) : KeyboardFullPage {
        val events = mutableListOf<String>()

        override fun ensureLayout(metrics: KeyboardMetrics) { events += "ensure" }
        override fun onMetricsChanged(metrics: KeyboardMetrics) { events += "metrics" }
        override fun clearLayout() { events += "clear" }
        override fun onEnter(metrics: KeyboardMetrics) { events += "enter" }
        override fun onExit(detaching: Boolean) { events += "exit:$detaching" }
        override fun cancelTouch(notifyDeleteEnded: Boolean) { events += "cancel:$notifyDeleteEnded" }
        override fun draw(canvas: Canvas, metrics: KeyboardMetrics, theme: KeyboardTheme, languageTag: String) {
            events += "draw:$languageTag"
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            events += "touch"
            return true
        }
    }

    private val metrics = KeyboardMetrics.compute(
        KeyboardEnvironment.synthetic(windowWidthPx = 1272, density = 3.5f),
    )

    @Test
    fun openSwitchAndCloseManageActivePageLifecycleCleanly() {
        val emoji = RecordingFullPage(FullPageId.EMOJI)
        val clipboard = RecordingFullPage(FullPageId.CLIPBOARD)
        val host = FullPageHost(listOf(emoji, clipboard))

        assertFalse(host.isActive)
        assertNull(host.activePageId)

        assertTrue(host.open(FullPageId.EMOJI, metrics))
        assertTrue(host.isActive(FullPageId.EMOJI))
        assertFalse(host.open(FullPageId.EMOJI, metrics))
        assertEquals(listOf("enter"), emoji.events)

        // Metrics update refreshes active page and clears inactive page layout.
        host.onMetricsChanged(metrics)
        assertEquals(listOf("enter", "metrics"), emoji.events)
        assertEquals(listOf("clear"), clipboard.events)

        // Switching directly to another full page exits the previous one cleanly.
        assertTrue(host.open(FullPageId.CLIPBOARD, metrics))
        assertEquals(listOf("enter", "metrics", "exit:false"), emoji.events)
        assertEquals(listOf("clear", "enter"), clipboard.events)
        assertTrue(host.isActive(FullPageId.CLIPBOARD))

        // Closing mismatched page id is a no-op.
        assertNull(host.close(FullPageId.EMOJI))
        assertTrue(host.isActive(FullPageId.CLIPBOARD))

        assertEquals(FullPageId.CLIPBOARD, host.close(FullPageId.CLIPBOARD))
        assertFalse(host.isActive)
        assertEquals(listOf("clear", "enter", "exit:false"), clipboard.events)
    }

    @Test
    fun cancelAllTouchesPropagatesDetachingFlagToEveryRegisteredPage() {
        val emoji = RecordingFullPage(FullPageId.EMOJI)
        val clipboard = RecordingFullPage(FullPageId.CLIPBOARD)
        val host = FullPageHost(listOf(emoji, clipboard))

        host.cancelAllTouches(detaching = false)
        host.cancelAllTouches(detaching = true)

        assertEquals(listOf("cancel:true", "cancel:false"), emoji.events)
        assertEquals(listOf("cancel:true", "cancel:false"), clipboard.events)
    }

    @Test
    fun onDetachedExitsBothActiveAndInactivePagesWithDetachingTrue() {
        val emoji = RecordingFullPage(FullPageId.EMOJI)
        val clipboard = RecordingFullPage(FullPageId.CLIPBOARD)
        val host = FullPageHost(listOf(emoji, clipboard))

        assertTrue(host.open(FullPageId.EMOJI, metrics))
        host.onDetached()

        assertFalse(host.isActive)
        assertNull(host.activePageId)
        assertEquals(listOf("enter", "exit:true"), emoji.events)
        assertEquals(listOf("exit:true"), clipboard.events)
    }
}
