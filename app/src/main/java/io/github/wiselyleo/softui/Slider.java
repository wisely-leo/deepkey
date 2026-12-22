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
public class Slider extends View {
    public interface OnChange { void onChange(float value); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float downX, downY;
    private boolean dragging = false;
    private float touchSlop = -1f;
    private final RectF track = new RectF();
    private float min, max, value;
    private float step = 0f;
    private OnChange cb;
    private float pressScale = 0.82f;
    private ValueAnimator scaleAnimator;
    public Slider(Context c, float value, float min, float max) {
        super(c);
        this.min = min; this.max = max; this.value = value;
        setClickable(true);
        touchSlop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
    }
    private TextView valueLabel = null;
    private String valueLabelUnit = "";
    void attachValueLabel(TextView label, String unit) {
        valueLabel = label;
        valueLabelUnit = unit == null ? "" : unit;
    }
    private void refreshLabel() {
        if (valueLabel == null) return;
        final String label = fmt(value) + valueLabelUnit;
        valueLabel.setText(label);
    }
    public float getValue() { return value; }
    public void setValue(float v) {
        value = snapValue(v);
        refreshLabel();
        invalidate();
    }
    public Slider setStep(float step) {
        this.step = step > 0f ? step : 0f;
        snap();
        invalidate();
        return this;
    }
    private float snapValue(float v) {
        float clamped = Math.max(min, Math.min(max, v));
        if (step <= 0f) return clamped;
        float k = Math.round((clamped - min) / step);
        float snapped = min + k * step;
        snapped = Math.max(min, Math.min(max, snapped));
        return Math.round(snapped * 1e6f) / 1e6f;
    }
    private void snap() { value = snapValue(value); }
    public Slider setOnChange(OnChange c) { this.cb = c; return this; }

    private void animatePress(boolean active) {
        final float target = active ? 1.12f : 0.82f;
        if (scaleAnimator != null) scaleAnimator.cancel();
        scaleAnimator = ValueAnimator.ofFloat(pressScale, target);
        scaleAnimator.setDuration(active ? 130L : 200L);
        scaleAnimator.setInterpolator(active
                ? new android.view.animation.DecelerateInterpolator()
                : new android.view.animation.OvershootInterpolator(1.4f));
        scaleAnimator.addUpdateListener(a -> {
            pressScale = (Float) a.getAnimatedValue();
            invalidate();
        });
        scaleAnimator.start();
    }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(dp(getContext(), SLIDER_W), dp(getContext(), SWITCH_H));
    }
    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float trackH = dp(getContext(), TRACK_H);
        float maxTh = dp(getContext(), THUMB_R) * 1.12f;
        float th = dp(getContext(), THUMB_R) * pressScale;
        float cy = h / 2f;
        float left = maxTh, right = w - maxTh;
        float frac = (max > min) ? (value - min) / (max - min) : 0f;
        boolean en = isEnabled();
        int cTrack = en ? TRACK : DISABLED_TRACK;
        int cAccent = en ? ACCENT : DISABLED_ACCENT;
        int cKnob = en ? KNOB : DISABLED_KNOB;
        paint.setColor(cTrack);
        track.set(left, cy - trackH / 2f, right, cy + trackH / 2f);
        cv.drawRoundRect(track, trackH / 2f, trackH / 2f, paint);
        float cx = left + (right - left) * frac;
        paint.setColor(cAccent);
        track.set(left, cy - trackH / 2f, cx, cy + trackH / 2f);
        cv.drawRoundRect(track, trackH / 2f, trackH / 2f, paint);
        paint.setColor(cKnob);
        cv.drawCircle(cx, cy, th, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(getContext(), 0.5f));
        paint.setColor(DARK ? 0x33000000 : 0x1F000000);
        cv.drawCircle(cx, cy, th, paint);
        paint.setStyle(Paint.Style.FILL);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                dragging = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                animatePress(true);
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (!dragging) {
                    float dx = Math.abs(e.getX() - downX);
                    float dy = Math.abs(e.getY() - downY);
                    if (dx < touchSlop && dy < touchSlop) return true;
                    if (dy > dx) {
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                        dragging = false;
                        animatePress(false);
                        return false;
                    }
                    dragging = true;
                }
                applyX(e.getX());
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (dragging) {
                    applyX(e.getX());
                    if (cb != null) cb.onChange(value);
                }
                dragging = false;
                animatePress(false);
                if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                return true;
        }
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
    private void applyX(float x) {
        float th = dp(getContext(), THUMB_R) * 1.12f;
        float left = th, right = getWidth() - th;
        float frac = (right > left) ? (x - left) / (right - left) : 0f;
        frac = Math.max(0f, Math.min(1f, frac));
        value = snapValue(min + (max - min) * frac);
        refreshLabel();
        invalidate();
        if (cb != null) cb.onChange(value);
    }
}
