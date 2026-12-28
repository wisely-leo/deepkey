package com.copydeep.deepkey.keyboard.clipboard

import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.view.View
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme

/**
 * Narrow surface contract exposed by `KeyboardView` to top-header overlays
 * ([ImeContainerLayout] and [CapsuleInsetsCoordinator]).
 */
interface CapsuleHostSurface {
    val surfaceView: View
    val currentMetrics: KeyboardMetrics
    val currentTheme: KeyboardTheme
    val isFullPageActive: Boolean
    fun dismissToast()
}

/**
 * Narrow UI target driving [ClipboardCapsuleView] and [ImeContainerLayout] so
 * [CapsuleInsetsCoordinator] can be unit-tested cleanly on the JVM.
 */
interface CapsuleDisplayTarget {
    val headerHeightPx: Int
    fun requestRelayoutIfIdle()
    fun show(text: String, metrics: KeyboardMetrics, theme: KeyboardTheme, animate: Boolean)
    fun hide(animate: Boolean)
    fun updateLayout(metrics: KeyboardMetrics, theme: KeyboardTheme, headerHeightPx: Int)
}

/**
 * Owns clipboard-capsule visibility arbitration, toast-vs-capsule mutual
 * exclusion, layout synchronization, and IME touchable-region / content-top
 * insets computation, completely decoupled from `:engine` and `EditorInfo`.
 */
class CapsuleInsetsCoordinator(
    private val isDestroyed: () -> Boolean,
    private val isKeyboardShown: () -> Boolean,
    private val isCapsuleSettingEnabled: () -> Boolean,
    private val isEditorCapsuleAllowed: () -> Boolean,
    private val pendingCapsuleText: () -> String?,
    private val consumePendingCapsule: () -> Unit,
) {
    private var imeContainer: ImeContainerLayout? = null
    private var capsuleView: ClipboardCapsuleView? = null
    private var displayTarget: CapsuleDisplayTarget? = null
    /** Last capsule-hosting state handed to [onSettingChanged]. */
    private var capsuleHosted = true
    private val insetsLocation = IntArray(2)
    private val capsuleRect = Rect()

    fun attachViews(container: ImeContainerLayout, capsule: ClipboardCapsuleView) {
        imeContainer = container
        capsuleView = capsule
        displayTarget = object : CapsuleDisplayTarget {
            override val headerHeightPx: Int get() = container.resolvedHeaderHeightPx

            override fun requestRelayoutIfIdle() {
                if (!container.isInLayout) {
                    container.requestLayout()
                }
            }

            override fun show(text: String, metrics: KeyboardMetrics, theme: KeyboardTheme, animate: Boolean) {
                capsule.show(text, metrics, theme, animate)
            }

            override fun hide(animate: Boolean) {
                capsule.hide(animate)
            }

            override fun updateLayout(metrics: KeyboardMetrics, theme: KeyboardTheme, headerHeightPx: Int) {
                capsule.updateLayout(metrics, theme, headerHeightPx)
            }
        }
    }

    /** Test seam for attaching a pure-JVM fake display target without Android Views. */
    fun attachDisplayTarget(target: CapsuleDisplayTarget?) {
        imeContainer = null
        capsuleView = null
        displayTarget = target
    }

    fun requestRelayoutIfIdle() {
        displayTarget?.requestRelayoutIfIdle()
    }

    fun isCapsuleAllowedForEditor(): Boolean =
        isCapsuleAllowed(
            settingEnabled = isCapsuleSettingEnabled(),
            editorAllowsCapsule = isEditorCapsuleAllowed(),
        )

    fun onNewClip(text: String, surface: CapsuleHostSurface?) {
        val target = displayTarget ?: return
        if (surface == null || isDestroyed() || !isKeyboardShown() ||
            !isCapsuleAllowedForEditor() || surface.isFullPageActive
        ) {
            return
        }
        surface.dismissToast()
        target.show(text, surface.currentMetrics, surface.currentTheme, animate = true)
    }

    fun syncVisibility(surface: CapsuleHostSurface?, animate: Boolean) {
        val target = displayTarget ?: return
        if (surface == null) return
        val pending = if (isKeyboardShown() && isCapsuleAllowedForEditor() && !surface.isFullPageActive) {
            pendingCapsuleText()
        } else {
            null
        }
        if (pending != null) {
            surface.dismissToast()
            target.show(pending, surface.currentMetrics, surface.currentTheme, animate = animate)
        } else {
            target.hide(animate = false)
        }
    }

    fun onBeforeShowToast(isFullPageActive: Boolean) {
        if (!isFullPageActive) {
            consumePendingCapsule()
        }
        hide()
    }

    fun onSettingChanged(enabled: Boolean) {
        if (!enabled) hide()
        if (capsuleHosted != enabled) {
            // The header band appears/disappears with the capsule presentation,
            // so the container has to re-measure and the IME window resizes.
            capsuleHosted = enabled
            displayTarget?.requestRelayoutIfIdle()
        }
    }

    fun hide() {
        displayTarget?.hide(animate = false)
    }

    fun updateLayout(surface: CapsuleHostSurface) {
        val target = displayTarget ?: return
        target.updateLayout(
            metrics = surface.currentMetrics,
            theme = surface.currentTheme,
            headerHeightPx = target.headerHeightPx,
        )
    }

    fun computeInsets(outInsets: InputMethodService.Insets, surface: CapsuleHostSurface?) {
        val view = surface?.surfaceView ?: return
        if (imeContainer == null) return
        if (!view.isShown || view.width <= 0 || view.height <= 0) return

        view.getLocationInWindow(insetsLocation)
        val kbLeft = insetsLocation[0]
        val kbTop = insetsLocation[1]
        val kbRight = kbLeft + view.width
        val kbBottom = kbTop + view.height

        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(kbLeft, kbTop, kbRight, kbBottom)

        var capTop: Int? = null
        var liftedBandTop = 0
        val capsule = capsuleView
        if (capsule != null && capsule.pillBoundsInView(capsuleRect)) {
            capsule.getLocationInWindow(insetsLocation)
            val capLeft = insetsLocation[0]
            val top = insetsLocation[1]
            capsuleRect.offset(capLeft, top)
            outInsets.touchableRegion.union(capsuleRect)
            capTop = top
            liftedBandTop = capsule.liftedBandTopInView()
        }
        val effectiveTop = computeEffectiveTop(kbTop, capTop, liftedBandTop)
        outInsets.contentTopInsets = effectiveTop
        outInsets.visibleTopInsets = effectiveTop
    }

    companion object {
        fun isCapsuleAllowed(settingEnabled: Boolean, editorAllowsCapsule: Boolean): Boolean =
            settingEnabled && editorAllowsCapsule

        fun computeEffectiveTop(
            keyboardTop: Int,
            capsuleViewTop: Int?,
            liftedBandTopInView: Int,
        ): Int = if (capsuleViewTop != null) {
            (capsuleViewTop + liftedBandTopInView).coerceAtMost(keyboardTop)
        } else {
            keyboardTop
        }
    }
}
