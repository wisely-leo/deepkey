/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.wiselyleo.softui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import static io.github.wiselyleo.softui.SoftUi.*;

final class GlassDrawable extends android.graphics.drawable.Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rr = new RectF();
    private final float radius;
    GlassDrawable(Context c, float cornerDp, int tint) {
        radius = dp(c, cornerDp);
        fill.setColor(tint);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Math.max(1f, dp(c, 0.5f)));
        edge.setColor(GLASS_EDGE);
    }
    @Override public void draw(Canvas cv) {
        android.graphics.Rect b = getBounds();
        rr.set(b.left, b.top, b.right, b.bottom);
        cv.drawRoundRect(rr, radius, radius, fill);
        cv.drawRoundRect(rr, radius, radius, edge);
    }
    @Override public void setAlpha(int a) { fill.setAlpha(a); }
    @Override public void setColorFilter(android.graphics.ColorFilter f) { fill.setColorFilter(f); }
    @Override @SuppressWarnings("deprecation")
    public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
}
