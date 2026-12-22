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

public class Switch extends View {
    public interface OnChange { void onChange(boolean value); }
    public interface OnToggle { void onToggle(boolean value); }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private boolean checked;
    private float anim = 0f;
    private OnChange cb;
    private ValueAnimator animator;
    private boolean dragging = false;
    private float downX = 0f;
    private float touchSlop;
    private float pressScale = 1f;
    private ValueAnimator scaleAnimator;
    public Switch(Context c) {
        super(c);
        setClickable(true);
        touchSlop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
    }
    public void setChecked(boolean v) {
        if (checked == v) return;
        checked = v;
        animateTo(v ? 1f : 0f);
        if (cb != null) cb.onChange(checked);
    }
    public void setCheckedImmediate(boolean v) {
        if (animator != null) { animator.cancel(); animator = null; }
        checked = v;
        anim = v ? 1f : 0f;
        invalidate();
    }
    public boolean isChecked() { return checked; }
    public Switch setOnChange(OnChange c) { this.cb = c; return this; }

    private void animatePress(boolean down) {
        final float target = down ? 1.12f : 1.0f;
        if (scaleAnimator != null) scaleAnimator.cancel();
        scaleAnimator = ValueAnimator.ofFloat(pressScale, target);
        scaleAnimator.setDuration(down ? 130L : 180L);
        scaleAnimator.setInterpolator(down
                ? new android.view.animation.DecelerateInterpolator()
                : new android.view.animation.OvershootInterpolator(1.6f));
        scaleAnimator.addUpdateListener(a -> {
            pressScale = (Float) a.getAnimatedValue();
            invalidate();
        });
        scaleAnimator.start();
    }
    private void animateTo(float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(anim, target);
        animator.setDuration(180L);
        animator.addUpdateListener(a -> {
            anim = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }
    private void snapTo(float target) {
        if (animator != null) { animator.cancel(); animator = null; }
        anim = target;
        invalidate();
    }
    private void commitFromAnim() {
        boolean target = anim >= 0.5f;
        snapTo(target ? 1f : 0f);
        if (target != checked) {
            checked = target;
            if (cb != null) cb.onChange(checked);
        }
    }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(dp(getContext(), SWITCH_W), dp(getContext(), SWITCH_H));
    }
    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float r = h / 2f;
        int off = SWITCH_OFF, on = ACCENT;
        int trackColor = blend(off, on, anim);
        paint.setColor(trackColor);
        rect.set(0, 0, w, h);
        cv.drawRoundRect(rect, r, r, paint);
        float pad = dp(getContext(), KNOB_PAD);
        float kr = r - pad;
        float cx = pad + kr + (w - 2 * (pad + kr)) * anim;
        float cy = h / 2f;
        paint.setColor(KNOB);
        cv.drawCircle(cx, cy, kr * pressScale, paint);
    }
    private float knobMinX() {
        float h = getHeight();
        float kr = h / 2f - dp(getContext(), KNOB_PAD);
        return dp(getContext(), KNOB_PAD) + kr;
    }
    private float knobTravel() {
        float w = getWidth(), h = getHeight();
        float r = h / 2f;
        float pad = dp(getContext(), KNOB_PAD);
        float kr = r - pad;
        return w - 2 * (pad + kr);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (animator != null) { animator.cancel(); animator = null; }
                dragging = false;
                downX = e.getX();
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                animatePress(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                if (!dragging && Math.abs(dx) > touchSlop) {
                    dragging = true;
                }
                if (dragging) {
                    float travel = knobTravel();
                    if (travel > 0f) {
                        float raw = (e.getX() - knobMinX()) / travel;
                        anim = Math.max(0f, Math.min(1f, raw));
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (dragging) {
                    commitFromAnim();
                } else {
                    checked = !checked;
                    animateTo(checked ? 1f : 0f);
                    if (cb != null) cb.onChange(checked);
                }
                animatePress(false);
                dragging = false;
                if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                return true;
            }
        }
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
