package com.copydeep.deepkey.keyboard.appearance

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Pure-vector iOS 18-style outline icons for the nine emoji picker categories
 * (History + 8 catalog groups). All drawing reuses caller-owned [Path]/[RectF]/
 * [Paint] objects with zero allocations during `onDraw`.
 */
object EmojiCategoryIcons {

    fun draw(
        canvas: Canvas,
        category: EmojiCategory,
        centerX: Float,
        centerY: Float,
        sizePx: Float,
        strokePx: Float,
        color: Int,
        alpha: Int,
        path: Path,
        rect: RectF,
        strokePaint: Paint,
        fillPaint: Paint,
    ) {
        val stroke = max(1f, strokePx)
        strokePaint.color = color
        strokePaint.alpha = alpha
        strokePaint.style = Paint.Style.STROKE
        strokePaint.strokeWidth = stroke

        fillPaint.color = color
        fillPaint.alpha = alpha
        fillPaint.style = Paint.Style.FILL

        when (category) {
            EmojiCategory.HISTORY -> drawClock(canvas, centerX, centerY, sizePx, strokePaint)
            EmojiCategory.SMILEYS_PEOPLE -> drawSmiley(canvas, centerX, centerY, sizePx, stroke, rect, strokePaint, fillPaint)
            EmojiCategory.ANIMALS_NATURE -> drawDog(canvas, centerX, centerY, sizePx, stroke, path, rect, strokePaint, fillPaint)
            EmojiCategory.FOOD_DRINK -> drawApple(canvas, centerX, centerY, sizePx, path, strokePaint)
            EmojiCategory.ACTIVITIES -> drawSoccer(canvas, centerX, centerY, sizePx, path, strokePaint)
            EmojiCategory.TRAVEL_PLACES -> drawCar(canvas, centerX, centerY, sizePx, stroke, path, rect, strokePaint, fillPaint)
            EmojiCategory.OBJECTS -> drawLightbulb(canvas, centerX, centerY, sizePx, path, strokePaint)
            EmojiCategory.SYMBOLS -> drawHeart(canvas, centerX, centerY, sizePx, path, strokePaint)
            EmojiCategory.FLAGS -> drawFlag(canvas, centerX, centerY, sizePx, path, strokePaint)
        }

        strokePaint.alpha = 255
        fillPaint.alpha = 255
    }

    /** Clock with 12 o'clock and 9 o'clock hands. */
    private fun drawClock(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        paint: Paint,
    ) {
        val r = s * 0.44f
        canvas.drawCircle(cx, cy, r, paint)
        canvas.drawLine(cx, cy, cx, cy - r * 0.56f, paint)
        canvas.drawLine(cx, cy, cx - r * 0.46f, cy, paint)
    }

    /** Minimalist outline smiley matching SF Symbol `face.smiling`. */
    private fun drawSmiley(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        stroke: Float,
        rect: RectF,
        strokePaint: Paint,
        fillPaint: Paint,
    ) {
        val r = s * 0.44f
        canvas.drawCircle(cx, cy, r, strokePaint)
        val eyeR = max(1f, stroke * 0.68f)
        val eyeDx = r * 0.34f
        val eyeY = cy - r * 0.14f
        canvas.drawCircle(cx - eyeDx, eyeY, eyeR, fillPaint)
        canvas.drawCircle(cx + eyeDx, eyeY, eyeR, fillPaint)
        rect.set(cx - r * 0.52f, cy - r * 0.42f, cx + r * 0.52f, cy + r * 0.52f)
        canvas.drawArc(rect, 22f, 136f, false, strokePaint)
    }

