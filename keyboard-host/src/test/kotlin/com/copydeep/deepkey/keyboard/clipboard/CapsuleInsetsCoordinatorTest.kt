package com.copydeep.deepkey.keyboard.clipboard

import android.view.View
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleInsetsCoordinatorTest {

    private class FakeSurface(
        override val currentMetrics: KeyboardMetrics = KeyboardMetrics.compute(
            KeyboardEnvironment.synthetic(windowWidthPx = 1272, density = 3.5f),
        ),
        override val currentTheme: KeyboardTheme = KeyboardTheme.Light,
        override var isFullPageActive: Boolean = false,
    ) : CapsuleHostSurface {
        var toastDismissCount = 0
        override val surfaceView: View
            get() = error("View not accessed in pure JVM arbitration tests")

        override fun dismissToast() {
            toastDismissCount++
        }
    }

    private class FakeCapsuleTarget(
        override var headerHeightPx: Int = 120,
    ) : CapsuleDisplayTarget {
        val shownTexts = mutableListOf<Pair<String, Boolean>>()
        var hideCount = 0
        var relayoutRequests = 0
        var lastLayoutHeaderPx = -1

        override fun requestRelayoutIfIdle() {
            relayoutRequests++
        }

        override fun show(text: String, metrics: KeyboardMetrics, theme: KeyboardTheme, animate: Boolean) {
            shownTexts += text to animate
        }

        override fun hide(animate: Boolean) {
            hideCount++
        }

        override fun updateLayout(metrics: KeyboardMetrics, theme: KeyboardTheme, headerHeightPx: Int) {
            lastLayoutHeaderPx = headerHeightPx
        }
    }

    @Test
    fun isCapsuleAllowedRequiresBothSettingAndEditorPolicy() {
        assertFalse(CapsuleInsetsCoordinator.isCapsuleAllowed(settingEnabled = false, editorAllowsCapsule = true))
        assertFalse(CapsuleInsetsCoordinator.isCapsuleAllowed(settingEnabled = true, editorAllowsCapsule = false))
        assertFalse(CapsuleInsetsCoordinator.isCapsuleAllowed(settingEnabled = false, editorAllowsCapsule = false))
        assertTrue(CapsuleInsetsCoordinator.isCapsuleAllowed(settingEnabled = true, editorAllowsCapsule = true))
    }

    @Test
    fun computeEffectiveTopLiftsOnlyWhenCapsuleBandRisesAboveKeyboard() {
        assertEquals(
            1200,
            CapsuleInsetsCoordinator.computeEffectiveTop(keyboardTop = 1200, capsuleViewTop = null, liftedBandTopInView = 40),
        )
        assertEquals(
            1080,
            CapsuleInsetsCoordinator.computeEffectiveTop(keyboardTop = 1200, capsuleViewTop = 1040, liftedBandTopInView = 40),
        )
        assertEquals(
            1200,
            CapsuleInsetsCoordinator.computeEffectiveTop(keyboardTop = 1200, capsuleViewTop = 1190, liftedBandTopInView = 40),
        )
    }

    @Test
    fun onNewClipRespectsVisibilityEditorFullPageAndDismissesToast() {
        var destroyed = false
        var shown = true
        var settingEnabled = true
        var editorAllowed = true
        var pending: String? = "123456"
        var consumedCount = 0

        val coordinator = CapsuleInsetsCoordinator(
            isDestroyed = { destroyed },
            isKeyboardShown = { shown },
            isCapsuleSettingEnabled = { settingEnabled },
            isEditorCapsuleAllowed = { editorAllowed },
            pendingCapsuleText = { pending },
            consumePendingCapsule = {
                consumedCount++
                pending = null
            },
        )
        val target = FakeCapsuleTarget()
        val surface = FakeSurface()
        coordinator.attachDisplayTarget(target)

        // Suppressed in password/disallowed editor.
        editorAllowed = false
        coordinator.onNewClip("secret", surface)
        assertTrue(target.shownTexts.isEmpty())
        assertEquals(0, surface.toastDismissCount)

        // Suppressed while a full page is active.
        editorAllowed = true
        surface.isFullPageActive = true
        coordinator.onNewClip("clip", surface)
        assertTrue(target.shownTexts.isEmpty())

        // Suppressed when hidden or destroyed.
        surface.isFullPageActive = false
        shown = false
        coordinator.onNewClip("clip", surface)
        assertTrue(target.shownTexts.isEmpty())

        shown = true
        destroyed = true
        coordinator.onNewClip("clip", surface)
        assertTrue(target.shownTexts.isEmpty())

        // Normal eligible state dismisses active toast and shows animated capsule.
        destroyed = false
        coordinator.onNewClip("OTP-42", surface)
        assertEquals(1, surface.toastDismissCount)
        assertEquals(listOf("OTP-42" to true), target.shownTexts)

        // Toast shown on main keyboard consumes pending capsule and hides pill;
        // toast shown on full page hides pill without consuming pending capsule.
        coordinator.onBeforeShowToast(isFullPageActive = true)
        assertEquals(0, consumedCount)
        assertEquals(1, target.hideCount)

        coordinator.onBeforeShowToast(isFullPageActive = false)
        assertEquals(1, consumedCount)
        assertEquals(2, target.hideCount)
    }

    @Test
    fun syncVisibilityAndSettingChangesToggleDisplayTargetCleanly() {
        var settingEnabled = true
        var pending: String? = "hello"
        val coordinator = CapsuleInsetsCoordinator(
            isDestroyed = { false },
            isKeyboardShown = { true },
            isCapsuleSettingEnabled = { settingEnabled },
            isEditorCapsuleAllowed = { true },
            pendingCapsuleText = { pending },
            consumePendingCapsule = { pending = null },
        )
        val target = FakeCapsuleTarget(headerHeightPx = 148)
        val surface = FakeSurface()
        coordinator.attachDisplayTarget(target)

        coordinator.syncVisibility(surface, animate = false)
        assertEquals(1, surface.toastDismissCount)
        assertEquals(listOf("hello" to false), target.shownTexts)

        coordinator.updateLayout(surface)
        assertEquals(148, target.lastLayoutHeaderPx)

        settingEnabled = false
        coordinator.onSettingChanged(enabled = false)
        assertEquals(1, target.hideCount)
        // Collapsing the capsule header band asks the container for a new layout.
        assertEquals(1, target.relayoutRequests)

        coordinator.syncVisibility(surface, animate = true)
        assertEquals(2, target.hideCount)
        assertEquals(1, target.shownTexts.size)
    }
}
