package com.copydeep.deepkey.keyboard.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.min

/**
 * Lightweight IME input root that reserves a transparent header band above
 * [keyboardView] for [capsuleView] without shifting the keyboard's internal
 * `y = 0` coordinate system.
 *
 * The band only exists while the floating capsule presentation is in use
 * ([capsuleHosted]); when the quick-paste chip lives in the candidate strip
 * (or the AOSP window blur needs a window that is exactly the keyboard) the
 * band collapses to zero and the container is just the keyboard.
 *
 * Keeps `clipChildren = true` so the keyboard canvas's `drawColor(...)` stays
 * strictly inside [keyboardView]'s bounds and never paints the transparent
 * header band above it.
 */
@SuppressLint("ViewConstructor")
class ImeContainerLayout(
    context: Context,
    private val keyboardSurface: CapsuleHostSurface,
    val capsuleView: ClipboardCapsuleView,
    /** Whether the floating capsule can be shown in the header band right now. */
    private val capsuleHosted: () -> Boolean = { true },
) : ViewGroup(context) {

    val keyboardView: View get() = keyboardSurface.surfaceView

    var headerHeightPx: Int = 0
        private set

    private var hasMeasured: Boolean = false

    internal val resolvedHeaderHeightPx: Int
        get() = if (hasMeasured) headerHeightPx else ClipboardCapsuleView.HEADER_HEIGHT_UNSET

    private var bottomOverlapPx: Int = 0

    init {
        clipChildren = true
        clipToPadding = true
        background = null
        // Keyboard sits at index 0; capsule sits above it so the pill's soft
        // bottom drop shadow is never clipped at the header seam.
        addView(keyboardView)
        addView(capsuleView)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        keyboardView.measure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val kbWidth = keyboardView.measuredWidth
        val kbHeight = keyboardView.measuredHeight
        val metrics = keyboardSurface.currentMetrics
        val desiredHeader = if (capsuleHosted()) capsuleView.desiredHeaderHeightPx(metrics) else 0
        bottomOverlapPx = capsuleView.desiredBottomOverlapPx(metrics)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val heightSpecSize = MeasureSpec.getSize(heightMeasureSpec)
        val resolved = resolveHeight(
            desiredHeaderPx = desiredHeader,
            keyboardHeightPx = kbHeight,
            heightMode = heightMode,
            heightSpecSize = heightSpecSize,
        )
        headerHeightPx = resolved.headerHeightPx
        hasMeasured = true
        val effectiveKbHeight = resolved.keyboardHeightPx
        val resolvedTotal = resolved.totalHeightPx
        if (effectiveKbHeight != kbHeight) {
            keyboardView.measure(
                MeasureSpec.makeMeasureSpec(kbWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(effectiveKbHeight, MeasureSpec.EXACTLY),
            )
        }
        val capsuleHeight = min(resolvedTotal, headerHeightPx + bottomOverlapPx).coerceAtLeast(0)
        capsuleView.measure(
            MeasureSpec.makeMeasureSpec(kbWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(capsuleHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(kbWidth, resolvedTotal)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = (r - l).coerceAtLeast(0)
        val h = (b - t).coerceAtLeast(0)
        val effectiveHeader = headerHeightPx.coerceIn(0, h)
        keyboardView.layout(0, effectiveHeader, w, h)
        val capsuleBottom = min(h, effectiveHeader + bottomOverlapPx).coerceAtLeast(0)
        capsuleView.layout(0, 0, w, capsuleBottom)
        capsuleView.updateLayout(
            metrics = keyboardSurface.currentMetrics,
            theme = keyboardSurface.currentTheme,
            headerHeightPx = effectiveHeader,
        )
    }

    internal data class ResolvedHeight(
        val totalHeightPx: Int,
        val headerHeightPx: Int,
        val keyboardHeightPx: Int,
    )

    companion object {
        /**
         * Allocates height under [heightMode]/[heightSpecSize], shrinking or
         * omitting the optional transparent capsule header band before reducing
         * keyboard height, and guaranteeing non-negative bounds.
         */
        internal fun resolveHeight(
            desiredHeaderPx: Int,
            keyboardHeightPx: Int,
            heightMode: Int,
            heightSpecSize: Int,
        ): ResolvedHeight {
            val safeHeader = desiredHeaderPx.coerceAtLeast(0)
            val safeKb = keyboardHeightPx.coerceAtLeast(0)
            val desiredTotal = safeHeader + safeKb
            val total = when (heightMode) {
                MeasureSpec.EXACTLY -> heightSpecSize
                MeasureSpec.AT_MOST -> min(desiredTotal, heightSpecSize)
                else -> desiredTotal
            }.coerceAtLeast(0)
            val header = (total - safeKb).coerceIn(0, safeHeader)
            val keyboard = (total - header).coerceAtLeast(0)
            return ResolvedHeight(
                totalHeightPx = total,
                headerHeightPx = header,
                keyboardHeightPx = keyboard,
            )
        }
    }
}
