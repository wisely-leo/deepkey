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

final class Backdrop {
    static android.graphics.Bitmap src;

    static java.lang.ref.WeakReference<View> anchor;
    /**
     * 按窗口（DecorView）各自登记壁纸锚点。
     * 一级 / 二级 Activity 会同时存在：若所有窗口共用同一个静态 anchor，二级页面在前台时
     * 一级页面的玻璃层会拿二级页面的 BackdropView（滑入 / 滑出时还带 translationX）来算
     * 采样偏移，返回后一级页面毛玻璃就会错位 / 不可见。
     */
    private static final java.util.WeakHashMap<View, java.lang.ref.WeakReference<View>> ANCHORS =
            new java.util.WeakHashMap<>();
    static final float[] MAP = new float[3];
    /** 上次登记时屏幕尺寸：anchor 还没测量/布局时用它兜底计算映射。 */
    static int screenW, screenH;
    private Backdrop() {}
    static void setSource(android.graphics.Bitmap b, View anchorView) {
        if (src != b && SoftUi.diagEnabled()) {
            SoftUi.diag("壁纸登记: " + (b == null ? "null"
                    : b.getWidth() + "x" + b.getHeight()
                      + " id=" + Integer.toHexString(System.identityHashCode(b))));
        }
        src = b;
        if (anchorView != null) {
            anchor = new java.lang.ref.WeakReference<>(anchorView);
            try {
                View root = anchorView.getRootView();
                if (root != null) {
                    ANCHORS.put(root, new java.lang.ref.WeakReference<>(anchorView));
                }
            } catch (Throwable ignored) {}
            try {
                android.util.DisplayMetrics dm = anchorView.getResources().getDisplayMetrics();
                if (dm != null && dm.widthPixels > 0 && dm.heightPixels > 0) {
                    screenW = dm.widthPixels;
                    screenH = dm.heightPixels;
                }
            } catch (Throwable ignored) {}
        } else if (b == null) {
            anchor = null;
            try { ANCHORS.clear(); } catch (Throwable ignored) {}
        }
    }
    /** 取与 v 同窗口的壁纸锚点；没有登记时退回全局锚点（仅当它也在同一窗口）。 */
    static View anchorOf(View v) {
        if (v == null) return null;
        try {
            View root = v.getRootView();
            java.lang.ref.WeakReference<View> r = ANCHORS.get(root);
            View a = r == null ? null : r.get();
            if (a != null && a.getRootView() == root) return a;
            View g = anchor == null ? null : anchor.get();
            if (g != null && g.getRootView() == root) return g;
        } catch (Throwable ignored) {}
        return null;
    }
    static boolean ready() {
        return src != null && !src.isRecycled();
    }
    static boolean mapping() {
        return mapping(null);
    }
    static boolean mapping(View forView) {
        if (!ready()) return false;
        View a = forView == null
                ? (anchor == null ? null : anchor.get())
                : anchorOf(forView);
        // 指定了 forView 但本窗口没有壁纸锚点（该窗口没有壁纸，例如只有首页设置了壁纸时的
        // 二级页面）：不要退回屏幕尺寸去采样全局壁纸，否则首页壁纸会串到二级页面的毛玻璃里。
        if (forView != null && a == null) return false;
        int aw = 0, ah = 0;
        if (a != null) {
            aw = a.getWidth();
            ah = a.getHeight();
        }
        // 后台 Activity 重建时 anchor 可能还没测量/布局（宽高为 0）：退回屏幕尺寸，
        // 避免毛玻璃因为拿不到映射尺寸而整个不画（系统切换深色后毛玻璃失效）。
        if (aw <= 0 || ah <= 0) {
            aw = screenW;
            ah = screenH;
        }
        if (aw <= 0 || ah <= 0) return false;
        int bw = src.getWidth(), bh = src.getHeight();
        if (bw <= 0 || bh <= 0) return false;
        float sc = Math.max((float) aw / bw, (float) ah / bh);
        MAP[0] = sc;
        MAP[1] = (aw - bw * sc) / 2f;
        MAP[2] = (ah - bh * sc) / 2f;
        return true;
    }
    static void drawInto(Canvas cv, int relX, int relY, Paint p) {
        drawInto(cv, relX, relY, p, null);
    }
    static void drawInto(Canvas cv, int relX, int relY, Paint p, View forView) {
        if (!mapping(forView)) return;
        cv.save();
        cv.translate(MAP[1] - relX, MAP[2] - relY);
        cv.scale(MAP[0], MAP[0]);
        cv.drawBitmap(src, 0, 0, p);
        cv.restore();
    }
}
