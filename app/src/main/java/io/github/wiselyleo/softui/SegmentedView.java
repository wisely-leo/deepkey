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
public class SegmentedView extends View {
    private final String[] labels;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final android.graphics.RectF thumb = new RectF();
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.text.TextPaint txp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private int selected;
    private float anim;
    private ValueAnimator animator;
    private float pressScale = 1f;
    private ValueAnimator scaleAnimator;
    private final IntCb cb;
    public SegmentedView(Context c, String[] labels, int selected, IntCb cb) {
        super(c);
        this.labels = labels;
        this.selected = Math.max(0, Math.min(labels.length - 1, selected));
        this.anim = this.selected;
        this.cb = cb;
        setClickable(true);
    }
    /** 立即设置选中项（无动画、不触发回调），用于从数据源刷新界面。 */
    public void setSelectedImmediate(int idx) {
        if (idx < 0 || idx >= labels.length) return;
        if (animator != null) { animator.cancel(); animator = null; }
        selected = idx;
        anim = idx;
        invalidate();
    }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(getLayoutParams() != null && getLayoutParams().width > 0
                ? getLayoutParams().width : dp(getContext(), 192f),
                getLayoutParams() != null && getLayoutParams().height > 0
                        ? getLayoutParams().height : dp(getContext(), 32f));
    }
    private void select(int idx, boolean notify) {
        if (idx < 0 || idx >= labels.length) return;
        if (idx == selected) return;
        if (animator != null) animator.cancel();
        final int target = idx;
        animator = ValueAnimator.ofFloat(anim, idx);
        animator.setDuration(220L);
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator());
        animator.addUpdateListener(a -> { anim = (Float) a.getAnimatedValue(); invalidate(); });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                anim = target;
                invalidate();

                if (notify && cb != null) cb.run(target);
            }
        });
        animator.start();
        selected = idx;
    }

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
    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        if (!isEnabled()) return false;
        float segW = getWidth() / (float) labels.length;
        switch (e.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:

                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true;
                downX = e.getX();
                moved = false;
                animatePress(true);

                return true;
            case android.view.MotionEvent.ACTION_MOVE:
                if (dragging) {
                    if (Math.abs(e.getX() - downX) > dp(getContext(), 4f)) moved = true;
                    if (moved) snapToIndex(e.getX(), segW, false);
                }
                return true;
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                if (dragging) {
                    dragging = false;
                    final int idx = indexAt(e.getX(), segW);
                    commitTo(idx);
                }
                animatePress(false);
                performClick();
                return true;
        }
        return true;
    }
    private boolean dragging = false;
    private float downX = 0f;
    private boolean moved = false;

    private void snapToIndex(float x, float segW, boolean notify) {
        if (animator != null) { animator.cancel(); animator = null; }
        float t = Math.max(0f, Math.min(labels.length - 1, x / segW));
        anim = t;
        invalidate();
    }
    private int indexAt(float x, float segW) {
        return Math.max(0, Math.min(labels.length - 1, (int) (x / segW)));
    }

    private void commitTo(final int idx) {
        final int clamped = Math.max(0, Math.min(labels.length - 1, idx));
        final boolean changed = (clamped != selected);
        selected = clamped;
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(anim, selected);
        animator.setDuration(180L);
        animator.setInterpolator(new android.view.animation.DecelerateInterpolator());
        animator.addUpdateListener(a -> { anim = (Float) a.getAnimatedValue(); invalidate(); });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                anim = selected;
                invalidate();
                if (changed && cb != null) cb.run(selected);
            }
        });
        animator.start();
    }
    @Override public boolean performClick() { super.performClick(); return true; }
    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float r = h / 2f;

        paint.setColor(DARK ? 0x66000000 : 0x16000000);
        rect.set(0, 0, w, h);
        cv.drawRoundRect(rect, r, r, paint);

        float segW = w / labels.length;
        float pad = dp(getContext(), 2f);
        float left = pad + segW * anim;
        thumb.set(left, pad, left + (segW - pad * 2), h - pad);

        if (pressScale != 1f) {
            float cxT = thumb.centerX(), cyT = thumb.centerY();
            float hw = thumb.width() / 2f * pressScale;
            float hh = thumb.height() / 2f * pressScale;
            thumb.set(cxT - hw, cyT - hh, cxT + hw, cyT + hh);
        }
        tp.setColor(DARK ? 0xFF636366 : 0xFFFFFFFF);
        tp.setShadowLayer(dp(getContext(), 3f), 0f, dp(getContext(), 1f),
                DARK ? 0x40000000 : 0x22000000);
        cv.drawRoundRect(thumb, thumb.height() / 2f, thumb.height() / 2f, tp);
        tp.clearShadowLayer();

        txp.setTextSize(dp(getContext(), 13.5f));
        txp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        txp.setTextAlign(Paint.Align.CENTER);
        float baseline = h / 2f - (txp.descent() + txp.ascent()) / 2f;
        for (int i = 0; i < labels.length; i++) {
            float cx = segW * i + segW / 2f;

            boolean on = Math.abs(anim - i) < 0.5f;
            txp.setColor(on ? (DARK ? 0xFFFFFFFF : 0xFF000000) : TEXT_SECONDARY);
            cv.drawText(labels[i], cx, baseline, txp);
        }
    }
}
