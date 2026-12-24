/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.wiselyleo.softui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

/**
 * 页面过渡的景深（depth）实现：上层毛玻璃面板 + 投影阴影、下层渐进模糊与
 * 预测返回跟手动画。拆分自 SoftUi 门面类，不直接对外公开。
 */
final class SoftUiDepth {
    private SoftUiDepth() {}

    static int animWidth(final View v) {
        int w = v.getWidth();
        if (w <= 0) w = v.getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, w);
    }
    static android.view.animation.Interpolator slideEaseOut() {
        return new android.view.animation.PathInterpolator(0.2f, 0.85f, 0.3f, 1f);
    }
    static android.view.animation.Interpolator slideEaseIn() {
        return new android.view.animation.PathInterpolator(0.35f, 0f, 0.85f, 0.4f);
    }

    /* ---------- 景深（depth）：上层毛玻璃面板 + 投影阴影 ---------- */
    /** 上层页面滑动时的最大投影高度（dp）。 */
    static final float DEPTH_ELEVATION_DP = 14f;
    /** 上层毛玻璃面板背景的高斯模糊半径（dp）。 */
    static final float DEPTH_GLASS_BLUR_DP = 18f;
    /** 下层（一级）页面在动画期间的最大压暗强度（0~1）。 */
    static final float UNDERLAY_DIM = 0.24f;
    /** 下层（一级）页面在预测返回 / 动画期间的最大高斯模糊半径（dp）。 */
    static final float UNDERLAY_BLUR_DP = 18f;
    /** 预测返回跟手 / 收尾动画进行中的页面：期间玻璃采样不限帧（GlassRate 例外）。 */
    private static final java.util.ArrayList<View> backHolds = new java.util.ArrayList<>();
    private static void holdBack(final View v) {
        if (v == null) return;
        if (!backHolds.contains(v)) backHolds.add(v);
        GlassRate.setPredictiveBackActive(!backHolds.isEmpty());
    }
    private static void releaseBack(final View v) {
        if (v == null) {
            backHolds.clear();
        } else {
            for (int i = backHolds.size() - 1; i >= 0; i--) {
                if (backHolds.get(i) == v) backHolds.remove(i);
            }
        }
        GlassRate.setPredictiveBackActive(!backHolds.isEmpty());
    }
    static java.lang.ref.WeakReference<View> underlayRef;
    /** 动画令牌：被手势 / 新动画打断后，挂起的 post 不再启动旧动画。 */
    static final java.util.WeakHashMap<View, Object> depthTokens =
            new java.util.WeakHashMap<>();
    static final java.util.WeakHashMap<View, android.animation.ValueAnimator> depthAnims =
            new java.util.WeakHashMap<>();
    static final java.util.WeakHashMap<View, DepthOutline> depthOutlines =
            new java.util.WeakHashMap<>();
    static final java.util.WeakHashMap<View, DepthGlassView> depthGlasses =
            new java.util.WeakHashMap<>();
    /** 下层（一级）页面渐进模糊覆盖层（每个 underlay 一份：一次性快照 + 固定模糊半径，只调 alpha）。 */
    static final java.util.WeakHashMap<View, UnderlayBlurView> underlayBlurs =
            new java.util.WeakHashMap<>();
    /** 一级页面「前景快照」(v1.3.23)：onPause 时窗口仍在前台先抓一次带毛玻璃的画面，过渡时直接复用。 */
    static java.lang.ref.WeakReference<View> preSnapView;
    static android.graphics.Bitmap preSnapBuf;
    static int preSnapSrcW, preSnapSrcH;
    static boolean preSnapPending;
    static long preSnapAt;
    static java.lang.ref.WeakReference<UnderlayBlurView> preSnapWaiter;
    /** 圆角随进度变化的面板 outline（半径由 applyDepth 写入）。 */
    static final class DepthOutline extends android.view.ViewOutlineProvider {
        final float[] radius = new float[1];
        @Override public void getOutline(View v, android.graphics.Outline o) {
            int w = v.getWidth(), h = v.getHeight();
            if (w <= 0 || h <= 0) { o.setEmpty(); return; }
            float r = Math.max(0f, Math.min(radius[0], Math.min(w, h) / 2f));
            o.setRoundRect(0, 0, w, h, r);
        }
    }
    /**
     * 上层页面动画期间的“毛玻璃背景”（类似弹窗组件）：
     * 采样下一级页面画成低分辨率快照，再以 RenderEffect 做高斯模糊，
     * 并按屏幕坐标对齐绘制（不随页面位移而错位）。
     */
    @SuppressLint("ViewConstructor")
    static final class DepthGlassView extends View {
        final android.graphics.Bitmap buf;
        final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        final android.graphics.Rect dst = new android.graphics.Rect();
        DepthGlassView(final android.content.Context c, final View source) {
            super(c);
            int w = source.getWidth(), h = source.getHeight();
            if (w <= 0 || h <= 0) {
                w = getResources().getDisplayMetrics().widthPixels;
                h = getResources().getDisplayMetrics().heightPixels;
            }
            final int sc = 4;
            int bw = Math.max(1, w / sc), bh = Math.max(1, h / sc);
            buf = android.graphics.Bitmap.createBitmap(
                    bw, bh, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cc = new android.graphics.Canvas(buf);
            cc.scale(1f / sc, 1f / sc);
            try { source.draw(cc); } catch (Throwable ignored) {}
            cc.setBitmap(null);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                float r = SoftUi.dp(c, DEPTH_GLASS_BLUR_DP);
                try {
                    setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                            r, r, android.graphics.Shader.TileMode.CLAMP));
                } catch (Throwable ignored) {}
            }
        }
        void dispose() {
            try {
                if (buf != null && !buf.isRecycled()) buf.recycle();
            } catch (Throwable ignored) {}
        }
        @Override protected void onDraw(android.graphics.Canvas cv) {
            if (buf == null || buf.isRecycled()) return;
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float tx = 0f, ty = 0f;
            android.view.ViewParent vp = getParent();
            if (vp instanceof View) {
                tx = ((View) vp).getTranslationX();
                ty = ((View) vp).getTranslationY();
            }
            cv.save();
            cv.translate(-tx, -ty);
            dst.set(0, 0, w, h);
            cv.drawBitmap(buf, null, dst, paint);
            cv.restore();
            if ((SoftUi.GLASS_TINT >>> 24) != 0) cv.drawColor(SoftUi.GLASS_TINT);
        }
    }
    /**
     * 下层（一级）页面「随覆盖度渐强 / 渐弱」的高斯模糊覆盖层：
     * 硬件快照（PixelCopy 抓取一级页面窗口画面，保留其自身 GlassView 的 RenderEffect 毛玻璃）
     * + 预置的多级固定模糊半径层；动画期间只在相邻两级之间做不透明混合
     * （底层始终不透明，不是“半透明模糊图”），不逐帧改动模糊核，因此不会像素颤抖，
     * 也不会用软件重绘快照把一级页面自己的毛玻璃“洗掉”。
     */
    @SuppressLint("ViewConstructor")
    static final class UnderlayBlurView extends android.widget.FrameLayout {
        static final int LEVELS = 8;
        final java.lang.ref.WeakReference<View> srcRef;
        final android.graphics.Bitmap buf;
        final int srcW, srcH;
        final BlurLayer base, top;
        /** 快照是否已就绪（未就绪前覆盖层不可见，让一级页面保持原样）。 */
        final boolean[] ready = new boolean[1];
        boolean disposed;
        int baseLevel = -1, topLevel = -1;
        int dimAlpha = 0;
        UnderlayBlurView(final android.content.Context c, final View source) {
            super(c);
            srcRef = new java.lang.ref.WeakReference<>(source);
            int w = source.getWidth(), h = source.getHeight();
            if (w <= 0 || h <= 0) {
                w = getResources().getDisplayMetrics().widthPixels;
                h = getResources().getDisplayMetrics().heightPixels;
            }
            srcW = w;
            srcH = h;
            final int sc = 2;
            int bw = Math.max(1, w / sc), bh = Math.max(1, h / sc);
            buf = android.graphics.Bitmap.createBitmap(
                    bw, bh, android.graphics.Bitmap.Config.ARGB_8888);
            setClickable(false);
            setFocusable(false);
            // 快照完成前不可见：避免覆盖层（含压暗）被 PixelCopy 拍进快照，也避免闪一下
            setVisibility(INVISIBLE);
            base = new BlurLayer(c, this, buf, srcW, srcH, ready);
            top = new BlurLayer(c, this, buf, srcW, srcH, ready);
            addView(base, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            addView(top, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            base.setAlpha(1f);
            top.setAlpha(0f);
            // 优先用 onPause 时（还处前台）预抓的带毛玻璃快照；没抓到就等它（过渡比快照先开始的竞态），
            // 都没有才退回现抓（后台窗口 PixelCopy / 软件绘制）。
            if (fillFromPreSnapshot()) return;
            if (preSnapPending
                    && android.os.SystemClock.uptimeMillis() - preSnapAt < 500L) {
                preSnapWaiter = new java.lang.ref.WeakReference<>(this);
                return;
            }
            captureHardware(source, c, bw, bh);
        }
        /** 用 onPause 预抓的前景快照（含 GlassView 毛玻璃）填充 buf。 */
        boolean fillFromPreSnapshot() {
            final View src = srcRef.get();
            if (src == null || preSnapBuf == null || preSnapBuf.isRecycled()) return false;
            if (preSnapView == null || preSnapView.get() != src) return false;
            if (preSnapSrcW != srcW || preSnapSrcH != srcH) return false;
            try {
                android.graphics.Canvas cc = new android.graphics.Canvas(buf);
                cc.drawBitmap(preSnapBuf, null,
                        new android.graphics.Rect(0, 0, buf.getWidth(), buf.getHeight()),
                        new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
                cc.setBitmap(null);
            } catch (Throwable ignored) {
                return false;
            }
            markReady();
            return true;
        }
        /** onPause 预抓完成时回调（过渡已建好覆盖层在等快照的竞态）。 */
        void onPreSnapshotReady(final boolean ok) {
            if (disposed) return;
            if (ok && fillFromPreSnapshot()) return;
            View src = srcRef.get();
            if (src != null) captureHardware(src, getContext(), buf.getWidth(), buf.getHeight());
        }
        /** 用 PixelCopy 抓一级页面窗口（GPU 合成结果，含其 GlassView 毛玻璃），失败再退回软件绘制。 */
        void captureHardware(final View source, final android.content.Context c,
                                     final int bw, final int bh) {
            if (android.os.Build.VERSION.SDK_INT < 31) { captureSoftware(source, bw, bh); return; }
            android.view.Window win = null;
            try {
                android.app.Activity act = SoftUi.findActivity(source.getContext());
                if (act != null) win = act.getWindow();
            } catch (Throwable ignored) {}
            if (win == null) { captureSoftware(source, bw, bh); return; }
            try {
                // PixelCopy 的位图尺寸必须和窗口一致：按窗口根视图尺寸创建，再按 source 在窗口里的位置裁剪缩放
                final View decor = win.getDecorView();
                final int ww = Math.max(1, decor == null ? srcW : decor.getWidth());
                final int wh = Math.max(1, decor == null ? srcH : decor.getHeight());
                final android.graphics.Bitmap full = android.graphics.Bitmap.createBitmap(
                        ww, wh, android.graphics.Bitmap.Config.ARGB_8888);
                final int[] loc = new int[2];
                try { source.getLocationInWindow(loc); } catch (Throwable ignored) {}
                android.view.PixelCopy.request(win, full,
                        result -> onCaptured(full, result == android.view.PixelCopy.SUCCESS,
                                source, bw, bh, loc),
                        new android.os.Handler(android.os.Looper.getMainLooper()));
            } catch (Throwable t) {
                captureSoftware(source, bw, bh);
            }
        }
        void onCaptured(final android.graphics.Bitmap full, final boolean ok,
                                final View source, final int bw, final int bh,
                                final int[] loc) {
            try {
                if (disposed) return;
                if (ok) {
                    // full 是整窗截图：把 source 所在区域（窗口坐标）映射到 1/2 分辨率的 buf
                    int l = Math.max(0, loc[0]), t = Math.max(0, loc[1]);
                    int r = Math.min(full.getWidth(), l + srcW);
                    int b = Math.min(full.getHeight(), t + srcH);
                    if (r - l <= 0 || b - t <= 0) {
                        l = 0; t = 0; r = full.getWidth(); b = full.getHeight();
                    }
                    android.graphics.Canvas cc = new android.graphics.Canvas(buf);
                    android.graphics.Paint pt = new android.graphics.Paint(
                            android.graphics.Paint.FILTER_BITMAP_FLAG);
                    cc.drawBitmap(full,
                            new android.graphics.Rect(l, t, r, b),
                            new android.graphics.Rect(0, 0, buf.getWidth(), buf.getHeight()), pt);
                    cc.setBitmap(null);
                    markReady();
                } else {
                    captureSoftware(source, bw, bh);
                }
            } catch (Throwable ignored) {
                captureSoftware(source, bw, bh);
            } finally {
                try { full.recycle(); } catch (Throwable ignored) {}
            }
        }
        void captureSoftware(final View source, final int bw, final int bh) {
            if (disposed) return;
            try {
                android.graphics.Canvas cc = new android.graphics.Canvas(buf);
                cc.scale((float) bw / Math.max(1, srcW), (float) bh / Math.max(1, srcH));
                source.draw(cc);
                cc.setBitmap(null);
            } catch (Throwable ignored) {}
            markReady();
        }
        void markReady() {
            if (disposed) return;
            ready[0] = true;
            setVisibility(VISIBLE);
            base.invalidate();
            top.invalidate();
        }
        boolean isFor(View src) { return srcRef.get() == src; }
        /** 覆盖度 0~1：0 = 完全清晰，1 = 最大模糊；整体始终不透明，只改变真实模糊级别。 */
        void setCover(float cover) {
            float q = Math.max(0f, Math.min(1f, cover));
            float t = q * LEVELS;
            int i = Math.min(LEVELS - 1, (int) Math.floor(t));
            float frac = Math.max(0f, Math.min(1f, t - i));
            if (i != baseLevel) {
                baseLevel = i;
                base.setBlurLevel(i);
            }
            if (i + 1 != topLevel) {
                topLevel = i + 1;
                top.setBlurLevel(topLevel);
            }
            if (base.getAlpha() != 1f) base.setAlpha(1f);
            if (Math.abs(top.getAlpha() - frac) > 0.001f) top.setAlpha(frac);
            int d = Math.round(UNDERLAY_DIM * 255f * q);
            if (d != dimAlpha) { dimAlpha = d; invalidate(); }
        }
        @Override protected void dispatchDraw(android.graphics.Canvas cv) {
            super.dispatchDraw(cv);
            if (dimAlpha > 0) cv.drawColor(dimAlpha << 24);
        }
        void dispose() {
            disposed = true;
            try {
                if (buf != null && !buf.isRecycled()) buf.recycle();
            } catch (Throwable ignored) {}
        }
        /** 单级固定模糊半径的快照绘制层：模糊核只设置一次，不做半径动画。 */
        @SuppressLint("ViewConstructor")
        static final class BlurLayer extends View {
            final android.graphics.Bitmap buf;
            final android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            final android.graphics.Rect dst = new android.graphics.Rect();
            final int[] locA = new int[2], locB = new int[2];
            final int srcW, srcH;
            final java.lang.ref.WeakReference<View> srcRef;
            final boolean[] ready;
            final float blurMaxPx;
            int level = -1;
            BlurLayer(android.content.Context c, UnderlayBlurView owner,
                      android.graphics.Bitmap buf, int srcW, int srcH, boolean[] ready) {
                super(c);
                this.buf = buf;
                this.srcW = srcW;
                this.srcH = srcH;
                this.srcRef = owner.srcRef;
                this.ready = ready;
                this.blurMaxPx = SoftUi.dp(c, UNDERLAY_BLUR_DP);
                setWillNotDraw(false);
                setClickable(false);
                setFocusable(false);
            }
            void setBlurLevel(int lv) {
                if (lv == level) return;
                level = lv;
                if (android.os.Build.VERSION.SDK_INT < 31) return;
                try {
                    if (lv <= 0) {
                        setRenderEffect(null);
                    } else {
                        float r = blurMaxPx * lv / LEVELS;
                        setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                                r, r, android.graphics.Shader.TileMode.CLAMP));
                    }
                } catch (Throwable ignored) {}
            }
            @Override protected void onDraw(android.graphics.Canvas cv) {
                if (!ready[0] || buf == null || buf.isRecycled()) return;
                View src = srcRef.get();
                if (src == null) return;
                src.getLocationInWindow(locA);
                getLocationInWindow(locB);
                int tx = locA[0] - locB[0], ty = locA[1] - locB[1];
                dst.set(tx, ty, tx + srcW, ty + srcH);
                cv.drawBitmap(buf, null, dst, paint);
            }
        }
    }
    /** 屏幕物理圆角半径（px）；API 31+ 从 WindowInsets 读取，低版本回退 24dp。 */
    static float screenCornerRadius(final View v) {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                android.view.WindowInsets wi = v.getRootWindowInsets();
                if (wi != null) {
                    android.view.RoundedCorner rc = wi.getRoundedCorner(
                            android.view.RoundedCorner.POSITION_TOP_LEFT);
                    if (rc != null) return Math.max(0f, rc.getRadius());
                }
            } catch (Throwable ignored) {}
        }
        return SoftUi.dp(v.getContext(), 24f);
    }
    /**
     * 登记位于上层二级页面下方的页面（如首页根视图），
     * 作为动画期间毛玻璃背景（类似弹窗玻璃）的采样源；底层页面不再缩放，仅在动画期间压暗。
     * 通常在底层 Activity 的 onResume 调用（同时复位它的变换）；传 null 清除登记。
     */
    public static void setUnderlay(final View v) {
        java.lang.ref.WeakReference<View> prev = underlayRef;
        View oldView = (prev == null) ? null : prev.get();
        if (oldView != null && oldView != v) resetUnderlay(oldView);
        if (v == null) {
            underlayRef = null;
            return;
        }
        underlayRef = new java.lang.ref.WeakReference<>(v);
        resetUnderlay(v);
    }
    static void resetUnderlay(final View v) {
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setTranslationX(0f);
        clearDepthEffect(v);
        if (underlayBlurs.containsKey(v)) {
            // 覆盖层还在（一级页面仍被遮住）时先刷新玻璃层，再移除覆盖层
            try { GlassSync.refresh(); } catch (Throwable ignored) {}
        }
        clearUnderlayBlur(v);
        DepthOutline out = depthOutlines.get(v);
        if (out != null) out.radius[0] = 0f;
        if (v.getClipToOutline()) v.setClipToOutline(false);
    }
    static void clearDepthEffect(final View v) {
        if (v == null || android.os.Build.VERSION.SDK_INT < 31) return;
        try { v.setRenderEffect(null); } catch (Throwable ignored) {}
    }
    static boolean activityFinishing(final View v) {
        try {
            android.app.Activity a = SoftUi.findActivity(v.getContext());
            return a != null && (a.isFinishing() || a.isDestroyed());
        } catch (Throwable ignored) {
            return false;
        }
    }
    static void clearUnderlayBlur(final View u) {
        if (u == null) return;
        UnderlayBlurView b = underlayBlurs.remove(u);
        if (b != null) {
            android.view.ViewParent p = b.getParent();
            if (p instanceof ViewGroup) {
                try { ((ViewGroup) p).removeView(b); } catch (Throwable ignored) {}
            }
            b.dispose();
        }
        // 兜底：同源的残留覆盖层（异常中断时 map 里可能没有记录）也一并移除，避免盖住一级页面
        android.view.ViewParent up = u.getParent();
        if (up instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) up;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View ch = g.getChildAt(i);
                if (ch instanceof UnderlayBlurView && ((UnderlayBlurView) ch).isFor(u)) {
                    try { g.removeViewAt(i); } catch (Throwable ignored) {}
                    ((UnderlayBlurView) ch).dispose();
                }
            }
        }
    }
    /** Activity 销毁时清理属于它的景深动画与下层模糊覆盖层（防止残留覆盖一级页面）。 */
    static void onActivityDestroyed(final android.app.Activity a) {
        try { GlassSync.unhookIfDetached(); } catch (Throwable ignored) {}
        try {
            java.util.ArrayList<View> dead = new java.util.ArrayList<>();
            for (View v : depthAnims.keySet()) {
                if (v != null && SoftUi.findActivity(v.getContext()) == a) dead.add(v);
            }
            for (View v : dead) cancelDepth(v);
        } catch (Throwable ignored) {}
        try {
            java.util.ArrayList<View> held = new java.util.ArrayList<>(backHolds);
            for (View v : held) {
                if (SoftUi.findActivity(v.getContext()) == a) releaseBack(v);
            }
        } catch (Throwable ignored) {}
        try {
            java.util.ArrayList<View> keys = new java.util.ArrayList<>(underlayBlurs.keySet());
            for (View u : keys) {
                UnderlayBlurView b = underlayBlurs.get(u);
                if (b == null) continue;
                boolean fromThis = SoftUi.findActivity(b.getContext()) == a;
                boolean srcDead = u == null || !u.isAttachedToWindow();
                if (fromThis || srcDead) clearUnderlayBlur(u);
            }
        } catch (Throwable ignored) {}
    }
    /**
     * 一级页面 onPause（窗口仍在前台、画面完整）时预抓一张带毛玻璃的窗口快照。
     * 退到后台后再 PixelCopy 抓不到带 RenderEffect 的画面，只能退回软件绘制（会把毛玻璃洗掉）。
     */
    static void onActivityPaused(final android.app.Activity a) {
        try {
            if (a == null || android.os.Build.VERSION.SDK_INT < 31) return;
            final View u = underlay();
            if (u == null) return;
            if (SoftUi.findActivity(u.getContext()) != a) return;
            android.view.Window win = a.getWindow();
            if (win == null) return;
            final View decor = win.getDecorView();
            final int ww = decor == null ? 0 : decor.getWidth();
            final int wh = decor == null ? 0 : decor.getHeight();
            if (ww <= 0 || wh <= 0) return;
            final android.graphics.Bitmap full = android.graphics.Bitmap.createBitmap(
                    ww, wh, android.graphics.Bitmap.Config.ARGB_8888);
            final int[] loc = new int[2];
            try { u.getLocationInWindow(loc); } catch (Throwable ignored) {}
            preSnapPending = true;
            preSnapAt = android.os.SystemClock.uptimeMillis();
            android.view.PixelCopy.request(win, full,
                    result -> onPreSnapshot(u, full,
                            result == android.view.PixelCopy.SUCCESS, loc),
                    new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (Throwable ignored) {
            preSnapPending = false;
        }
    }
    static void onPreSnapshot(final View u, final android.graphics.Bitmap full,
                                      final boolean ok, final int[] loc) {
        preSnapPending = false;
        android.graphics.Bitmap out = null;
        try {
            if (ok) {
                int w = u.getWidth(), h = u.getHeight();
                if (w > 0 && h > 0) {
                    int bw = Math.max(1, w / 2), bh = Math.max(1, h / 2);
                    out = android.graphics.Bitmap.createBitmap(
                            bw, bh, android.graphics.Bitmap.Config.ARGB_8888);
                    int l = Math.max(0, loc[0]), t = Math.max(0, loc[1]);
                    int r = Math.min(full.getWidth(), l + w);
                    int b2 = Math.min(full.getHeight(), t + h);
                    if (r - l <= 0 || b2 - t <= 0) {
                        l = 0; t = 0; r = full.getWidth(); b2 = full.getHeight();
                    }
                    android.graphics.Canvas cc = new android.graphics.Canvas(out);
                    cc.drawBitmap(full,
                            new android.graphics.Rect(l, t, r, b2),
                            new android.graphics.Rect(0, 0, bw, bh),
                            new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
                    cc.setBitmap(null);
                    preSnapSrcW = w;
                    preSnapSrcH = h;
                }
            }
        } catch (Throwable ignored) {
            out = null;
        } finally {
            try { full.recycle(); } catch (Throwable ignored) {}
            if (out != null) {
                android.graphics.Bitmap old = preSnapBuf;
                preSnapBuf = out;
                preSnapView = new java.lang.ref.WeakReference<>(u);
                if (old != null && old != out && !old.isRecycled()) {
                    try { old.recycle(); } catch (Throwable ignored) {}
                }
            }
        }
        UnderlayBlurView waiter = preSnapWaiter == null ? null : preSnapWaiter.get();
        preSnapWaiter = null;
        if (waiter != null && waiter.isFor(u)) {
            try { waiter.onPreSnapshotReady(out != null); } catch (Throwable ignored) {}
        }
    }
    static View underlay() {
        java.lang.ref.WeakReference<View> r = underlayRef;
        View v = (r == null) ? null : r.get();
        if (v == null) return null;
        if (!v.isAttachedToWindow() || v.getWindowToken() == null) return null;
        return v;
    }
    /**
     * 按滑动进度 p 设置景深：p = 0 表示上层页面完全覆盖，p = 1 表示上层页面已滑到右侧之外。
     * 上层页面：满高水平滑动（不缩放），动画期间在内容下方叠一层采样下层页面的毛玻璃背景，
     * 随进度淡出为实心背景；圆角取屏幕物理圆角，并靠 elevation 投影在下层页面上体现景深。
     * 下层（一级）页面：保持满屏不缩放，按进度压暗（1 - q）以体现景深，随上层滑出恢复亮度。
     */
    static void applyDepth(final View page, final float p) {
        float q = Math.max(0f, Math.min(1f, p));
        if (page == null) return;
        final android.content.Context c = page.getContext();
        page.setTranslationX(animWidth(page) * q);
        page.setAlpha(1f);
        DepthOutline out = depthOutlines.get(page);
        if (out == null) {
            out = new DepthOutline();
            depthOutlines.put(page, out);
            page.setOutlineProvider(out);
        }
        out.radius[0] = screenCornerRadius(page);
        boolean clip = q > 0.001f;
        if (page.getClipToOutline() != clip) page.setClipToOutline(clip);
        if (clip) page.invalidateOutline();
        float elev = SoftUi.dp(c, DEPTH_ELEVATION_DP) * q;
        if (page.getElevation() != elev) page.setElevation(elev);
        // 毛玻璃面板背景：仅动画过程中存在，停稳后移除
        DepthGlassView glass = depthGlasses.get(page);
        if (q > 0.001f) {
            if (glass == null && android.os.Build.VERSION.SDK_INT >= 31
                    && page instanceof ViewGroup) {
                View u = underlay();
                if (u != null) {
                    try {
                        glass = new DepthGlassView(c, u);
                        ViewGroup vg = (ViewGroup) page;
                        ViewGroup.LayoutParams glp =
                                (vg instanceof android.widget.FrameLayout)
                                ? new android.widget.FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT)
                                : new ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT);
                        vg.addView(glass, 0, glp);
                        depthGlasses.put(page, glass);
                    } catch (Throwable t) {
                        glass = null;
                    }
                }
            }
            if (glass != null) {
                glass.setAlpha(q);
                glass.invalidate();
            }
        } else if (glass != null) {
            depthGlasses.remove(page);
            android.view.ViewParent gp = glass.getParent();
            if (gp instanceof ViewGroup) ((ViewGroup) gp).removeView(glass);
            glass.dispose();
        }
        // 下层（一级）页面：模糊随「上层覆盖度」（1 - q）渐强 / 渐弱 —— 二级界面入场覆盖时渐强、
        // 退场 / 预测返回滑出时渐弱；压暗也并入同一层。用一次性快照 + 固定模糊半径的覆盖层、
        // 只改 alpha：逐帧改 RenderEffect 模糊半径会让模糊核量化跳变（像素颤抖）
        View u = underlay();
        if (u != null && u != page && android.os.Build.VERSION.SDK_INT >= 31) {
            float cover = 1f - q;
            try {
                // 页面已脱离窗口 / Activity 正在结束：只清理覆盖层，绝不重新挂上，
                // 否则残留的覆盖层会盖住一级页面，让它看起来“毛玻璃 / 刷新不恢复”。
                if (cover <= 0.001f || !page.isAttachedToWindow() || activityFinishing(page)) {
                    if (cover <= 0.001f && underlayBlurs.containsKey(u)) {
                        // 覆盖层还在（一级页面仍被不透明快照盖着）时先让玻璃层重新对齐采样偏移并重录
                        // 显示列表，再移除覆盖层：同一帧内完成，不闪烁，返回后毛玻璃立即恢复。
                        try { GlassSync.refresh(); } catch (Throwable ignored) {}
                    }
                    clearUnderlayBlur(u);
                } else {
                    UnderlayBlurView bv = underlayBlurs.get(u);
                    if (bv == null) {
                        android.view.ViewParent up = u.getParent();
                        if (up instanceof android.widget.FrameLayout && u.isAttachedToWindow()) {
                            try {
                                bv = new UnderlayBlurView(u.getContext(), u);
                                ((ViewGroup) up).addView(bv,
                                        new ViewGroup.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT));
                                underlayBlurs.put(u, bv);
                            } catch (Throwable ignored) {
                                bv = null;
                            }
                        }
                    }
                    if (bv != null) bv.setCover(cover);
                }
            } catch (Throwable ignored) {}
        }
    }
    static void cancelDepth(final View page) {
        if (page == null) return;
        depthTokens.remove(page);
        page.animate().cancel();
        android.animation.ValueAnimator a = depthAnims.remove(page);
        if (a != null) a.cancel();
    }
    /** 统一用 ValueAnimator 驱动进度 p，同步上层页面与下层页面的景深变换。 */
    static void animateDepth(final View page, final float fromP, final float toP,
                                     final long dur,
                                     final android.view.animation.Interpolator ip,
                                     final Runnable end) {
        cancelDepth(page);
        if (page == null) {
            if (end != null) end.run();
            return;
        }
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(fromP, toP);
        a.setDuration(Math.max(1L, dur));
        if (ip != null) a.setInterpolator(ip);
        final boolean[] cancelled = {false};
        a.addUpdateListener(an -> applyDepth(page, (Float) an.getAnimatedValue()));
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(android.animation.Animator an) {
                cancelled[0] = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator an) {
                depthAnims.remove(page);
                if (!cancelled[0] && end != null) end.run();
            }
        });
        depthAnims.put(page, a);
        a.start();
    }
    /**
     * 二级页面进入动画：从右侧滑入并带景深（上层页面满高滑动，动画期间叠采样下层的毛玻璃面板，
     * 圆角取屏幕圆角 + 投影阴影，下层页面压暗），与返回滑出方向对称（从哪里来回哪里去）。
     * 可打断：若页面正处于滑出 / 滑入中途，则从当前进度继续补完进入动画。
     */
    public static void slideIn(final View page) {
        if (page == null) return;
        cancelDepth(page);
        releaseBack(page);
        page.setAlpha(1f);
        page.setScaleX(1f);
        page.setScaleY(1f);
        final int w = animWidth(page);
        float cur = Math.max(0f, Math.min(1f, page.getTranslationX() / w));
        if (cur <= 0.001f) cur = 1f; // 静止 / 新页面：从屏幕右侧入场
        final float from = cur;
        final long dur = Math.max(120L, Math.round(280f * from));
        final Object token = new Object();
        depthTokens.put(page, token);
        applyDepth(page, from);
        page.post(() -> {
            if (depthTokens.get(page) == token) {
                animateDepth(page, from, 0f, dur, slideEaseOut(), null);
            }
        });
    }
    /** 二级页面退出动画：向右滑出并带景深，动画结束后执行 end。 */
    public static void slideOut(final View page, final Runnable end) {
        if (page == null) {
            if (end != null) end.run();
            return;
        }
        releaseBack(page);
        final int w = animWidth(page);
        float cur = Math.max(0f, Math.min(1f, page.getTranslationX() / w));
        animateDepth(page, cur, 1f,
                Math.max(120L, Math.round(240f * (1f - cur))),
                slideEaseIn(), end);
    }
    /**
     * 默认预测返回过渡：左边缘手势 1:1 跟手向右滑，右边缘手势按 smoothstep 缓动向右滑；
     * 可打断：手势开始时从页面当前进度继续（不跳回起点），取消时平滑回位，
     * 完成时补完剩余滑出动画后再触发返回回调（不是瞬间消失）。
     */
    static SoftUi.BackAnim viewBackAnim(final View v) {
        return new SoftUi.BackAnim() {
            /** BackEvent.EDGE_LEFT=0，EDGE_RIGHT=1。 */
            int edge = 0;
            float touchX = -1f;
            /** 手势开始时的页面进度（可打断：从当前停顿处继续）。 */
            float startP = 0f;
            @Override public void onBackStarted(int swipeEdge) {
                edge = swipeEdge;
                onBackStarted();
            }
            @Override public void onBackProgressed(float progress, int swipeEdge) {
                edge = swipeEdge;
                onBackProgressed(progress);
            }
            @Override public void onBackProgressed(float progress, int swipeEdge, float tx) {
                edge = swipeEdge;
                touchX = tx;
                onBackProgressed(progress);
            }
            @Override public void onBackStarted() {
                cancelDepth(v);
                v.setAlpha(1f);
                startP = Math.max(0f, Math.min(1f, v.getTranslationX() / animWidth(v)));
                holdBack(v);
                applyDepth(v, startP);
            }
            @Override public void onBackProgressed(float progress) {
                float p = Math.max(0f, Math.min(1f, progress));
                int w = animWidth(v);
                float target;
                if (edge == 0 && touchX >= 0f) {
                    // 左边缘手势：页面 1:1 跟随手指（位移以手势开始点为基准）
                    target = Math.max(0f, Math.min(w, startP * w + touchX));
                } else {
                    // 右边缘手势或触摸坐标不可用：smoothstep 缓动
                    float e = p * p * (3f - 2f * p);
                    target = w * (startP + (1f - startP) * e);
                }
                applyDepth(v, target / w);
            }
            @Override public void onBackCancelled() {
                float cur = Math.max(0f, Math.min(1f, v.getTranslationX() / animWidth(v)));
                animateDepth(v, cur, 0f, 220, slideEaseOut(), () -> releaseBack(v));
            }
            @Override public void onBackInvoked() {
                // 旧入口：没有回调可延迟，直接走默认完成动画（无后续动作）
                finishSlide(null);
            }
            @Override public void onBackInvoked(final Runnable invoke) {
                finishSlide(invoke);
            }
            void finishSlide(final Runnable invoke) {
                final int w = animWidth(v);
                float cur = Math.max(0f, Math.min(w, v.getTranslationX())) / w;
                long dur = Math.max(120L, Math.round(220f * (1f - cur)));
                animateDepth(v, cur, 1f, dur, slideEaseIn(), () -> {
                    if (invoke != null) invoke.run();
                    v.post(() -> {
                        android.app.Activity a = SoftUi.findActivity(v.getContext());
                        if (a != null && (a.isFinishing() || a.isDestroyed())) { releaseBack(v); return; }
                        if (!v.isAttachedToWindow()) { releaseBack(v); return; }
                        float p = Math.max(0f, Math.min(1f, v.getTranslationX() / animWidth(v)));
                        animateDepth(v, p, 0f, 200, slideEaseOut(), () -> releaseBack(v));
                    });
                });
            }
        };
    }
}
