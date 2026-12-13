package com.copydeep.deepkey

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Minimal iOS-style switch (51x31dp pill track with a white knob) used by the
 * appearance screen, where the platform `Switch` would clash with the rest of
 * the hand-drawn iOS controls.
 */
class IosSwitchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val trackRect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val knobShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14000000 }

    private val trackWidthPx = TRACK_WIDTH_DP * density
    private val trackHeightPx = TRACK_HEIGHT_DP * density
    private val knobInsetPx = KNOB_INSET_DP * density

    private val onColor = ContextCompat.getColor(context, R.color.ios_switch_on)
    private val offColor = ContextCompat.getColor(context, R.color.ios_switch_off)

    private var progress = 0f
    private var animator: ValueAnimator? = null

    /** Checked state; setting it animates and notifies [onCheckedChangeListener]. */
    var isChecked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            animateTo(if (value) 1f else 0f)
            onCheckedChangeListener?.invoke(value)
        }

    var onCheckedChangeListener: ((Boolean) -> Unit)? = null

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { toggle() }
    }

    fun toggle() {
        isChecked = !isChecked
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(trackWidthPx.roundToInt(), widthMeasureSpec),
            resolveSize(trackHeightPx.roundToInt(), heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val widthPx = width.toFloat()
        val heightPx = height.toFloat()
        trackRect.set(0f, 0f, widthPx, heightPx)
        trackPaint.color = blend(offColor, onColor, progress)
        canvas.drawRoundRect(trackRect, heightPx / 2f, heightPx / 2f, trackPaint)

        val radius = (heightPx - knobInsetPx * 2f) / 2f
        val centerY = heightPx / 2f
        val startX = knobInsetPx + radius
        val endX = widthPx - knobInsetPx - radius
        val centerX = startX + (endX - startX) * progress
        canvas.drawCircle(centerX, centerY + 0.5f * density, radius, knobShadowPaint)
        canvas.drawCircle(centerX, centerY, radius, knobPaint)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = isChecked
    }

    private fun animateTo(target: Float) {
        animator?.cancel()
        if (!isLaidOut) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = ANIM_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun blend(from: Int, to: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t).roundToInt(),
            (Color.red(from) + (Color.red(to) - Color.red(from)) * t).roundToInt(),
            (Color.green(from) + (Color.green(to) - Color.green(from)) * t).roundToInt(),
            (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).roundToInt(),
        )
    }

    private companion object {
        const val TRACK_WIDTH_DP = 51f
        const val TRACK_HEIGHT_DP = 31f
        const val KNOB_INSET_DP = 2f
        const val ANIM_DURATION_MS = 160L
    }
}