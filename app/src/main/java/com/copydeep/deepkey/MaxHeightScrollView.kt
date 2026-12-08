package com.copydeep.deepkey

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.AttributeSet
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ScrollView
import kotlin.math.min

/**
 * A [ScrollView] that shrink-wraps small content while capping height to a safe
 * fraction of the viewport so modal card headers and footers stay visible.
 */
class MaxHeightScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : ScrollView(context, attrs, defStyleAttr) {

    var maxHeightFraction: Float = DEFAULT_PORTRAIT_FRACTION

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val windowHeight = currentWindowHeightPx()
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val effectiveFraction = if (isLandscape && maxHeightFraction == DEFAULT_PORTRAIT_FRACTION) {
            DEFAULT_LANDSCAPE_FRACTION
        } else {
            maxHeightFraction
        }
        val capPx = (windowHeight * effectiveFraction).toInt().coerceAtLeast(1)
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val size = MeasureSpec.getSize(heightMeasureSpec)
        val boundedSpec = when (mode) {
            MeasureSpec.UNSPECIFIED -> MeasureSpec.makeMeasureSpec(capPx, MeasureSpec.AT_MOST)
            MeasureSpec.AT_MOST, MeasureSpec.EXACTLY -> MeasureSpec.makeMeasureSpec(min(size, capPx), mode)
            else -> heightMeasureSpec
        }
        super.onMeasure(widthMeasureSpec, boundedSpec)
    }

    private fun currentWindowHeightPx(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = context.getSystemService(WindowManager::class.java)
            val metrics = runCatching { wm?.currentWindowMetrics }.getOrNull()
            if (metrics != null) {
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                val usable = metrics.bounds.height() - insets.top - insets.bottom
                if (usable > 0) return usable
            }
        }
        return resources.displayMetrics.heightPixels
    }

    private companion object {
        const val DEFAULT_PORTRAIT_FRACTION = 0.62f
        const val DEFAULT_LANDSCAPE_FRACTION = 0.46f
    }
}
