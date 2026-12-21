package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.spi.GlobalImeEvent
import com.copydeep.deepkey.core.spi.PackInputDriver
import com.copydeep.deepkey.core.spi.PackKeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeEventRouterTest {

    private class FakeDriver : PackInputDriver {
        override val packId: KeyboardPackId = KeyboardPackId.ZH_T9
        override var isComposing: Boolean = false

        val events = mutableListOf<PackKeyEvent>()
        val committedTransient = mutableListOf<Boolean>()
        var auxiliaryConfirmations = 0
        var resets = 0

        override fun onEvent(event: PackKeyEvent): Boolean {
            events += event
            return true
        }

        override fun onCommitTransient(commitTypedLetters: Boolean) {
            committedTransient += commitTypedLetters
            isComposing = false
        }

        override fun onConfirmAuxiliaryTransient(): Boolean {
            auxiliaryConfirmations++
            return true
        }

        override fun onReset() {
            resets++
            isComposing = false
        }
    }

    private class FakeHost(val driver: FakeDriver = FakeDriver()) : ImeEventRouter.Host {
        override var isDestroyed: Boolean = false
        override var isKeyboardShown: Boolean = true

        val log = mutableListOf<String>()

        override fun activeDriver(): PackInputDriver = driver
        override fun switchNextKeyboard() { log += "switchNext" }
        override fun hideCapsule() { log += "hideCapsule" }
        override fun syncCapsuleVisibility(animate: Boolean) { log += "syncCapsule:$animate" }
        override fun showFullPage(pageId: FullPageId) { log += "showPage:${pageId.value}" }
        override fun ensureEmojiDataLoaded() { log += "loadEmoji" }
        override fun syncClipboardEntriesToView() { log += "syncClip" }
        override fun requestHideSelf() { log += "hideSelf" }
        override fun onEmojiSelected(text: String) { log += "emoji:$text" }
        override fun onClipboardEntrySelected(text: String) { log += "clipSelect:$text" }
        override fun onClipboardClear(tab: ClipboardTab) { log += "clipClear:$tab" }
        override fun onClipboardDelete(tab: ClipboardTab, text: String) { log += "clipDel:$tab:$text" }
        override fun onClipboardFavorite(text: String) { log += "clipFav:$text" }
        override fun onClipboardMoveFavorite(text: String, delta: Int) { log += "clipMove:$text:$delta" }
        override fun consumePendingCapsule() { log += "consumeCapsule" }
        override fun commitDirect(text: String) { log += "commit:$text" }
        override fun invalidateKaomojiRequest() { log += "invalidateKaomoji" }
        override fun exitKaomojiTransient() { log += "exitKaomoji" }
        override fun resetLearning() { log += "resetLearning" }
        override fun refreshSuggestions() { log += "refresh" }
        override fun onClearText() { log += "clearText" }
        override fun onUndoDelete() { log += "undoDelete" }
        override fun onTrackpadPending() { log += "trackpadPending" }
        override fun onTrackpadStarted() { log += "trackpadStarted" }
        override fun onTrackpadDrag(x: Float, y: Float) { log += "trackpadDrag:$x:$y" }
        override fun onTrackpadStopped() { log += "trackpadStopped" }
        override fun onClipboardPeekSelected() { log += "clipboardPeekSelected" }
    }

    @Test
    fun packEventsRespectLifecycleGuardsAndInvalidatePendingKaomoji() {
        val host = FakeHost()
        val router = ImeEventRouter(host)

        // When keyboard is hidden or destroyed, late release events are dropped.
        host.isKeyboardShown = false
        assertFalse(router.onPackEvent(PackKeyEvent.DeleteRepeatEnded))
        assertFalse(router.onPackEvent(PackKeyEvent.TrackpadEnded))
        assertTrue(host.driver.events.isEmpty())

        host.isKeyboardShown = true
        host.isDestroyed = true
        assertFalse(router.onPackEvent(PackKeyEvent.DeleteRepeatEnded))
        assertTrue(host.driver.events.isEmpty())

        // Normal active state forwards events and invalidates kaomoji on page/close transitions.
        host.isDestroyed = false
        assertTrue(router.onPackEvent(PackKeyEvent.CharTap("a")))
        assertTrue(router.onPackEvent(PackKeyEvent.PageChanged(KeyPageId.NUMBERS)))
        assertTrue(router.onPackEvent(PackKeyEvent.KaomojiClosed))
        assertTrue(router.onPackEvent(PackKeyEvent.DeleteRepeatEnded))
        assertTrue(router.onPackEvent(PackKeyEvent.TrackpadEnded))

        assertEquals(5, host.driver.events.size)
        assertEquals(listOf("invalidateKaomoji", "invalidateKaomoji"), host.log)
    }

    @Test
    fun globalEventsRouteFullPagesClipboardAndHideCleanly() {
        val host = FakeHost()
        host.driver.isComposing = true
        val router = ImeEventRouter(host)

        router.onGlobalEvent(GlobalImeEvent.OpenFullPage(FullPageId.EMOJI))
        assertEquals(listOf(true), host.driver.committedTransient)
        assertEquals(1, host.driver.auxiliaryConfirmations)
        assertEquals(
            listOf("exitKaomoji", "refresh", "hideCapsule", "showPage:emoji", "loadEmoji"),
            host.log,
        )

        host.log.clear()
        router.onGlobalEvent(GlobalImeEvent.OpenFullPage(FullPageId.CLIPBOARD))
        assertEquals(
            listOf("exitKaomoji", "refresh", "hideCapsule", "syncClip", "showPage:clipboard"),
            host.log,
        )

        host.log.clear()
        router.onGlobalEvent(GlobalImeEvent.CloseFullPage(FullPageId.CLIPBOARD))
        assertEquals(listOf("refresh", "syncCapsule:true"), host.log)

        host.log.clear()
        router.onGlobalEvent(GlobalImeEvent.SwitchNextKeyboard)
        router.onGlobalEvent(GlobalImeEvent.EmojiSelected("😀"))
        router.onGlobalEvent(GlobalImeEvent.ClipboardEntrySelected("hello"))
        router.onGlobalEvent(GlobalImeEvent.ClipboardClear(ClipboardTab.RECENT))
        router.onGlobalEvent(GlobalImeEvent.ClipboardDelete(ClipboardTab.RECENT, "a"))
        router.onGlobalEvent(GlobalImeEvent.ClipboardFavorite("b"))
        router.onGlobalEvent(GlobalImeEvent.ClipboardMoveFavorite("b", -1))
        router.onGlobalEvent(GlobalImeEvent.HideKeyboard)
        assertEquals(
            listOf(
                "switchNext",
                "emoji:😀",
                "clipSelect:hello",
                "clipClear:RECENT",
                "clipDel:RECENT:a",
                "clipFav:b",
                "clipMove:b:-1",
                "exitKaomoji",
                "refresh",
                "hideCapsule",
                "hideSelf",
            ),
            host.log,
        )
    }

    @Test
    fun clipboardCapsulePasteAndDismissRouteThroughHost() {
        val host = FakeHost()
        val router = ImeEventRouter(host)
        router.onClipboardCapsulePaste("pasted")
        assertEquals(
            listOf("consumeCapsule", "hideCapsule", "exitKaomoji", "resetLearning", "commit:pasted", "refresh"),
            host.log,
        )
        host.log.clear()
        router.onClipboardCapsuleDismiss()
        assertEquals(listOf("consumeCapsule", "hideCapsule"), host.log)
    }

    @Test
    fun clipboardPeekSelectionRoutesToHost() {
        val host = FakeHost()
        val router = ImeEventRouter(host)
        router.onGlobalEvent(GlobalImeEvent.ClipboardPeekSelected)
        assertEquals(listOf("clipboardPeekSelected"), host.log)
    }

    @Test
    fun defaultKeyboardPacksCoreRegistryIsMetadataSsot() {
        val registry = DefaultKeyboardPacks.coreRegistry
        assertEquals(
            listOf(KeyboardPackId.EN_QWERTY, KeyboardPackId.ZH_QWERTY, KeyboardPackId.ZH_T9),
            registry.descriptors.map { it.id },
        )
        val en = registry.descriptorOf(KeyboardPackId.EN_QWERTY)!!.capabilities
        val zhQ = registry.descriptorOf(KeyboardPackId.ZH_QWERTY)!!.capabilities
        val zhT9 = registry.descriptorOf(KeyboardPackId.ZH_T9)!!.capabilities
        assertTrue(en.isAsciiSafe && !en.usesComposingEngine && !en.usesT9Grid)
        assertTrue(!zhQ.isAsciiSafe && zhQ.usesComposingEngine && !zhQ.usesT9Grid)
        assertTrue(!zhT9.isAsciiSafe && zhT9.usesComposingEngine && zhT9.usesT9Grid)
    }
}
