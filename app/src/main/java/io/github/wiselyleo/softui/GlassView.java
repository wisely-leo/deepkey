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

public abstract class GlassView extends android.widget.FrameLayout {
    final float radiusDp;
    final int tint;
    final float cornerDp;
    final Painter painter;
    int relX = Integer.MIN_VALUE, relY = Integer.MIN_VALUE;
    final Paint srcPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private boolean started;
    GlassView(Context c, float radiusDp, int tint, float cornerDp) {
        super(c);
        this.radiusDp = radiusDp;
        this.tint = tint;
        this.cornerDp = cornerDp;
        srcPaint.setDither(true);
        setClipToOutline(true);
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                int w = v.getWidth(), h = v.getHeight();
                if (w <= 0 || h <= 0) { o.setEmpty(); return; }
                o.setRoundRect(0, 0, w, h,
                        Math.max(0f, dp(v.getContext(), GlassView.this.cornerDp)));
            }
        });
        painter = new Painter(this);
        addView(painter, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (((tint >>> 24) != 0) || ((GLASS_EDGE >>> 24) != 0)) {
            View skin = new View(c);
            skin.setClickable(false);
            skin.setBackground(new GlassDrawable(c, cornerDp, tint));
            addView(skin, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        applyNativeBlur();
    }
    private void applyNativeBlur() {
        if (android.os.Build.VERSION.SDK_INT < 31) {
            SoftUi.diag("API<31：系统无 RenderEffect，玻璃层降级为不模糊");
            return;
        }
        float px = Math.max(0.1f, dp(getContext(), radiusDp));
        try {
            painter.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                    px, px, android.graphics.Shader.TileMode.CLAMP));
        } catch (Throwable t) {
            SoftUi.diag("setRenderEffect 失败: " + t);
        }
    }
    public void start() {
        if (started) return;
        started = true;
        SoftUi.diag("玻璃层启动: " + getClass().getSimpleName()
                + " r=" + radiusDp + "dp corner=" + cornerDp
                + " 原生模糊=" + (android.os.Build.VERSION.SDK_INT >= 31));
        final Runnable bind = () -> {
            View sc = scrollSource();
            GlassSync.register(this);
            GlassSync.attach(sc != null ? sc : this);
            cacheLocation();
            doTick();
        };
        if (isAttachedToWindow()) {
            bind.run();
        } else {
            addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { bind.run(); }
                @Override public void onViewDetachedFromWindow(View v) { }
            });
        }
        addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> doTick());
    }
    View scrollSource() {
        android.view.ViewParent p = getParent();
        while (p != null) {
            if (p instanceof android.widget.ScrollView) return (View) p;
            p = p.getParent();
        }
        return null;
    }
    final void cacheLocation() {
        try {
            getLocationInWindow(GlassSync.LOC2);
            // 只用「本窗口」的壁纸锚点：一级 / 二级 Activity 同时存在时不能拿另一个窗口的
            // BackdropView（滑入 / 滑出动画期间还带 translationX）来算偏移，否则返回后玻璃会错位/丢失。
            View bd = Backdrop.anchorOf(this);
            if (bd != null && bd != this) {
                bd.getLocationInWindow(GlassSync.LOC1);
                relX = GlassSync.LOC2[0] - GlassSync.LOC1[0];
                relY = GlassSync.LOC2[1] - GlassSync.LOC1[1];
            } else if (bd == this) {
                relX = 0;
                relY = 0;
            } else if (relX == Integer.MIN_VALUE || relY == Integer.MIN_VALUE) {
                // 本窗口没有登记壁纸锚点（无壁纸 / 独立对话框窗口）：壁纸默认铺满窗口，退回窗口坐标；
                // 已算过就保持上一次正确偏移，不要突然归零导致玻璃错位。
                relX = GlassSync.LOC2[0];
                relY = GlassSync.LOC2[1];
            }
        } catch (Throwable ignored) {}
    }
    final void doTick() {
        cacheLocation();
        painter.invalidate();
    }
    void onTick() { doTick(); }

    abstract void drawSource(Canvas cv);
    @SuppressLint("ViewConstructor")
    static final class Painter extends View {
        private final GlassView owner;
        Painter(GlassView owner) {
            super(owner.getContext());
            this.owner = owner;
            setWillNotDraw(false);
        }
        @Override protected void onDraw(Canvas cv) { owner.drawSource(cv); }
    }
}
