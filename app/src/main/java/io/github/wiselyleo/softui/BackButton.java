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
public class BackButton extends View {
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path path = new android.graphics.Path();
    private final OnClick cb;
    private boolean pressed = false;
    public BackButton(Context c, String desc, OnClick cb) {
        super(c);
        this.cb = cb;
        setClickable(true);
        setFocusable(true);
        setContentDescription(desc == null || desc.length() == 0 ? "返回" : desc);
    }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(dp(getContext(), 44f), w),
                resolveSize(dp(getContext(), 44f), h));
    }
    @Override protected void onDraw(Canvas cv) {
        final float w = getWidth(), h = getHeight();
        final float cx = w / 2f, cy = h / 2f;
        if (pressed) {
            bp.setStyle(Paint.Style.FILL);
            bp.setColor(PRESS_FILL);
            cv.drawCircle(cx, cy, dp(getContext(), 18f), bp);
        }
        final float arm = dp(getContext(), 8.5f);
        final float dx = dp(getContext(), 5.5f);
        bp.setStyle(Paint.Style.STROKE);
        bp.setStrokeWidth(dp(getContext(), 2.4f));
        bp.setStrokeCap(Paint.Cap.ROUND);
        bp.setStrokeJoin(Paint.Join.ROUND);
        bp.setColor(isEnabled() ? TEXT_PRIMARY : TEXT_SECONDARY);
        path.reset();
        path.moveTo(cx + dx / 2f, cy - arm);
        path.lineTo(cx - dx / 2f, cy);
        path.lineTo(cx + dx / 2f, cy + arm);
        cv.drawPath(path, bp);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE: {
                boolean in = e.getX() >= 0 && e.getX() <= getWidth()
                        && e.getY() >= 0 && e.getY() <= getHeight();
                if (in != pressed) {
                    pressed = in;
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                boolean in = e.getX() >= 0 && e.getX() <= getWidth()
                        && e.getY() >= 0 && e.getY() <= getHeight();
                pressed = false;
                invalidate();
                if (in) performClick();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                invalidate();
                return true;
        }
        return true;
    }
    @Override public boolean performClick() {
        super.performClick();
        if (cb != null) cb.onClick();
        return true;
    }
}
