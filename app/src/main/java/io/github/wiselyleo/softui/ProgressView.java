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

@SuppressLint("ViewConstructor")
public class ProgressView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float progress = 0f;
    public ProgressView(Context c) {
        super(c);
    }
    public ProgressView setProgress(float v) {
        progress = Math.max(0f, Math.min(1f, v));
        invalidate();
        return this;
    }
    public float getProgress() { return progress; }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(dp(getContext(), 200f), w),
                resolveSize(dp(getContext(), 4f), h));
    }
    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float r = h / 2f;
        paint.setColor(isEnabled() ? TRACK : DISABLED_TRACK);
        rect.set(0, 0, w, h);
        cv.drawRoundRect(rect, r, r, paint);
        float fw = w * progress;
        if (fw > 0f) {
            paint.setColor(isEnabled() ? ACCENT : DISABLED_ACCENT);
            rect.set(0, 0, fw, h);
            cv.drawRoundRect(rect, r, r, paint);
        }
    }
}
