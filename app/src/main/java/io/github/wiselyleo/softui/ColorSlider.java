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
public class ColorSlider extends View {
    public interface OnColorChange { void onChange(int color, float hue01); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private android.graphics.LinearGradient rainbow;
    private float rainbowLeft = Float.NaN, rainbowRight = Float.NaN;
    private final float[] hsv = new float[3];
    private float downX, downY;
    private boolean dragging = false;
    private float touchSlop = -1f;
    private final RectF track = new RectF();

    private float frac = 0f;
    private OnColorChange cb;
    private float pressScale = 0.82f;
    private ValueAnimator scaleAnimator;
    private boolean enabledColor = true;

    public ColorSlider(Context c, float startFrac) {
        super(c);
        this.frac = Math.max(0f, Math.min(1f, startFrac));
        setClickable(true);
        touchSlop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
    }

    public void setFrac(float f) { frac = Math.max(0f, Math.min(1f, f)); invalidate(); }
    public ColorSlider setOnChange(OnColorChange c) { this.cb = c; return this; }

    public int currentColor() {
        if (!enabledColor) return 0x9E9E9E;
        hsv[0] = frac * 360f; hsv[1] = 0.72f; hsv[2] = 0.88f;
        return android.graphics.Color.HSVToColor(hsv);
    }

    private void animatePress(boolean active) {
        final float target = active ? 1.12f : 0.82f;
        if (scaleAnimator != null) scaleAnimator.cancel();
        scaleAnimator = ValueAnimator.ofFloat(pressScale, target);
        scaleAnimator.setDuration(active ? 130L : 200L);
        scaleAnimator.addUpdateListener(a -> { pressScale = (Float) a.getAnimatedValue(); invalidate(); });
        scaleAnimator.start();
    }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(dp(getContext(), SLIDER_W), dp(getContext(), SWITCH_H));
    }
    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float trackH = dp(getContext(), Math.max(TRACK_H, 8f));
        float maxTh = dp(getContext(), THUMB_R) * 1.12f;
        float th = dp(getContext(), THUMB_R) * pressScale;
        float cy = h / 2f;
        float left = maxTh, right = w - maxTh;
        track.set(left, cy - trackH / 2f, right, cy + trackH / 2f);
        if (rainbow == null
                || Math.abs(rainbowLeft - left) > 0.5f
                || Math.abs(rainbowRight - right) > 0.5f) {
            int[] colors = new int[37];
            for (int i = 0; i <= 36; i++) {
                hsv[0] = i * 10f; hsv[1] = 0.72f; hsv[2] = 0.88f;
                colors[i] = android.graphics.Color.HSVToColor(hsv);
            }
            rainbow = new android.graphics.LinearGradient(left, 0, right, 0, colors, null,
                    android.graphics.Shader.TileMode.CLAMP);
            rainbowLeft = left;
            rainbowRight = right;
        }
        paint.setShader(enabledColor ? rainbow : null);
        if (!enabledColor) paint.setColor(DISABLED_TRACK);
        float r = trackH / 2f;
        cv.drawRoundRect(track, r, r, paint);
        paint.setShader(null);

        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(dp(getContext(), 0.7f));
        border.setColor(DARK ? 0x33FFFFFF : 0x22000000);
        cv.drawRoundRect(track, r, r, border);

        float cx = left + (right - left) * frac;
        if (enabledColor) {
            hsv[0] = frac * 360f; hsv[1] = 0.72f; hsv[2] = 0.88f;
            paint.setColor(android.graphics.Color.HSVToColor(hsv));
        } else {
            paint.setColor(DISABLED_KNOB);
        }
        cv.drawCircle(cx, cy, th, paint);
        border.setStrokeWidth(dp(getContext(), 1.5f));
        border.setColor(0xFFFFFFFF);
        cv.drawCircle(cx, cy, th, border);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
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
                        dragging = false; animatePress(false); return false;
                    }
                    dragging = true;
                }
                applyX(e.getX());
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (dragging) { applyX(e.getX()); fire(); }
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
        float f = (right > left) ? (x - left) / (right - left) : 0f;
        frac = Math.max(0f, Math.min(1f, f));
        invalidate();
        fire();
    }
    private void fire() {
        if (cb != null) cb.onChange(currentColor(), frac);
    }
}
