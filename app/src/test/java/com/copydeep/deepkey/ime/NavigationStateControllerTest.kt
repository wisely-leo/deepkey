package com.copydeep.deepkey.ime

import com.copydeep.deepkey.keyboard.KeyboardUiState
import com.copydeep.deepkey.keyboard.Plane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationStateControllerTest {

    @Test
    fun restoresTheSnapshotForEveryStartDuringTheRotation() {
        val host = FakeHost()
        val controller = NavigationStateController(host, SETTLE_MS)
        val state = KeyboardUiState(Plane.NUMBERS)
        host.fieldKey = field(1)
        host.state = state

        controller.onConfigurationChanged()

        // A rotation ends with more than one startInputView on some devices.
        assertEquals(state, controller.restore(field(1)))
        assertEquals(state, host.restored)
        host.restored = null
        assertEquals(state, controller.restore(field(1)))
        assertEquals(state, host.restored)

        // Once the settle window expires the snapshot is gone.
        host.runDelayed()
        host.restored = null
        assertNull(controller.restore(field(1)))
        assertNull(host.restored)
    }

    @Test
    fun differentFieldDiscardsTheSnapshot() {
        val host = FakeHost()
        val controller = NavigationStateController(host, SETTLE_MS)
        host.fieldKey = field(1)
        host.state = KeyboardUiState(Plane.SYMBOLS)

        controller.onConfigurationChanged()

        assertNull(controller.restore(field(2)))
        assertNull(host.restored)
    }

    @Test
    fun settleExpiryDiscardsTheSnapshot() {
        val host = FakeHost()
        val controller = NavigationStateController(host, SETTLE_MS)
        host.fieldKey = field(1)
        host.state = KeyboardUiState(Plane.NUMBERS)

        controller.onConfigurationChanged()
        host.runDelayed()

        assertNull(controller.restore(field(1)))
        assertNull(host.restored)
    }

    @Test
    fun finishingTheInputViewDoesNotDropAnInProgressRotation() {
        val host = FakeHost()
        val controller = NavigationStateController(host, SETTLE_MS)
        val state = KeyboardUiState(Plane.NUMBERS)
        host.fieldKey = field(1)
        host.state = state

        controller.onConfigurationChanged()
        controller.onFinishInputView()

        assertEquals(state, controller.restore(field(1)))
        assertEquals(state, host.restored)
    }

    private fun field(id: Int) = EditorFieldKey("pkg", 1, id, null)

    private class FakeHost : NavigationStateController.Host {
        var fieldKey: EditorFieldKey? = null
        var state: KeyboardUiState? = null
        var restored: KeyboardUiState? = null
        private val tasks = LinkedHashMap<Runnable, Long>()

        override fun currentFieldKey(): EditorFieldKey? = fieldKey

        override fun snapshotUiState(): KeyboardUiState? = state

        override fun restoreUiState(state: KeyboardUiState) {
            restored = state
        }

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            tasks[runnable] = delayMs
        }

        override fun removeCallbacks(runnable: Runnable) {
            tasks.remove(runnable)
        }

        fun runDelayed() {
            val pending = tasks.keys.toList()
            tasks.clear()
            pending.forEach { it.run() }
        }
    }

    private companion object {
        const val SETTLE_MS = 1000L
    }
}
