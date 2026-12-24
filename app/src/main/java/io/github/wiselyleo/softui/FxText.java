/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.wiselyleo.softui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

/**
 * 文字效果控件：彩色文字 / 毛玻璃文字 / 彩色毛玻璃文字。
 *
 * <p>三种样式都只作用于「字形本身」（无胶囊底、无外层背景、无描边）。</p>
 * <ul>
 *   <li>{@link #STYLE_COLOR}：横向多色不透明渐变文字；</li>
 *   <li>{@link #STYLE_GLASS}：毛玻璃文字 —— <b>字形本身就是一块能透过底部画面的高斯模糊背景板</b>：
 *       字形轮廓保持清晰，字形内部填充的是「字形背后背景的高斯模糊采样」
 *       （背景默认取本窗口壁纸底图、可用 {@link #setBackdropSource(Bitmap, View)} 改为本地底图；
 *       取字形所在区域，按 {@link #setBlurRadius(float)} 的半径高斯模糊），
 *       再铺奶白底 + 玻璃高光提亮（深色 / 花底图上字形依然清晰可读）；叠在壁纸或彩色背景上时，
 *       透出字形的位置能看到模糊底色；</li>
 *   <li>{@link #STYLE_COLOR_GLASS}：彩色毛玻璃文字 —— 同上，字形内的模糊背景带彩色玻璃着色。</li>
 * </ul>
 *
 * <p>字形不再使用 {@code BlurMaskFilter}（笔画不会被模糊、也不需要软件绘制层）。
 * 除本窗口壁纸底图外，还可用 {@link #setBackdropSource(Bitmap, View)} 指定本地背景底图与承载视图；
 * 没有可采样背景（未设置壁纸底图 / 本窗口无壁纸锚点）或模糊半径传 0 时，
 * 毛玻璃两种样式退回不透明渐变色字形，保证文字始终可见。</p>
 *
 * <p>与其他毛玻璃控件一致，{@link GlassSync} 在滚动 / 刷新时按字形当前位置实时重采样；
 * 模糊半径大于 50dp 时重采样按 {@link GlassRate} 随半径增大逐步降帧
 * （最低 30fps；预测返回跟手动画期间不限帧）。</p>
 *
 * <p>创建后可用 {@link #setText(CharSequence)}（继承） / {@link #setTextSize(float)}（继承） /
 * {@link #setColors(int...)} 更新；{@link #getTextView()} 取回自身做进一步定制。</p>
 */
