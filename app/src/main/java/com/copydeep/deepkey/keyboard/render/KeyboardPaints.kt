package com.copydeep.deepkey.keyboard.render

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.copydeep.deepkey.keyboard.SystemTypefaces

/**
 * Paint and typeface objects shared by the keyboard painters. The keyboard is
 * drawn on a single canvas, so one set of paints is reused for every frame.
 * Text uses the device's system sans-serif family; no font ships in the APK.
 */
class KeyboardPaints {

    val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    val shadow = Paint(Paint.ANTI_ALIAS_FLAG)

    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    val capPath = Path()

    val iconPath = Path()

    val iconRect = RectF()

    val shadowRect = RectF()

    val textBounds = Rect()

    val fontMetrics = Paint.FontMetrics()

    val typefaceRegular: Typeface = SystemTypefaces.regular

    val typefaceFunction: Typeface = SystemTypefaces.functionLabel

    val typefaceCandidate: Typeface = SystemTypefaces.candidate

    val typefaceKaomoji: Typeface = SystemTypefaces.kaomoji

    val typefaceMedium: Typeface = SystemTypefaces.medium
}
