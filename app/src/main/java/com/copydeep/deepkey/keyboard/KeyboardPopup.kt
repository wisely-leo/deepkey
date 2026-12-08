package com.copydeep.deepkey.keyboard

import android.graphics.RectF
import android.view.View
import com.copydeep.deepkey.keyboard.tuning.KeyboardTuning
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the iOS key callout and the long-press accent bar in a separate window,
 * because the top-row callout extends above the IME window.
 *
 * Measured reference (iPhone 16 Pro Max, iOS 18.7.8, 440pt portrait / 715pt landscape):
 *  - Callout: bubble width `keyWidth + 26pt`, total `62pt` portrait / `75pt` landscape above key.
 *  - Accent bar: portrait body `56pt` + taper `6pt` (`62pt` above key, pill `42pt` high);
 *    landscape body `52pt` + taper `14pt` (`66pt` above key, pill `34.7pt` high).
 */
class KeyboardPopup(
    host: View,
    tuning: KeyboardTuning = KeyboardTuning.Default,
) {

    companion object {
        const val TAG = "KeyboardPopup"
    }

    private val contentView = PopupContentView(host.context, tuning)
    private val overlay = OverlayPopupWindow(host, contentView, TAG)

    private var windowContentLeft = 0f
    private var windowContentTop = 0f
    private var windowContentRight = 0f
    private var windowContentBottom = 0f

    fun showCallout(
        rect: RectF,
        label: String,
        hostWidth: Int,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
    ) {
        val callout = metrics.appearance.callout
        val accent = metrics.appearance.accentBar
        val bubbleW = callout.bubbleWidthFor(rect.width())
        val aboveKey = callout.aboveKeyPx
        val keyH = rect.height()
        val pad = metrics.appearance.elevation.shadowPaddingPx
        val keyContentLeft = metrics.contentLeftPx +
            metrics.layout.outerMargin * metrics.scaleX
        val keyContentRight = metrics.contentLeftPx + metrics.contentWidthPx -
            metrics.layout.outerMargin * metrics.scaleX
        val allowedLeft = if (callout.constrainToContent) {
            metrics.contentLeftPx
        } else {
            keyContentLeft
        }
        val allowedRight = if (callout.constrainToContent) {
            metrics.contentLeftPx + metrics.contentWidthPx
        } else {
            keyContentRight
        }
        val placement = PopupGeometry.placeCallout(
            keyCenterX = rect.centerX(),
            bubbleWidth = bubbleW,
            allowedLeft = allowedLeft,
            allowedRight = allowedRight,
            flattenEdges = callout.flatEdge,
        )
        val popupLeft = placement.left
        val calloutTop = rect.top - aboveKey

        // Size one transparent, non-touchable overlay window across the whole
        // keyboard popup area so sliding across keys or morphing to accents
        // only repaints inside the same window — never moving or resizing the
        // PopupWindow via updateViewLayout, which causes frame/surface glitches.
        val topOverhang = max(aboveKey, accent.aboveKeyPx)
        val contentLeft = min(0f, popupLeft)
        val contentRight = max(hostWidth.toFloat(), popupLeft + bubbleW)
        val contentTop = min(metrics.keyAreaTopPx - topOverhang, calloutTop)
        val contentBottom = max(metrics.keyAreaTopPx + metrics.keyAreaHeightPx, rect.bottom)
        val frame = OverlayPopupWindow.computeFrame(
            contentLeft = contentLeft,
            contentTop = contentTop,
            contentWidth = contentRight - contentLeft,
            contentHeight = contentBottom - contentTop,
            paddingPx = pad,
        )
        val reuseWindow = overlay.canReuse(frame)
        windowContentLeft = contentLeft
        windowContentTop = contentTop
        windowContentRight = contentRight
        windowContentBottom = contentBottom

        contentView.configureCallout(
            width = bubbleW,
            aboveKey = aboveKey,
            keyHeight = keyH,
            keyLeft = rect.left - popupLeft,
            keyRight = rect.right - popupLeft,
            label = label,
            theme = theme,
            metrics = metrics,
            frame = frame,
            shapeOffsetX = popupLeft - contentLeft,
            shapeOffsetY = calloutTop - contentTop,
            flatLeft = placement.flatLeft,
            flatRight = placement.flatRight,
            keepCanvas = reuseWindow,
        )
        if (!reuseWindow) {
            overlay.show(frame)
        }
    }

    fun showAccents(
        keyRect: RectF,
        hostWidth: Int,
        accents: List<String>,
        selected: Int,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
        showWidthBadge: Boolean = false,
    ) {
        val geometry = PopupGeometry.computeAccentGeometry(keyRect, hostWidth, accents.size, selected, metrics)
        val pad = metrics.appearance.elevation.shadowPaddingPx
        val contentLeft = geometry.barLeft
        val contentTop = keyRect.top - geometry.bodyHeight - geometry.taperHeight
        windowContentLeft = contentLeft
        windowContentTop = contentTop
        windowContentRight = contentLeft + geometry.barWidth
        windowContentBottom = contentTop + geometry.totalHeight
        val frame = OverlayPopupWindow.computeFrame(
            contentLeft = contentLeft,
            contentTop = contentTop,
            contentWidth = geometry.barWidth,
            contentHeight = geometry.totalHeight,
            paddingPx = pad,
        )
        contentView.configureAccents(
            geometry = geometry,
            accents = accents,
            selected = selected,
            theme = theme,
            metrics = metrics,
            showWidthBadge = showWidthBadge,
            frame = frame,
        )
        overlay.show(frame)
    }

    /**
     * Switches the pre-sized overlay window directly to the accent panel at its
     * final geometry so the window never moves or resizes.
     */
    fun morphToAccents(
        keyRect: RectF,
        hostWidth: Int,
        accents: List<String>,
        selected: Int,
        theme: KeyboardTheme,
        metrics: KeyboardMetrics,
        showWidthBadge: Boolean = false,
    ) {
        val final = PopupGeometry.computeAccentGeometry(keyRect, hostWidth, accents.size, selected, metrics)
        val accentTop = keyRect.top - final.bodyHeight - final.taperHeight
        val fitsCurrentWindow = overlay.isShowing &&
            final.barLeft >= windowContentLeft &&
            final.barLeft + final.barWidth <= windowContentRight &&
            accentTop >= windowContentTop &&
            keyRect.bottom <= windowContentBottom
        if (!fitsCurrentWindow) {
            showAccents(
                keyRect,
                hostWidth,
                accents,
                selected,
                theme,
                metrics,
                showWidthBadge,
            )
            return
        }
        // Pure repaint inside the already-sized overlay window; never moves or resizes.
        contentView.configureAccents(
            geometry = final,
            accents = accents,
            selected = selected,
            theme = theme,
            metrics = metrics,
            showWidthBadge = showWidthBadge,
            shapeOffsetX = final.barLeft - windowContentLeft,
            shapeOffsetY = accentTop - windowContentTop,
            keepCanvas = true,
        )
    }

    fun updateAccentSelection(selected: Int) {
        contentView.updateSelection(selected)
    }

    fun dismiss() {
        overlay.dismiss()
    }
}
