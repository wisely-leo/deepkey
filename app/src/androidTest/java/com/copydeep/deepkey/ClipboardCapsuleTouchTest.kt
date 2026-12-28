package com.copydeep.deepkey

import android.content.Context
import android.graphics.Insets
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.keyboard.KeyboardView
import com.copydeep.deepkey.keyboard.clipboard.ClipboardCapsuleView
import com.copydeep.deepkey.keyboard.clipboard.ImeContainerLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies [ImeContainerLayout] clipping/header geometry and
 * [ClipboardCapsuleView] touch routing (paste body, close button, slide-off
 * cancel, and outside-pill passthrough) on a real Android device.
 */
@RunWith(AndroidJUnit4::class)
class ClipboardCapsuleTouchTest {

    private lateinit var context: Context
    private lateinit var keyboardView: KeyboardView
    private lateinit var capsuleView: ClipboardCapsuleView
    private lateinit var container: ImeContainerLayout
    private var width = 0

    private val pasted = mutableListOf<String>()
    private var dismissed = 0

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        width = context.resources.displayMetrics.widthPixels
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            keyboardView = createTestKeyboardView(context)
            capsuleView = ClipboardCapsuleView(context).apply {
                onPaste = { pasted += it }
                onDismiss = { dismissed++ }
            }
            container = ImeContainerLayout(context, keyboardView, capsuleView)
            layoutContainer()
        }
    }

    @Test
    fun containerClipsChildrenAndReservesHeaderAboveKeyboard() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertTrue("ImeContainerLayout must clip children so KeyboardView.drawColor never bleeds into header", container.clipChildren)
            assertTrue("Header height should be positive", container.headerHeightPx > 0)
            assertEquals(container.headerHeightPx, keyboardView.top)
            assertEquals(container.headerHeightPx + keyboardView.height, container.height)

            val bounds = Rect()
            assertFalse("Hidden capsule must not expose touchable bounds", capsuleView.pillBoundsInView(bounds))
            assertFalse("Hidden capsule must pass touches through", sendTap(capsuleView, width / 2f, container.headerHeightPx / 2f))
        }
    }

    @Test
    fun pasteBodyCommitsRawTextAndOutsidePassesThrough() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            capsuleView.show("  123456\nline2  ", keyboardView.metrics, keyboardView.theme, animate = false)
            val bounds = Rect()
            assertTrue(capsuleView.pillBoundsInView(bounds))
            assertTrue("Lifted band top should sit at or above pill top", capsuleView.liftedBandTopInView() in 0..bounds.top)

            // Outside the pill (far left of the header) must pass through.
            assertFalse(sendTap(capsuleView, 4f, bounds.exactCenterY()))
            assertTrue(pasted.isEmpty())
            assertEquals(0, dismissed)

            // Tapping left side of the pill commits the raw (unformatted) text.
            val pasteX = bounds.left + bounds.width() * 0.35f
            assertTrue(sendTap(capsuleView, pasteX, bounds.exactCenterY()))
            assertEquals(listOf("  123456\nline2  "), pasted)
            assertEquals(0, dismissed)
        }
    }

    @Test
    fun closeButtonDismissesWithoutPastingAndSlideOffCancels() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            capsuleView.show("987654", keyboardView.metrics, keyboardView.theme, animate = false)
            val bounds = Rect()
            assertTrue(capsuleView.pillBoundsInView(bounds))

            // Press close zone then slide out before releasing -> cancels cleanly.
            val closeX = bounds.right - 12f
            val cy = bounds.exactCenterY()
            val t0 = SystemClock.uptimeMillis()
            assertTrue(dispatch(capsuleView, t0, t0, MotionEvent.ACTION_DOWN, closeX, cy))
            assertTrue(dispatch(capsuleView, t0, t0 + 20, MotionEvent.ACTION_MOVE, bounds.left - 30f, cy))
            assertTrue(dispatch(capsuleView, t0, t0 + 40, MotionEvent.ACTION_UP, bounds.left - 30f, cy))
            assertEquals(0, dismissed)
            assertTrue(pasted.isEmpty())

            // Clean tap on close zone dismisses without pasting.
            assertTrue(sendTap(capsuleView, closeX, cy))
            assertEquals(1, dismissed)
            assertTrue(pasted.isEmpty())

            // Hiding immediately drops touchable bounds.
            capsuleView.hide(animate = false)
            assertFalse(capsuleView.pillBoundsInView(bounds))
        }
    }

    @Test
    fun idempotentShowAndUltraNarrowWidthStayClamped() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            var boundsChangedCount = 0
            capsuleView.onTouchableBoundsChanged = { boundsChangedCount++ }

            capsuleView.show("OTP-9911", keyboardView.metrics, keyboardView.theme, animate = false)
            assertEquals(1, boundsChangedCount)

            // Re-showing identical state is a no-op and must not churn layout/insets.
            capsuleView.show("OTP-9911", keyboardView.metrics, keyboardView.theme, animate = false)
            assertEquals(1, boundsChangedCount)

            // Ultra-narrow host width must clamp pill strictly within [0, hostWidth].
            val narrowWidth = 180
            val wSpec = View.MeasureSpec.makeMeasureSpec(narrowWidth, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            container.measure(wSpec, hSpec)
            container.layout(0, 0, container.measuredWidth, container.measuredHeight)

            val bounds = Rect()
            assertTrue(capsuleView.pillBoundsInView(bounds))
            assertTrue("Narrow pill left must stay >= 0 (was ${bounds.left})", bounds.left >= 0)
            assertTrue(
                "Narrow pill right must stay <= $narrowWidth (was ${bounds.right})",
                bounds.right <= narrowWidth,
            )
        }
    }

    @Test
    fun bottomSystemBarWindowInsetsRefreshMetricsAndNotifyOverlays() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            var metricsUpdatedCount = 0
            keyboardView.onMetricsUpdated = { metricsUpdatedCount++ }

            val baseHeight = keyboardView.metrics.totalHeightPx
            val baseBottom = keyboardView.metrics.bottomAreaHeightPx
            val isButtonNav = keyboardView.metrics.environment.isButtonNavigation
            val isLandscape = keyboardView.metrics.isLandscape

            // Choose screen-size-independent insets so this test passes across
            // 720p, 1080p, 1272p, 1440p, and both portrait/landscape screens:
            // smallNavInset < absorbedInset < baseBottom < tallerInset.
            val smallNavInset = maxOf(1, (baseBottom * 0.25f).toInt())
            val absorbedInset = maxOf(smallNavInset + 1, (baseBottom * 0.60f).toInt())
            val tallerInset = baseBottom.toInt() + 48

            // Deliver combined navigationBars and captionBar insets; API 30+
            // deduplicates both sources via component-wise max (= absorbedInset).
            val firstInsets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, smallNavInset))
                .setInsets(WindowInsets.Type.captionBar(), Insets.of(0, 0, 0, absorbedInset))
                .build()
            keyboardView.dispatchApplyWindowInsets(firstInsets)
            layoutContainer()

            assertEquals(absorbedInset, keyboardView.metrics.environment.navigationBarBottomInsetPx)
            assertEquals(1, metricsUpdatedCount)
            if (isButtonNav) {
                assertEquals(absorbedInset, keyboardView.metrics.bottomExtensionPx)
                if (!isLandscape) {
                    assertEquals(baseHeight + absorbedInset, keyboardView.metrics.totalHeightPx)
                }
            } else {
                assertEquals(0, keyboardView.metrics.bottomExtensionPx)
                assertEquals(baseHeight, keyboardView.metrics.totalHeightPx)
            }

            // Re-dispatching the exact same inset is a no-op (no layout churn).
            keyboardView.dispatchApplyWindowInsets(firstInsets)
            assertEquals(1, metricsUpdatedCount)

            // Updating to a larger inset refreshes metrics and notifies overlays immediately.
            val tallerInsets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, tallerInset))
                .build()
            keyboardView.dispatchApplyWindowInsets(tallerInsets)
            assertEquals(tallerInset, keyboardView.metrics.environment.navigationBarBottomInsetPx)
            assertEquals(2, metricsUpdatedCount)
            layoutContainer()
            if (isButtonNav) {
                assertEquals(tallerInset, keyboardView.metrics.bottomExtensionPx)
                if (!isLandscape) {
                    assertEquals(baseHeight + tallerInset, keyboardView.metrics.totalHeightPx)
                }
            } else {
                assertEquals(0, keyboardView.metrics.bottomExtensionPx)
                assertEquals(tallerInset.toFloat(), keyboardView.metrics.bottomAreaHeightPx, 0.5f)
                if (!isLandscape) {
                    assertTrue(keyboardView.metrics.totalHeightPx > baseHeight)
                }
            }
        }
    }

    private fun layoutContainer() {
        val wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        container.measure(wSpec, hSpec)
        container.layout(0, 0, container.measuredWidth, container.measuredHeight)
    }

    private fun sendTap(target: View, x: Float, y: Float): Boolean {
        val down = SystemClock.uptimeMillis()
        val consumedDown = dispatch(target, down, down, MotionEvent.ACTION_DOWN, x, y)
        if (!consumedDown) return false
        dispatch(target, down, down + 30, MotionEvent.ACTION_UP, x, y)
        return true
    }

    private fun dispatch(target: View, downTime: Long, eventTime: Long, action: Int, x: Float, y: Float): Boolean {
        val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        return try {
            target.dispatchTouchEvent(ev)
        } finally {
            ev.recycle()
        }
    }
}