public class FxText extends TextView {
    /** 彩色文字（字形横向多色渐变，不透明）。 */
    public static final int STYLE_COLOR = 1;
    /** 毛玻璃文字（字形清晰，字形内部是透出底部画面的高斯模糊背景）。 */
    public static final int STYLE_GLASS = 2;
    /** 彩色毛玻璃文字（字形清晰，字形内部是带彩色着色的高斯模糊背景）。 */
    public static final int STYLE_COLOR_GLASS = 3;
    private static final int[] COLOR_COLORS = {
            0xFFFF375F, 0xFFFF9F0A, 0xFF34C759, 0xFF00C7BE, 0xFF007AFF, 0xFFAF52DE
    };
    /** 毛玻璃文字默认字形色：不透明竖向玻璃光泽（无背景可采样时的回退字形）。 */
    private static final int[] GLASS_COLORS = {
            0xFFFFFFFF, 0xFFEFF2F6, 0xFFDCE2E9, 0xFFFFFFFF
    };
    private static final float[] GLASS_POSITIONS = {0f, 0.42f, 0.74f, 1f};
    /** 彩色毛玻璃文字默认字形色（不透明彩色，无背景可采样时的回退字形）。 */
    private static final int[] COLOR_GLASS_COLORS = {
            0xFFFF5F7E, 0xFFFFA53D, 0xFF43CC6B, 0xFF2ED3CB, 0xFF3C9BFF, 0xFFB06BFF
    };
    private static final float DEFAULT_TEXT_SIZE_SP = 22f;
    private static final float SHADOW_RADIUS_DP = 4f;
    private static final float SHADOW_DY_DP = 1.2f;
    private static final int SHADOW_COLOR = 0x99000000;
    /** 字形内采样先铺的一层奶白底（提亮保证可读性：深色 / 花底图上也能看清字形）。 */
    private static final float MILK_ALPHA = 0.34f;
    /** 叠在字形内模糊背景上的玻璃高光强度（毛玻璃样式）。 */
    private static final float FROST_ALPHA = 0.45f;
    /** 叠在字形内模糊背景上的彩色着色强度（彩色毛玻璃样式）。 */
    private static final float COLOR_TINT_ALPHA = 0.55f;
    /** 字形内模糊背景的模糊半径（dp，默认 8dp）。 */
    public static final float DEFAULT_BLUR_DP = 8f;
    private final int style;
    private final boolean colorStyle;
    private final boolean glassStyle;
    private int[] colors;
    private float[] positions;
    private float blurDp = DEFAULT_BLUR_DP;
    private int colorsVersion;
    /** 空白彩色文字（默认样式，便于在代码 / 布局工具里先构造再设置）。 */
    public FxText(Context c) {
        this(c, "", STYLE_COLOR);
    }
    public FxText(Context c, String text, int style) {
        this(c, text, style, DEFAULT_TEXT_SIZE_SP);
    }
    public FxText(Context c, String text, int style, float sp) {
        this(c, text, style, sp, (int[]) null);
    }
    public FxText(Context c, String text, int style, float sp, int... colors) {
        super(c);
        this.style = style;
        this.colorStyle = (style == STYLE_COLOR || style == STYLE_COLOR_GLASS);
        this.glassStyle = (style == STYLE_GLASS || style == STYLE_COLOR_GLASS);
        setText(text == null ? "" : text);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp > 0f ? sp : DEFAULT_TEXT_SIZE_SP);
        setTypeface(Typeface.DEFAULT_BOLD);
        setIncludeFontPadding(false);
        if (colors != null && colors.length >= 2) {
            this.colors = colors.clone();
            this.positions = null;
        } else {
            this.colors = defaultColors(style);
            this.positions = (style == STYLE_GLASS) ? GLASS_POSITIONS : null;
        }
        if (glassStyle) applyGlyphEffects(getResources().getDisplayMetrics().density);
    }
    private static int[] defaultColors(int style) {
        if (style == STYLE_GLASS) return GLASS_COLORS.clone();
        if (style == STYLE_COLOR_GLASS) return COLOR_GLASS_COLORS.clone();
        return COLOR_COLORS.clone();
    }
    /** 毛玻璃字形效果：只保留轻阴影（字形本身不模糊，不再使用 BlurMaskFilter / 软件层）。 */
    private void applyGlyphEffects(float density) {
        final Paint p = getPaint();
        if (!glassStyle) return;
        p.setShadowLayer(SHADOW_RADIUS_DP * density, 0f, SHADOW_DY_DP * density, SHADOW_COLOR);
    }
    /**
     * 设置字形内高斯模糊背景的模糊半径（dp，默认 {@link #DEFAULT_BLUR_DP}）。
     * 传 0 关闭背景采样（退回不透明渐变色字形）；大于 50dp 时重采样按 {@link GlassRate} 逐步降帧。
     */
    public FxText setBlurRadius(float dp) {
        blurDp = Math.max(0f, dp);
        lastSampleAt = -1L;
        if (trailingSample) {
            trailingSample = false;
            removeCallbacks(trailingSampleRun);
        }
        invalidate();
        return this;
    }
    /** 当前字形内高斯模糊背景的模糊半径（dp）。 */
    public float getBlurRadius() { return blurDp; }
    /**
     * 指定毛玻璃文字采样用的本地背景底图与承载视图（底图按 CENTER_CROP 铺满该视图，
     * 采样映射与 ImageView 的 CENTER_CROP 一致）。不设置 / 传 null 时改用本窗口壁纸底图。
     * 适合把文字放在自定义图片 / 彩色面板上，让「字形内模糊」透出的是这块底图。
     */
    public FxText setBackdropSource(Bitmap src, View anchor) {
        localSrc = (src != null && !src.isRecycled()) ? src : null;
        localAnchor = anchor;
        lastSampleAt = -1L;
        if (trailingSample) {
            trailingSample = false;
            removeCallbacks(trailingSampleRun);
        }
        invalidate();
        return this;
    }
    /**
     * 设置字形颜色 / 玻璃着色（至少 2 个；按样式作用在字形上，默认色均为不透明）。
     * 毛玻璃 / 彩色毛玻璃样式在能采样到背景时，传入颜色的 alpha 会再乘玻璃高光强度
     * （毛玻璃 FROST_ALPHA = 0.45 / 彩色毛玻璃 COLOR_TINT_ALPHA = 0.55）后叠在模糊采样上。
     */
    public FxText setColors(int... colors) {
        if (colors != null && colors.length >= 2) {
            this.colors = colors.clone();
            this.positions = null;
            colorsVersion++;
            invalidate();
        }
        return this;
    }
    /** 取自身（可继续设置颜色 / 行距 / 最大行数等）。 */
    public TextView getTextView() { return this; }
    /** 当前样式（{@link #STYLE_COLOR} / {@link #STYLE_GLASS} / {@link #STYLE_COLOR_GLASS}）。 */
    public int getStyle() { return style; }
    /** 是否彩色文字样式（{@link #STYLE_COLOR} / {@link #STYLE_COLOR_GLASS}）。 */
    public boolean isColorStyle() { return colorStyle; }
    /** 是否毛玻璃文字样式（字形清晰 + 字形内部透出底部画面的高斯模糊背景）。 */
    public boolean isGlassStyle() { return glassStyle; }
    /** {@link #isGlassStyle()} 的别名。 */
    public boolean hasGlass() { return glassStyle; }

    // ---------- 字形内部的「透出底部画面的高斯模糊背景」采样 ----------
    /** 复用的采样位图（尺寸不变时不再每帧 createBitmap，避免滚动时的 GC 抖动）。 */
    private Bitmap bgBuf;
    private BitmapShader bgShader;
    private Bitmap shaderBuf;
    private LinearGradient tintGrad;
    private int tintW = -1, tintH = -1, tintColorsVer = -1;
    private final Paint sampleSrcPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint sampleMilkPaint = new Paint();
    private final Paint sampleTintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Canvas sampleCanvas = new Canvas();
    private final Matrix bgMatrix = new Matrix();
    private final android.graphics.Rect srcRect = new android.graphics.Rect();
    private final RectF dstRect = new RectF();
    private final int[] locSelf = new int[2];
    private final int[] locAnchor = new int[2];
    private int sampleW = -1, sampleH = -1;
    private int sampleRelX, sampleRelY;
    private int sampleSrcId, sampleBlurPx = -1, sampleColorsVer = -1;
    private int sampleAnchorId, sampleAnchorW = -1, sampleAnchorH = -1;
    /** 本地背景底图与承载视图（{@link #setBackdropSource(Bitmap, View)}）；为空时用本窗口壁纸底图。 */
    private Bitmap localSrc;
    private View localAnchor;
    private long lastSampleAt = -1L;
    private boolean trailingSample;
    private final Runnable trailingSampleRun = new Runnable() {
        @Override public void run() {
            trailingSample = false;
            invalidate();
        }
    };
    /**
     * 为毛玻璃字形准备「背后高斯模糊背景」采样：取背景底图（默认本窗口壁纸底图，或
     * {@link #setBackdropSource(Bitmap, View)} 指定的本地底图）中本控件所在区域，
     * 缩到 1/模糊半径 大小的位图（按字形放大绘制即得到高斯模糊，纯软件、各 API 可用），
     * 铺不透明白底（源图边界外也不透明）+ 奶白提亮 + 玻璃高光 / 彩色着色；
     * 字形轮廓保持清晰，内部透出模糊的底部画面。
     * 返回 false 表示当前没有可采样背景（调用方退回不透明渐变色字形）。
     */
    private boolean ensureGlassSample() {
        final int w = getWidth(), h = getHeight();
        if (!glassStyle || blurDp <= 0f || w <= 0 || h <= 0) return false;
        final boolean local = localSrc != null && !localSrc.isRecycled() && localAnchor != null;
        final Bitmap src;
        final View anchor;
        float sc, ox, oy;
        if (local) {
            src = localSrc;
            anchor = localAnchor;
            final int aw = anchor.getWidth(), ah = anchor.getHeight();
            final int bmW = src.getWidth(), bmH = src.getHeight();
            if (aw <= 0 || ah <= 0 || bmW <= 0 || bmH <= 0) return false;
            // 与 ImageView 的 CENTER_CROP 相同的铺满映射
            sc = Math.max((float) aw / bmW, (float) ah / bmH);
            ox = (aw - bmW * sc) / 2f;
            oy = (ah - bmH * sc) / 2f;
        } else {
            if (!Backdrop.ready() || !Backdrop.mapping(this)) return false;
            anchor = Backdrop.anchorOf(this);
            if (anchor == null) return false;
            sc = Backdrop.MAP[0];
            ox = Backdrop.MAP[1];
            oy = Backdrop.MAP[2];
            src = Backdrop.src;
        }
        if (sc <= 0f) return false;
        try {
            getLocationInWindow(locSelf);
            anchor.getLocationInWindow(locAnchor);
        } catch (Throwable t) {
            return false;
        }
        final int relX = locSelf[0] - locAnchor[0];
        final int relY = locSelf[1] - locAnchor[1];
        final int srcId = System.identityHashCode(src);
        final int anchorId = System.identityHashCode(anchor);
        final int anchorW = anchor.getWidth(), anchorH = anchor.getHeight();
        final int blurPx = Math.max(1, Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, blurDp, getResources().getDisplayMetrics())));
        if (bgShader != null && sampleW == w && sampleH == h
                && sampleRelX == relX && sampleRelY == relY
                && sampleSrcId == srcId && sampleBlurPx == blurPx
                && sampleColorsVer == colorsVersion
                && sampleAnchorId == anchorId && sampleAnchorW == anchorW
                && sampleAnchorH == anchorH) {
            return true;
        }
        final long now = android.os.SystemClock.uptimeMillis();
        final long interval = GlassRate.sampleIntervalMs(blurDp);
        if (bgShader != null && interval > 0L && !GlassRate.predictiveBackActive()
                && lastSampleAt >= 0L && now - lastSampleAt < interval) {
            // 模糊半径 >50dp：按 GlassRate 降采样帧率，先沿用上一次采样，末尾补一次
            if (!trailingSample) {
                trailingSample = true;
                postDelayed(trailingSampleRun, interval - (now - lastSampleAt));
            }
            return true;
        }
        final int bw = Math.max(1, Math.round(w / (float) blurPx));
        final int bh = Math.max(1, Math.round(h / (float) blurPx));
        final float bx0 = (relX - ox) / sc, by0 = (relY - oy) / sc;
        final float bx1 = (relX - ox + w) / sc, by1 = (relY - oy + h) / sc;
        final int bmW = src.getWidth(), bmH = src.getHeight();
        final float x0 = Math.max(0f, bx0), y0 = Math.max(0f, by0);
        final float x1 = Math.min(bmW, bx1), y1 = Math.min(bmH, by1);
        if (x1 <= x0 || y1 <= y0) return false;
        try {
            final Bitmap buf;
            if (bgBuf != null && !bgBuf.isRecycled()
                    && bgBuf.getWidth() == bw && bgBuf.getHeight() == bh) {
                // 复用同一张位图：滚动重采样时不再每次 createBitmap
                buf = bgBuf;
            } else {
                buf = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                bgBuf = buf;
            }
            final Canvas c = sampleCanvas;
            c.setBitmap(buf);
            // 铺不透明白底：采样区裁到源图边界外时字形依然不透明（不会出现半透明块）
            c.drawColor(0xFFFFFFFF);
            final float ux = bw / (bx1 - bx0), uy = bh / (by1 - by0);
            dstRect.set((x0 - bx0) * ux, (y0 - by0) * uy, (x1 - bx0) * ux, (y1 - by0) * uy);
            srcRect.set(Math.round(x0), Math.round(y0), Math.round(x1), Math.round(y1));
            c.drawBitmap(src, srcRect, dstRect, sampleSrcPaint);
            // 奶白提亮（只叠在采样区上）：深色 / 花底图上也清晰可读
            sampleMilkPaint.setColor((Math.round(255f * MILK_ALPHA) << 24) | 0x00FFFFFF);
            c.drawRect(dstRect, sampleMilkPaint);
            // 叠玻璃高光（毛玻璃）/ 彩色着色（彩色毛玻璃），仍能看清模糊底色
            sampleTintPaint.setShader(tintGradient(bw, bh));
            c.drawRect(0f, 0f, bw, bh, sampleTintPaint);
            c.setBitmap(null);
            if (bgShader == null || shaderBuf != buf) {
                bgShader = new BitmapShader(buf, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                shaderBuf = buf;
            }
            bgMatrix.reset();
            bgMatrix.setScale(w / (float) bw, h / (float) bh);
            bgShader.setLocalMatrix(bgMatrix);
            sampleW = w;
            sampleH = h;
            sampleRelX = relX;
            sampleRelY = relY;
            sampleSrcId = srcId;
            sampleBlurPx = blurPx;
            sampleColorsVer = colorsVersion;
            sampleAnchorId = anchorId;
            sampleAnchorW = anchorW;
            sampleAnchorH = anchorH;
            lastSampleAt = now;
            return true;
        } catch (Throwable t) {
            bgShader = null;
            shaderBuf = null;
            return false;
        }
    }
    /** 渐变着色（按尺寸 / 颜色版本缓存）：毛玻璃竖向、彩色毛玻璃对角。 */
    private LinearGradient tintGradient(int bw, int bh) {
        if (tintGrad == null || tintW != bw || tintH != bh || tintColorsVer != colorsVersion) {
            final int[] cols = tintColors();
            final float[] pos = (positions != null && positions.length == cols.length) ? positions : null;
            tintGrad = (style == STYLE_COLOR_GLASS)
                    ? new LinearGradient(0f, 0f, bw, bh, cols, pos, Shader.TileMode.CLAMP)
                    : new LinearGradient(0f, 0f, 0f, bh, cols, pos, Shader.TileMode.CLAMP);
            tintW = bw;
            tintH = bh;
            tintColorsVer = colorsVersion;
        }
        return tintGrad;
    }
    /** 当前 colors 按玻璃高光 / 彩色着色强度缩放 alpha：叠在模糊采样上。 */
    private int[] tintColors() {
        final float f = (style == STYLE_COLOR_GLASS) ? COLOR_TINT_ALPHA : FROST_ALPHA;
        final int[] out = colors.clone();
        for (int i = 0; i < out.length; i++) {
            final int a = Math.round(((out[i] >>> 24) & 0xFF) * f);
            out[i] = (out[i] & 0x00FFFFFF) | (a << 24);
        }
        return out;
    }
    private LinearGradient grad;
    private int gradW = -1, gradH = -1, gradColorsVer = -1;
    /** 无背景可采样 / 关闭模糊时的回退：不透明渐变直接画在字形上。 */
    private void ensureGradientShader() {
        final int w = getWidth(), h = getHeight();
        final Paint p = getPaint();
        if (colors == null || colors.length < 2 || w <= 0 || h <= 0) {
            p.setShader(null);
            return;
        }
        if (grad == null || w != gradW || h != gradH || gradColorsVer != colorsVersion) {
            final float[] pos = (positions != null && positions.length == colors.length) ? positions : null;
            if (style == STYLE_GLASS) {
                grad = new LinearGradient(0f, 0f, 0f, h, colors, pos, Shader.TileMode.CLAMP);
            } else if (style == STYLE_COLOR_GLASS) {
                grad = new LinearGradient(0f, 0f, w, h, colors, pos, Shader.TileMode.CLAMP);
            } else {
                grad = new LinearGradient(0f, 0f, w, 0f, colors, pos, Shader.TileMode.CLAMP);
            }
            gradW = w;
            gradH = h;
            gradColorsVer = colorsVersion;
        }
        p.setShader(grad);
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        if (glassStyle && ensureGlassSample()) {
            final Paint p = getPaint();
            p.setFilterBitmap(true);
            p.setShader(bgShader);
        } else {
            ensureGradientShader();
        }
        super.onDraw(canvas);
    }
    /** 接入 GlassSync：滚动 / refresh 时按字形当前位置实时重采样（与毛玻璃控件一致）。 */
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!glassStyle) return;
        GlassSync.registerText(this);
        View sc = null;
        android.view.ViewParent p = getParent();
        while (p != null) {
            if (p instanceof android.widget.ScrollView) { sc = (View) p; break; }
            p = p.getParent();
        }
        GlassSync.attach(sc != null ? sc : this);
    }
    /** GlassSync 滚动 / 刷新回调：重绘以重新采样（force=true 时忽略降帧限流）。 */
    void onGlassTick(boolean force) {
        if (!glassStyle) return;
        if (force) lastSampleAt = -1L;
        invalidate();
    }
    @Override protected void onDetachedFromWindow() {
        if (trailingSample) {
            trailingSample = false;
            removeCallbacks(trailingSampleRun);
        }
        super.onDetachedFromWindow();
    }
}