    /** Floppy-eared dog face matching iOS 18 Animals & Nature icon. */
    private fun drawDog(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        stroke: Float,
        path: Path,
        rect: RectF,
        strokePaint: Paint,
        fillPaint: Paint,
    ) {
        val u = s * 0.48f
        // Rounded head contour (forehead + cheeks + chin).
        rect.set(cx - u * 0.62f, cy - u * 0.66f, cx + u * 0.62f, cy + u * 0.78f)
        canvas.drawRoundRect(rect, u * 0.55f, u * 0.58f, strokePaint)

        // Left floppy ear.
        path.reset()
        path.moveTo(cx - u * 0.56f, cy - u * 0.40f)
        path.cubicTo(
            cx - u * 0.98f,
            cy - u * 0.36f,
            cx - u * 1.04f,
            cy + u * 0.34f,
            cx - u * 0.64f,
            cy + u * 0.36f,
        )
        canvas.drawPath(path, strokePaint)

        // Right floppy ear.
        path.reset()
        path.moveTo(cx + u * 0.56f, cy - u * 0.40f)
        path.cubicTo(
            cx + u * 0.98f,
            cy - u * 0.36f,
            cx + u * 1.04f,
            cy + u * 0.34f,
            cx + u * 0.64f,
            cy + u * 0.36f,
        )
        canvas.drawPath(path, strokePaint)

        // Eyes and nose dot.
        val eyeR = max(1f, stroke * 0.62f)
        canvas.drawCircle(cx - u * 0.24f, cy - u * 0.08f, eyeR, fillPaint)
        canvas.drawCircle(cx + u * 0.24f, cy - u * 0.08f, eyeR, fillPaint)
        canvas.drawCircle(cx, cy + u * 0.22f, max(1.1f, stroke * 0.78f), fillPaint)
    }

    /** Crisp apple silhouette with a top leaf matching iOS 18 Food & Drink icon. */
    private fun drawApple(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        path: Path,
        paint: Paint,
    ) {
        val u = s * 0.48f
        val topDipY = cy - u * 0.40f
        path.reset()
        path.moveTo(cx, topDipY)
        // Right upper lobe -> right cheek -> bottom-right -> bottom dimple.
        path.cubicTo(
            cx + u * 0.36f,
            cy - u * 0.64f,
            cx + u * 0.84f,
            cy - u * 0.28f,
            cx + u * 0.72f,
            cy + u * 0.28f,
        )
        path.cubicTo(
            cx + u * 0.62f,
            cy + u * 0.78f,
            cx + u * 0.22f,
            cy + u * 0.90f,
            cx,
            cy + u * 0.72f,
        )
        // Bottom dimple -> bottom-left -> left cheek -> back to top dip.
        path.cubicTo(
            cx - u * 0.22f,
            cy + u * 0.90f,
            cx - u * 0.62f,
            cy + u * 0.78f,
            cx - u * 0.72f,
            cy + u * 0.28f,
        )
        path.cubicTo(
            cx - u * 0.84f,
            cy - u * 0.28f,
            cx - u * 0.36f,
            cy - u * 0.64f,
            cx,
            topDipY,
        )
        path.close()
        canvas.drawPath(path, paint)

        // Small curved stem/leaf rising slightly right from the top dip.
        path.reset()
        path.moveTo(cx, topDipY)
        path.quadTo(cx + u * 0.04f, cy - u * 0.86f, cx + u * 0.30f, cy - u * 0.94f)
        canvas.drawPath(path, paint)
    }

