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
public class LiveGlass extends GlassView {
    private static final int SCALE = 4;
    private final View content;
    private final int[] locA = new int[2];
    private final int[] locB = new int[2];
    private final android.graphics.Rect dst = new android.graphics.Rect();
    private android.graphics.Bitmap buf;
    public LiveGlass(Context c, View content, float radiusDp, int tint, float cornerDp) {
        super(c, radiusDp, tint, cornerDp);
        this.content = content;
    }
    @Override View scrollSource() { return content; }
    private long lastFingerprint = Long.MIN_VALUE;

    private long contentFingerprint(int w, int h) {
        long fp = 1125899906842597L;
        fp = fp * 31 + w;
        fp = fp * 31 + h;
        fp = fp * 31 + relX;
        fp = fp * 31 + relY;
        if (content != null) {
            fp = fp * 31 + content.getWidth();
            fp = fp * 31 + content.getHeight();
            fp = fp * 31 + content.getScrollX();
            fp = fp * 31 + content.getScrollY();
            if (content instanceof android.widget.ScrollView) {
                android.widget.ScrollView sv = (android.widget.ScrollView) content;
                fp = fp * 31 + sv.getScrollX();
                fp = fp * 31 + sv.getScrollY();
            }
            content.getLocationInWindow(locA);
            fp = fp * 31 + locA[0];
            fp = fp * 31 + locA[1];
        }
        // 壁纸底图换了也要重画采样（缓冲区里同时画了壁纸和内容）
        fp = fp * 31 + System.identityHashCode(Backdrop.src);
        return fp;
    }
    /** LiveGlass 的重绘判据还要包含内容滚动 / 位置：只看 relX/relY 会漏掉滚动时的内容变化。 */
    @Override long tickSignature() {
        return contentFingerprint(getWidth(), getHeight());
    }
    /**
     * 采样区完整落在 target 的空白区域（没有子控件与它相交，也没有背景）时不用软件重绘。
     * 典型场景：首页在顶部时，顶栏采样区只覆盖内容容器的顶部 padding，
     * 但 target.draw 仍会把整页（卡片 / 文字 / 毛玻璃层）递归软件绘制一遍。
     * 只对原生 LinearLayout 做此判断，其它 View / 自定义 ViewGroup 一律返回 false（照常绘制）。
     */
    private static boolean blankInRect(View v, int left, int top, int right, int bottom) {
        if (v == null || v.getClass() != android.widget.LinearLayout.class) return false;
        android.view.ViewGroup g = (android.view.ViewGroup) v;
        if (g.getScrollX() != 0 || g.getScrollY() != 0) return false;
        if (g.getBackground() != null || g.getForeground() != null) return false;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch == null || ch.getVisibility() == View.GONE) continue;
            if (ch.getTranslationX() != 0f || ch.getTranslationY() != 0f
                    || ch.getScaleX() != 1f || ch.getScaleY() != 1f
                    || ch.getRotation() != 0f || ch.getAlpha() < 1f) return false;
            if (ch.getRight() > left && ch.getLeft() < right
                    && ch.getBottom() > top && ch.getTop() < bottom) return false;
        }
        return true;
    }
    @Override void drawSource(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (relX == Integer.MIN_VALUE) cacheLocation();
        int sw = Math.max(1, w / SCALE), sh = Math.max(1, h / SCALE);
        boolean sizeChanged = (buf == null || buf.isRecycled()
                || buf.getWidth() != sw || buf.getHeight() != sh);
        if (sizeChanged) {
            if (buf != null) buf.recycle();
            buf = android.graphics.Bitmap.createBitmap(
                    sw, sh, android.graphics.Bitmap.Config.ARGB_8888);
            lastFingerprint = Long.MIN_VALUE;
        }
        long fp = contentFingerprint(w, h);
        if (fp != lastFingerprint) {
            buf.eraseColor(CANVAS);
            Canvas cc = new Canvas(buf);
            cc.scale(1f / SCALE, 1f / SCALE);
            if (Backdrop.ready()) Backdrop.drawInto(cc, relX, relY, srcPaint, this);
            if (content != null) {
                content.getLocationInWindow(locA);
                getLocationInWindow(locB);
                int tx = locA[0] - locB[0];
                int ty = locA[1] - locB[1];
                View target = content;
                if (content instanceof android.widget.ScrollView) {
                    android.widget.ScrollView sv = (android.widget.ScrollView) content;
                    tx -= sv.getScrollX();
                    ty -= sv.getScrollY();
                    if (sv.getChildCount() > 0) target = sv.getChildAt(0);
                }
                if (!blankInRect(target, -tx, -ty, w - tx, h - ty)) {
                    cc.save();
                    cc.translate(tx, ty);
                    target.draw(cc);
                    cc.restore();
                }
            }
            cc.setBitmap(null);
            lastFingerprint = fp;
        }
        dst.set(0, 0, w, h);
        cv.drawBitmap(buf, null, dst, srcPaint);
    }
}
