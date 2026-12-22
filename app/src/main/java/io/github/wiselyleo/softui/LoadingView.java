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
public class LoadingView extends View {
    private final Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF lrect = new RectF();
    private float angle = 0f;
    private ValueAnimator spinner;
    private float sizeDp = 28f;
    private float strokeDp = 3f;
    public LoadingView(Context c) {
        super(c);
    }
    /** 直径（dp，默认 28）。 */
    public LoadingView setSizeDp(float dpValue) {
        sizeDp = Math.max(8f, dpValue);
        requestLayout();
        return this;
    }
    /** 线宽（dp，默认 3）。 */
    public LoadingView setStrokeDp(float dpValue) {
        strokeDp = Math.max(1f, dpValue);
        invalidate();
        return this;
    }
    public void start() {
        if (spinner != null || !isAttachedToWindow()) return;
        spinner = ValueAnimator.ofFloat(0f, 360f);
        spinner.setDuration(900L);
        spinner.setRepeatCount(ValueAnimator.INFINITE);
        spinner.setInterpolator(new android.view.animation.LinearInterpolator());
        spinner.addUpdateListener(a -> {
            angle = (Float) a.getAnimatedValue();
            invalidate();
        });
        spinner.start();
    }
    public void stop() {
        if (spinner != null) {
            try { spinner.cancel(); } catch (Throwable ignored) {}
            spinner = null;
        }
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        start();
    }
    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
    @Override protected void onMeasure(int w, int h) {
        int s = dp(getContext(), sizeDp);
        setMeasuredDimension(resolveSize(s, w), resolveSize(s, h));
    }
    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float stroke = dp(getContext(), strokeDp);
        float r = Math.min(w, h) / 2f - stroke / 2f;
        if (r <= 0f) return;
        lrect.set(w / 2f - r, h / 2f - r, w / 2f + r, h / 2f + r);
        lp.setStyle(Paint.Style.STROKE);
        lp.setStrokeWidth(stroke);
        lp.setStrokeCap(Paint.Cap.ROUND);
        lp.setColor(isEnabled() ? TRACK : DISABLED_TRACK);
        cv.drawArc(lrect, 0f, 360f, false, lp);
        lp.setColor(isEnabled() ? ACCENT : DISABLED_ACCENT);
        cv.drawArc(lrect, angle, 100f, false, lp);
    }
}