    /** Soccer ball: outer circle, inner pentagon, and five radial panel seams. */
    private fun drawSoccer(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        path: Path,
        paint: Paint,
    ) {
        val r = s * 0.44f
        val innerR = r * 0.42f
        canvas.drawCircle(cx, cy, r, paint)

        path.reset()
        for (i in 0 until 5) {
            val angle = -PI / 2.0 + i * 2.0 * PI / 5.0
            val px = cx + (innerR * cos(angle)).toFloat()
            val py = cy + (innerR * sin(angle)).toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        canvas.drawPath(path, paint)

        for (i in 0 until 5) {
            val angle = -PI / 2.0 + i * 2.0 * PI / 5.0
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            canvas.drawLine(
                cx + innerR * cosA,
                cy + innerR * sinA,
                cx + r * cosA,
                cy + r * sinA,
                paint,
            )
        }
    }

    /** Front-view car matching iOS 18 Travel & Places icon. */
    private fun drawCar(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        stroke: Float,
        path: Path,
        rect: RectF,
        strokePaint: Paint,
        fillPaint: Paint,
    ) {
        val u = s * 0.48f
        val roofY = cy - u * 0.62f
        val beltY = cy - u * 0.06f
        val bodyBotY = cy + u * 0.48f
        val wheelBotY = cy + u * 0.74f

        // Cabin trapezoid roof.
        path.reset()
        path.moveTo(cx - u * 0.66f, beltY)
        path.lineTo(cx - u * 0.46f, roofY)
        path.lineTo(cx + u * 0.46f, roofY)
        path.lineTo(cx + u * 0.66f, beltY)
        canvas.drawPath(path, strokePaint)

        // Lower body.
        rect.set(cx - u * 0.86f, beltY, cx + u * 0.86f, bodyBotY)
        canvas.drawRoundRect(rect, u * 0.18f, u * 0.18f, strokePaint)

        // Wheel nubs under the body.
        val wheelInset = u * 0.64f
        canvas.drawLine(cx - wheelInset, bodyBotY, cx - wheelInset, wheelBotY, strokePaint)
        canvas.drawLine(cx + wheelInset, bodyBotY, cx + wheelInset, wheelBotY, strokePaint)

        // Headlight dots.
        val lightR = max(1f, stroke * 0.64f)
        val lightY = (beltY + bodyBotY) / 2f
        canvas.drawCircle(cx - u * 0.50f, lightY, lightR, fillPaint)
        canvas.drawCircle(cx + u * 0.50f, lightY, lightR, fillPaint)
    }

    /** Classic lightbulb outline matching iOS 18 Objects icon. */
    private fun drawLightbulb(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        path: Path,
        paint: Paint,
    ) {
        val u = s * 0.48f
        val bulbCy = cy - u * 0.24f
        val bulbR = u * 0.58f
        val neckY = cy + u * 0.48f
        val neckHalfW = u * 0.28f

        path.reset()
        path.moveTo(cx - neckHalfW, neckY)
        path.cubicTo(
            cx - neckHalfW,
            cy + u * 0.24f,
            cx - bulbR,
            cy + u * 0.12f,
            cx - bulbR,
            bulbCy,
        )
        path.cubicTo(
            cx - bulbR,
            bulbCy - bulbR * 0.96f,
            cx + bulbR,
            bulbCy - bulbR * 0.96f,
            cx + bulbR,
            bulbCy,
        )
        path.cubicTo(
            cx + bulbR,
            cy + u * 0.12f,
            cx + neckHalfW,
            cy + u * 0.24f,
            cx + neckHalfW,
            neckY,
        )
        path.close()
        canvas.drawPath(path, paint)

        // Base threads.
        canvas.drawLine(cx - u * 0.24f, cy + u * 0.68f, cx + u * 0.24f, cy + u * 0.68f, paint)
        canvas.drawLine(cx - u * 0.14f, cy + u * 0.86f, cx + u * 0.14f, cy + u * 0.86f, paint)
    }

    /** Outline heart matching iOS 18 Symbols icon. */
    private fun drawHeart(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        path: Path,
        paint: Paint,
    ) {
        val u = s * 0.48f
        val topDipY = cy - u * 0.34f
        val tipY = cy + u * 0.74f
        path.reset()
        path.moveTo(cx, tipY)
        path.cubicTo(
            cx - u * 0.96f,
            cy + u * 0.16f,
            cx - u * 0.94f,
            cy - u * 0.84f,
            cx,
            topDipY,
        )
        path.cubicTo(
            cx + u * 0.94f,
            cy - u * 0.84f,
            cx + u * 0.96f,
            cy + u * 0.16f,
            cx,
            tipY,
        )
        path.close()
        canvas.drawPath(path, paint)
    }

    /** Waving flag matching iOS 18 Flags icon. */
    private fun drawFlag(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        s: Float,
        path: Path,
        paint: Paint,
    ) {
        val u = s * 0.48f
        val poleX = cx - u * 0.52f
        val topY = cy - u * 0.76f
        val botY = cy + u * 0.78f
        val flagMidY = cy + u * 0.14f
        val rightX = cx + u * 0.66f

        // Pole.
        canvas.drawLine(poleX, topY, poleX, botY, paint)

        // Waving pennant.
        path.reset()
        path.moveTo(poleX, topY + u * 0.08f)
        path.cubicTo(
            cx - u * 0.10f,
            topY - u * 0.12f,
            cx + u * 0.24f,
            topY + u * 0.26f,
            rightX,
            topY + u * 0.08f,
        )
        path.lineTo(rightX, flagMidY)
        path.cubicTo(
            cx + u * 0.24f,
            flagMidY + u * 0.18f,
            cx - u * 0.10f,
            flagMidY - u * 0.20f,
            poleX,
            flagMidY,
        )
        canvas.drawPath(path, paint)
    }
}
