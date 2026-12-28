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

/**
 * SoftUi — Android 设置页风格通用组件库（按控件分文件，零第三方依赖）。
 *
 * <p>提供自绘开关 / 滑块 / 分段选择、卡片 / 设置行 / 分组、对话框与玻璃（RenderEffect）效果等组件。</p>
 *
 * <p>线程模型：主题色 token（{@link #CANVAS} 等）为静态全局状态，仅应在主线程读写；
 * 使用前先调用 {@link #initTheme(Context)} 或 {@link #applyTheme(boolean)}。</p>
 *
 * <p>日志：默认静默；宿主可通过 {@link #setLogSink(LogSink)} 注入自己的日志实现。</p>
 */
public final class SoftUi {
    private SoftUi() {}

    /**
     * 可选日志接收器。宿主项目可通过 {@link #setLogSink(LogSink)} 注入，
     * 接管调试日志（diag）与异常上报；未注入时 diag 静默，异常回退 android.util.Log。
     */
    public interface LogSink {
        void log(String message);
        void error(String tag, String message, Throwable t);
    }
    private static volatile LogSink sLogSink = null;
    public static void setLogSink(LogSink sink) { sLogSink = sink; }
    static void reportError(String tag, String msg, Throwable t) {
        LogSink sink = sLogSink;
        if (sink != null) {
            try { sink.error(tag, msg, t); return; } catch (Throwable ignored) {}
        }
        try { android.util.Log.e(tag, msg, t); } catch (Throwable ignored) {}
    }

    /** 内置对话框默认按钮文案（可本地化）。 */
    static volatile String sDialogOkLabel = "确定";
    static volatile String sDialogCancelLabel = "取消";
    static volatile String sDialogCloseLabel = "关闭";
    /**
     * 配置内置对话框的默认按钮文案，用于本地化；参数传 null 时保持原值。
     */
    public static void setDialogLabels(String okLabel, String cancelLabel, String closeLabel) {
        if (okLabel != null) sDialogOkLabel = okLabel;
        if (cancelLabel != null) sDialogCancelLabel = cancelLabel;
        if (closeLabel != null) sDialogCloseLabel = closeLabel;
    }

    public static int CANVAS         = 0xFFF2F2F7;
    public static int SURFACE        = 0xFFFFFFFF;
    public static int CARD_FILL      = SURFACE;
    public static int ACCENT         = 0xFF007AFF;
    public static int TEXT_PRIMARY   = 0xFF000000;
    public static int TEXT_SECONDARY = 0x993C3C43;
    public static int DIVIDER        = 0x5C3C3C43;
    public static int SWITCH_OFF     = 0xFFE9E9EA;
    public static int TRACK          = 0xFFE9E9EA;
    public static int KNOB           = 0xFFFFFFFF;

    public static int DISABLED_TRACK  = 0xFFE0E0E0;
    public static int DISABLED_ACCENT = 0xFFBDBDBD;
    public static int DISABLED_KNOB   = 0xFFF0F0F0;

    public static int INPUT_FILL      = 0x14000000;
    public static int INPUT_STROKE    = 0x33808080;
    public static float RADIUS      = 22f;
    public static float ROW_H       = 48f;
    public static float PAD         = 16f;
    public static final int ROW_TITLE_ID = View.generateViewId();
    public static float GAP         = 10f;
    public static float SIDE        = 16f;
    public static float TITLE_TOP   = 18f;
    public static float TITLE_BOTTOM= 10f;
    public static float TITLE_SIZE = 28f;
    public static float BODY_SIZE  = 16f;
    public static float SUB_SIZE   = 13f;
    public static float SWITCH_W   = 51f;
    public static float SWITCH_H   = 31f;
    public static float KNOB_PAD   = 2f;
    public static float SLIDER_W   = 160f;
    public static float TRACK_H    = 4f;
    public static float THUMB_R    = 11f;
    public static float BLUR_RADIUS   = 30f;
    public static int   GLASS_TINT    = 0x33FFFFFF;
    public static int   GLASS_EDGE    = 0x33FFFFFF;
    /** 控件毛玻璃默认模糊半径（dp，同顶栏 HEADER_BLUR）。 */
    public static float GLASS_BLUR_DP = 30f;
    /** 控件毛玻璃保留原背景色的不透明度系数（0-1）。 */
    public static float GLASS_FILL_ALPHA = 0.62f;
    /** 控件毛玻璃带重点色（强调色 / 彩色填充）时的着色不透明度系数（0-1）。半透明才能透出模糊底图。 */
    public static float GLASS_ACCENT_ALPHA = 0.5f;
    public static float HEADER_BLUR   = 30f;
    public static float HEADER_H      = 76f;
    public static float HEADER_GAP    = 12f;
    public static int   HEADER_TINT   = 0x33FFFFFF;
    public static int   HEADER_LINE_COLOR = 0x1F8E8E93;
    public static float HEADER_LINE_H     = 1f;

    public static int   PRESS_FILL        = 0x14000000;
    public static int   PRESS_FILL_STRONG = 0x1F000000;
    public static float PRESS_RADIUS      = 22f;

    public static Integer PRESS_FILL_OVERRIDE = null;

    public static void setGlobalPressFill(Integer color) {
        PRESS_FILL_OVERRIDE = color;
    }

    static int defaultPressFill() {
        return PRESS_FILL_OVERRIDE != null ? PRESS_FILL_OVERRIDE : PRESS_FILL;
    }
    public static float FOOTER_H   = 64f;
    public static float TAB_SIZE   = 15f;
    public static int   TAB_SEL    = 0xFF007AFF;

    public static int   DIALOG_FILL = 0xF2FFFFFF;

    public static int   SCRIM       = 0x4D000000;

    private static final int EXTRA_PAD_TAG = 0x7F00B101;

    public static int   BTN_SUBTLE      = 0x14000000;
    public static int   BTN_SUBTLE_PRESS = 0x28000000;

    public static boolean DARK = false;

    public static void initTheme(Context c) {
        initTheme(c, 0);
    }

    public static void initTheme(Context c, int mode) {
        if (mode == 1) { applyTheme(false); return; }
        if (mode == 2) { applyTheme(true); return; }
        int sys = c.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        applyTheme(sys == android.content.res.Configuration.UI_MODE_NIGHT_YES);
    }

    public static boolean resolveDark(Context c, int mode) {
        if (mode == 1) return false;
        if (mode == 2) return true;
        int sys = c.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return sys == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    public static void applyTheme(boolean dark) {
        DARK = dark;
        if (dark) {
            CANVAS         = 0xFF000000;
            SURFACE        = 0xFF1C1C1E;
            CARD_FILL      = SURFACE;
            ACCENT         = 0xFF0A84FF;
            TEXT_PRIMARY   = 0xFFE6E6EB;
            TEXT_SECONDARY = 0x99A8A8AE;
            DIVIDER        = 0x5C545458;
            SWITCH_OFF     = 0xFF39393D;
            TRACK          = 0xFF39393D;
            KNOB           = 0xFFFFFFFF;
            DISABLED_TRACK  = 0xFF2C2C2E;
            DISABLED_ACCENT = 0xFF48484A;
            DISABLED_KNOB   = 0xFF636366;
            INPUT_FILL      = 0x1FFFFFFF;
            INPUT_STROKE    = 0x44FFFFFF;
            GLASS_TINT     = 0x33000000;
            GLASS_EDGE     = 0x33FFFFFF;
            HEADER_TINT    = 0x33000000;
            HEADER_LINE_COLOR = 0x1FFFFFFF;
            PRESS_FILL        = 0x1AFFFFFF;
            PRESS_FILL_STRONG = 0x2EFFFFFF;
            TAB_SEL        = 0xFF0A84FF;
            DIALOG_FILL    = 0xF21C1C1E;
            SCRIM          = 0x66000000;
            BTN_SUBTLE     = 0x1AFFFFFF;
            BTN_SUBTLE_PRESS = 0x33FFFFFF;
        } else {
            CANVAS         = 0xFFF2F2F7;
            SURFACE        = 0xFFFFFFFF;
            CARD_FILL      = SURFACE;
            ACCENT         = 0xFF007AFF;
            TEXT_PRIMARY   = 0xFF000000;
            TEXT_SECONDARY = 0x993C3C43;
            DIVIDER        = 0x5C3C3C43;
            SWITCH_OFF     = 0xFFE9E9EA;
            TRACK          = 0xFFE9E9EA;
            KNOB           = 0xFFFFFFFF;
            DISABLED_TRACK  = 0xFFE0E0E0;
            DISABLED_ACCENT = 0xFFB0B0B5;
            DISABLED_KNOB   = 0xFFCCCCCF;
            INPUT_FILL      = 0x14000000;
            INPUT_STROKE    = 0x33808080;
            GLASS_TINT     = 0x33FFFFFF;
            GLASS_EDGE     = 0x33FFFFFF;
            HEADER_TINT    = 0x33FFFFFF;
            HEADER_LINE_COLOR = 0x1F8E8E93;
            PRESS_FILL        = 0x14000000;
            PRESS_FILL_STRONG = 0x1F000000;
            TAB_SEL        = 0xFF007AFF;
            DIALOG_FILL    = 0xF2FFFFFF;
            SCRIM          = 0x4D000000;
            BTN_SUBTLE     = 0x14000000;
            BTN_SUBTLE_PRESS = 0x28000000;
        }
    }
    /**
     * 开启边到边显示：透明状态栏 / 导航栏、内容延伸到刘海区，并按当前主题设置状态栏图标深浅。
     * 配合 {@link #scrollingScreen} 使用；应在 {@link #initTheme} 之后调用。
     */
    @SuppressWarnings("deprecation")
    public static void edgeToEdge(android.app.Activity a) {
        if (a == null) return;
        try {
            android.view.Window win = a.getWindow();
            android.view.WindowManager.LayoutParams lp = win.getAttributes();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                lp.layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams
                                .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                win.setAttributes(lp);
            } else if (android.os.Build.VERSION.SDK_INT >= 28) {
                lp.layoutInDisplayCutoutMode =
                        android.view.WindowManager.LayoutParams
                                .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                win.setAttributes(lp);
            }
        } catch (Throwable ignored) {}
        try {
            android.view.Window win = a.getWindow();
            win.setStatusBarColor(0x00000000);
            win.setNavigationBarColor(0x00000000);
        } catch (Throwable ignored) {}
        try {
            android.view.Window win = a.getWindow();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                win.setDecorFitsSystemWindows(false);
            } else {
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
                if (!DARK) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                win.getDecorView().setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
        applyStatusBarAppearance(a);
        // onCreate 时 decor 可能还没 attach，getInsetsController() 会返回 null；
        // 等 decor 挂上窗口后再补设一次，保证状态栏图标深浅确实跟随主题。
        try {
            a.getWindow().getDecorView().post(() -> applyStatusBarAppearance(a));
        } catch (Throwable ignored) {}
    }
    /** 按当前主题设置状态栏图标深浅（API 30+ 用 WindowInsetsController，低版本用 SYSTEM_UI_FLAG_LIGHT_STATUS_BAR）。 */
    @SuppressWarnings("deprecation")
    static void applyStatusBarAppearance(android.app.Activity a) {
        if (a == null) return;
        try {
            android.view.Window win = a.getWindow();
            if (win == null) return;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController ic = win.getInsetsController();
                if (ic != null) {
                    int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                    ic.setSystemBarsAppearance(DARK ? 0 : light, light);
                }
            } else {
                android.view.View decor = win.getDecorView();
                int flags = decor.getSystemUiVisibility();
                if (DARK) flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {}
    }
    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static void markPressable(View v) {
        markPressable(v, null);
    }

    public static void markPressable(View v, Integer fillColor) {
        if (v == null) return;
        v.setClickable(true);
        v.setFocusable(true);
        try {
            v.setTag(PRESS_TAG, Boolean.TRUE);
            if (fillColor != null) v.setTag(PRESS_FILL_TAG, fillColor);
        } catch (Throwable ignored) {}

        schedulePressGroupRefresh(v);
    }

    static boolean isPressable(View v) {
        if (v == null) return false;
        Object t = v.getTag(PRESS_TAG);
        return t instanceof Boolean && (Boolean) t;
    }

    static final int PRESS_TAG = "softui_press".hashCode();

    static final int PRESS_FILL_TAG = "softui_press_fill".hashCode();

    static Integer getPressFill(View v) {
        if (v == null) return null;
        Object t = v.getTag(PRESS_FILL_TAG);
        return (t instanceof Integer) ? (Integer) t : null;
    }

    public static void markRowGroup(View v) {
        if (v == null) return;
        try { v.setTag(TAG_GROUP, Boolean.TRUE); } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            try { ((ViewGroup) v).setClipChildren(false); ((ViewGroup) v).setClipToPadding(false); }
            catch (Throwable ignored) {}
        }
    }

    static boolean isRowGroup(View v) {
        if (v == null) return false;
        Object t = v.getTag(TAG_GROUP);
        return t instanceof Boolean && (Boolean) t;
    }

    static final int TAG_GROUP = "softui_row_group".hashCode();
    static final int TAG_PRESS_FEEDBACK = 0x7F00B1F0;

    static void applyPressFeedback(View v, boolean roundTop, boolean roundBottom) {
        applyPressFeedback(v, roundTop, roundBottom, null);
    }

    static void applyPressFeedback(View v, boolean roundTop, boolean roundBottom,
                                   Integer groupFill) {
        if (v == null) return;
        final Context c = v.getContext();
        final int[] hEx = pressHorizontalInsets(v);
        final int exL = hEx[0];
        final int exR = hEx[1];
        final int topEx = roundTop ? dp(c, PAD / 2f) : 0;
        final int botEx = roundBottom ? dp(c, PAD / 2f) : 0;
        final float rt = roundTop ? PRESS_RADIUS : 0f;
        final float rb = roundBottom ? PRESS_RADIUS : 0f;
        Integer rowFill = getPressFill(v);
        final int fill = rowFill != null ? rowFill : (groupFill != null ? groupFill : defaultPressFill());
        final int cacheKey = ((fill * 31 + exL) * 31 + exR) * 31
                + (int) (rt * 7) * 31 + (int) (rb * 7);
        Object last = v.getTag(TAG_PRESS_FEEDBACK);
        if (last instanceof Integer && ((Integer) last) == cacheKey
                && v.getBackground() != null) {
            v.setClickable(true);
            v.setFocusable(true);
            return;
        }
        android.graphics.drawable.StateListDrawable sl =
                new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed},
                inset(pressShape(c, fill, rt, rb), -exL, -topEx, -exR, -botEx));
        sl.addState(new int[]{android.R.attr.state_focused},
                inset(pressShape(c, fill, rt, rb), -exL, -topEx, -exR, -botEx));
        sl.addState(new int[]{},
                inset(pressShape(c, 0x00000000, rt, rb), -exL, -topEx, -exR, -botEx));
        v.setBackground(sl);
        v.setTag(TAG_PRESS_FEEDBACK, cacheKey);
        v.setClickable(true);
        v.setFocusable(true);
    }

    /** 取视图所在容器（对话框 inner / Card inner 等）的水平内边距，让按压反馈左右铺满。 */
    private static int[] pressHorizontalInsets(View v) {
        int fb = dp(v.getContext(), PAD);
        android.view.ViewParent p = v.getParent();
        int guard = 0;
        while (p instanceof android.view.ViewGroup && guard++ < 8) {
            android.view.ViewGroup g = (android.view.ViewGroup) p;
            int l = g.getPaddingLeft(), r = g.getPaddingRight();
            if (l > 0 || r > 0) {
                return new int[]{ l > 0 ? l : fb, r > 0 ? r : fb };
            }
            p = g.getParent();
        }
        return new int[]{ fb, fb };
    }
    public static void pressFeedback(View v) {
        markPressable(v);
        applyPressFeedback(v, true, true);
    }

    public static void pressFeedback(View v, int fillColor, float radiusDp,
                                     boolean roundTop, boolean roundBottom) {
        markPressable(v, fillColor);
        applyPressFeedback(v, roundTop, roundBottom, fillColor);
    }

    static void schedulePressGroupRefresh(final View v) {
        schedulePressGroupRefresh(v, 0);
    }
    private static final int PRESS_REFRESH_MAX_RETRY = 3;
    static void schedulePressGroupRefresh(final View v, final int attempt) {
        if (v == null) return;
        try {
            final android.view.ViewParent p = v.getParent();
            if (p == null) {
                if (attempt >= PRESS_REFRESH_MAX_RETRY) {
                    if (isPressable(v) && v.getBackground() == null) {
                        applyPressFeedback(v, true, true, null);
                    }
                    return;
                }
                v.post(new Runnable() {
                    @Override public void run() { schedulePressGroupRefresh(v, attempt + 1); }
                });
                return;
            }
            android.view.ViewParent cur = p;
            while (cur instanceof View) {
                if (cur instanceof Card) {
                    ((Card) cur).postRefreshPressGroup();
                    return;
                }
                cur = ((View) cur).getParent();
            }

            if (isPressable(v) && v.getBackground() == null) {
                applyPressFeedback(v, true, true, null);
            }
        } catch (Throwable ignored) {}
    }

    private static android.graphics.drawable.Drawable inset(
            android.graphics.drawable.Drawable d, int l, int t, int r, int b) {
        return new android.graphics.drawable.InsetDrawable(d, l, t, r, b);
    }

    private static android.graphics.drawable.GradientDrawable pressShape(
            Context c, int color, float rTopDp, float rBottomDp) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(color);
        int rt = dp(c, rTopDp), rb = dp(c, rBottomDp);
        g.setCornerRadii(new float[]{
                rt, rt,
                rt, rt,
                rb, rb,
                rb, rb
        });
        return g;
    }

    @SuppressLint({"InternalInsetResource", "DiscouragedApi"})
    public static int statusBarH(Context c) {
        try {
            if (c instanceof android.app.Activity && android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsets wi = ((android.app.Activity) c).getWindow()
                        .getDecorView().getRootWindowInsets();
                if (wi != null) {
                    int h = wi.getInsets(android.view.WindowInsets.Type.statusBars()).top;
                    if (h > 0) return h;
                }
            }
        } catch (Throwable ignored) {}
        // API < 30 兜底：读取系统 dimen 内部资源（仅作 fallback）
        try {
            int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) return c.getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {}
        return dp(c, 28f);
    }
    @SuppressLint({"InternalInsetResource", "DiscouragedApi"})
    public static int navBarH(Context c) {
        try {
            if (c instanceof android.app.Activity && android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsets wi = ((android.app.Activity) c).getWindow()
                        .getDecorView().getRootWindowInsets();
                if (wi != null) {
                    int h = wi.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                    if (h > 0) return h;
                }
            }
        } catch (Throwable ignored) {}
        // API < 30 兜底：读取系统 dimen 内部资源（仅作 fallback）
        try {
            int id = c.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (id > 0) return c.getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {}
        return dp(c, 24f);
    }
    public static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    /** 彩色渐变文字控件（无背景；{@link FxText}，默认 22sp）。 */
    public static FxText colorText(Context c, String s) {
        return new FxText(c, s, FxText.STYLE_COLOR);
    }

    /** 彩色渐变文字控件（指定字号 sp）。 */
    public static FxText colorText(Context c, String s, float sp) {
        return new FxText(c, s, FxText.STYLE_COLOR, sp);
    }

    /** 彩色渐变文字控件（指定字号与渐变色，至少 2 个颜色）。 */
    public static FxText colorText(Context c, String s, float sp, int... colors) {
        return new FxText(c, s, FxText.STYLE_COLOR, sp, colors);
    }

    /** 毛玻璃文字控件（字形清晰，字形内部是能透过底部画面的高斯模糊背景 / 轻阴影，无描边）。 */
    public static FxText glassText(Context c, String s) {
        return new FxText(c, s, FxText.STYLE_GLASS);
    }

    /** 毛玻璃文字控件（指定字号 sp）。 */
    public static FxText glassText(Context c, String s, float sp) {
        return new FxText(c, s, FxText.STYLE_GLASS, sp);
    }

    /** 彩色毛玻璃文字控件（字形清晰，字形内部是带彩色着色的高斯模糊背景 / 轻阴影，无描边）。 */
    public static FxText colorGlassText(Context c, String s) {
        return new FxText(c, s, FxText.STYLE_COLOR_GLASS);
    }

    /** 彩色毛玻璃文字控件（指定字号 sp）。 */
    public static FxText colorGlassText(Context c, String s, float sp) {
        return new FxText(c, s, FxText.STYLE_COLOR_GLASS, sp);
    }

    /** 彩色毛玻璃文字控件（指定字号与渐变色，至少 2 个颜色）。 */
    public static FxText colorGlassText(Context c, String s, float sp, int... colors) {
        return new FxText(c, s, FxText.STYLE_COLOR_GLASS, sp, colors);
    }
    public static GradientDrawable roundRect(int fill, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundRect(int fill, float radiusDp, int strokeColor,
                                             float strokeDp, Context c) {
        GradientDrawable d = roundRect(fill, radiusDp, c);
        if (strokeDp > 0f) d.setStroke(dp(c, strokeDp), strokeColor);
        return d;
    }

    static LinearLayout hRow(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }


    public static View colorSlider(Context c, String title, float startFrac,
                                   ColorSlider.OnColorChange cb) {
        ColorSlider cs = new ColorSlider(c, startFrac);
        if (cb != null) cs.setOnChange(cb);
        LinearLayout right = hRow(c);
        right.addView(cs);
        Row row = new Row(c, title, right, false);
        row.post(() -> {
            android.view.ViewParent p = row.getParent();
            while (p instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) p;
                g.setClipChildren(false); g.setClipToPadding(false);
                p = g.getParent();
            }
        });
        return row;
    }

    public static ColorSlider findColorSlider(View root) {
        if (root instanceof ColorSlider) return (ColorSlider) root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                ColorSlider s = findColorSlider(g.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    public static Switch findSwitchView(View root) {
        if (root instanceof Switch) return (Switch) root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                Switch sw = findSwitchView(g.getChildAt(i));
                if (sw != null) return sw;
            }
        }
        return null;
    }

    public static void setToggleChecked(View row, boolean checked, boolean fireCallback) {
        if (row == null) return;
        Switch sw = findSwitchView(row);
        if (sw == null) return;
        if (fireCallback) sw.setChecked(checked);
        else sw.setCheckedImmediate(checked);
    }

    public static void setToggleChecked(View row, boolean checked) {
        setToggleChecked(row, checked, false);
    }
    /** 横向进度条（自绘、确定进度 0..1）。 */
    /** 创建横向进度条（0..1）。 */
    public static ProgressView progress(Context c, float value) {
        ProgressView p = new ProgressView(c);
        p.setProgress(value);
        return p;
    }
    /** 加载中指示（自绘旋转圆弧，不确定进度）。attach 到窗口后自动开始旋转，detach 自动停止。 */
    /** 创建加载中指示（旋转圆弧）。 */
    public static LoadingView loading(Context c) {
        return new LoadingView(c);
    }
    public interface ColorInputCb { void onColor(int rgb, boolean valid); }

    public interface OnInput { void onInput(String text); }
    public static Row input(Context c, String title, String hint, String value,
                            OnInput onInput) {
        return input(c, title, hint, value,
                android.text.InputType.TYPE_CLASS_TEXT, onInput);
    }
    public static Row input(Context c, String title, String hint, String value,
                            int inputType, final OnInput onInput) {
        final android.widget.EditText et = buildInput(c, BODY_SIZE);
        et.setBackground(null);
        et.setPadding(0, 0, 0, 0);
        et.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        et.setInputType(inputType);
        if (hint != null) et.setHint(hint);
        if (value != null) et.setText(value);
        et.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s2, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s2, int a, int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                if (onInput != null) onInput.onInput(e == null ? "" : e.toString());
            }
        });
        Row row = new Row(c, title, et, false);
        return row;
    }
    static android.widget.EditText buildInput(Context ctx, float textSize) {
        android.widget.EditText et = new android.widget.EditText(ctx);
        et.setTextSize(textSize);
        et.setTextColor(TEXT_PRIMARY);
        et.setSingleLine(true);
        et.setHintTextColor(TEXT_SECONDARY);
        et.setBackground(roundRect(INPUT_FILL, RADIUS, ACCENT, 1.6f, ctx));
        int ep = dp(ctx, 14f);
        et.setPadding(ep, ep, ep, ep);
        et.setHighlightColor(ACCENT & 0x33FFFFFF);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            try { et.setTextCursorDrawable(null); } catch (Throwable ignored) {}
        }
        return et;
    }
    /** 多行文本输入框（默认 3 行）。 */
    public static android.widget.EditText textarea(Context c, String hint, String value,
                                                   final OnInput onInput) {
        return textarea(c, hint, value, 3, onInput);
    }
    /** 多行文本输入框：minLines 最小行数，内容超长时内部滚动。 */
    public static android.widget.EditText textarea(Context c, String hint, String value,
                                                   int minLines, final OnInput onInput) {
        final android.widget.EditText et = new android.widget.EditText(c);
        et.setBackground(roundRect(INPUT_FILL, RADIUS, ACCENT, 1.6f, c));
        int ep = dp(c, 12f);
        et.setPadding(ep, ep, ep, ep);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, BODY_SIZE);
        et.setTextColor(TEXT_PRIMARY);
        et.setHintTextColor(TEXT_SECONDARY);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setMinLines(Math.max(1, minLines));
        et.setVerticalScrollBarEnabled(true);
        et.setHighlightColor(ACCENT & 0x33FFFFFF);
        if (hint != null) et.setHint(hint);
        if (value != null) et.setText(value);
        et.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                if (onInput != null) onInput.onInput(e == null ? "" : e.toString());
            }
        });
        return et;
    }
    public static android.widget.EditText findEditText(View root) {
        if (root instanceof android.widget.EditText) return (android.widget.EditText) root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.widget.EditText e = findEditText(g.getChildAt(i));
                if (e != null) return e;
            }
        }
        return null;
    }

    public static void colorPickerDialog(final View anchor, String title, int initialRgb,
                                         final ColorInputCb cb) {
        SoftUiDialogs.colorPickerDialog(anchor, title, initialRgb, cb);
    }

    public static void setRowTitle(View row, String title) {
        if (row == null || title == null) return;
        View v = findRowTitle(row);
        if (v instanceof TextView) ((TextView) v).setText(title);
    }

    private static View findRowTitle(View v) {
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c instanceof TextView && c.getId() == ROW_TITLE_ID) return c;
                View r = findRowTitle(c);
                if (r != null) return r;
            }
        }
        return null;
    }

    public static Slider findSlider(View root) {
        if (root instanceof Slider) return (Slider) root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                Slider s = findSlider(g.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }
    public static SegmentedView findSegmentedView(View root) {
        if (root instanceof SegmentedView) return (SegmentedView) root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                SegmentedView s = findSegmentedView(g.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }
    public static void setSegmentSelected(View row, int index) {
        if (row == null) return;
        SegmentedView s = findSegmentedView(row);
        if (s != null) s.setSelectedImmediate(index);
    }

    public static void setRowEnabled(View row, boolean enabled) {
        if (row == null) return;
        Slider s = findSlider(row);
        if (s != null) s.setEnabled(enabled);
        ColorSlider cs = findColorSlider(row);
        if (cs != null) cs.setEnabled(enabled);

        setEnabledRecursive(row, enabled);
        row.setAlpha(enabled ? 1f : 0.45f);
    }

    private static void setEnabledRecursive(View v, boolean enabled) {
        v.setEnabled(enabled);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                setEnabledRecursive(g.getChildAt(i), enabled);
            }
        }
    }

    public static void setRowValue(View row, float v) {
        if (row == null) return;
        Slider s = findSlider(row);
        if (s != null) s.setValue(v);
    }

    public static boolean blur(View v, float radiusDp) {
        if (v == null) return false;
        return Effects.selfBlur(v, radiusDp);
    }
    public static boolean blur(View v) { return blur(v, BLUR_RADIUS); }
    public static void blurBehind(View target, View sample, float radiusDp, boolean sync) {
        if (!(target instanceof ViewGroup) || sample == null) return;
        ViewGroup tg = (ViewGroup) target;
        for (int i = tg.getChildCount() - 1; i >= 0; i--) {
            if (tg.getChildAt(i) instanceof GlassView) tg.removeViewAt(i);
        }
        LiveGlass g = new LiveGlass(target.getContext(), sample, radiusDp, HEADER_TINT, 0f);
        tg.addView(g, 0, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (sync) g.start();
    }
    public static void blurBehind(View target, View sample) {
        blurBehind(target, sample, BLUR_RADIUS, true);
    }
    // ==== 控件毛玻璃（v1.3.8）：实现见 SoftUiGlassKit ====
    /** 给控件开启毛玻璃背景（复用 StaticGlass：采样壁纸 + RenderEffect 模糊 + GlassDrawable 着色/描边）。 */
    public static View glass(View v) { return SoftUiGlassKit.glass(v); }
    /** 给控件开启毛玻璃背景（指定模糊半径 dp）。 */
    public static View glass(View v, float blurDp) { return SoftUiGlassKit.glass(v, blurDp); }
    /** 递归给 root 下所有带圆角实心背景的控件开启毛玻璃；返回处理数量。 */
    public static int glassAll(View root) { return SoftUiGlassKit.glassAll(root); }
    /** 递归给 root 下所有带圆角实心背景的控件开启毛玻璃（指定模糊半径 dp）；返回处理数量。 */
    public static int glassAll(View root, float blurDp) { return SoftUiGlassKit.glassAll(root, blurDp); }
    /** 判断颜色是否为「重点色」（实现见 SoftUiGlassKit）。 */
    static boolean isAccentColor(int color) { return SoftUiGlassKit.isAccentColor(color); }
    /** 毛玻璃着色规则（实现见 SoftUiGlassKit；保留包内入口供单测使用）。 */
    static int glassTint(int fill) { return SoftUiGlassKit.glassTint(fill); }

    public static void clearBackdrop() {
        Backdrop.setSource(null, null);
    }

    public static void GlassSyncUnhook() {
        try { GlassSync.unhookIfDetached(); } catch (Throwable ignored) {}
    }


    /** 是否注入了日志接收器；未注入时调用方应先判断再拼接日志字符串，避免启动路径白白构造字符串。 */
    static boolean diagEnabled() { return sLogSink != null; }

    static void diag(String s) {
        if (s == null) return;
        LogSink sink = sLogSink;
        if (sink == null) return;
        try { sink.log("[fx] " + s); } catch (Throwable ignored) {}
    }

    public static void stack(LinearLayout root, View... children) {
        Context c = root.getContext();
        for (int i = 0; i < children.length; i++) {
            View v = children[i];
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(c, GAP);
            root.addView(v, lp);
        }
    }
    public static Card card(Context c, View... children) {
        Card card = new Card(c);
        for (View v : children) {

            int lm = 0, rm = 0;
            ViewGroup.LayoutParams old = v.getLayoutParams();
            if (old instanceof LinearLayout.LayoutParams) {
                lm = ((LinearLayout.LayoutParams) old).leftMargin;
                rm = ((LinearLayout.LayoutParams) old).rightMargin;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = lm;
            lp.rightMargin = rm;
            card.addView(v, lp);
        }

        card.refreshPressGroup();
        return card;
    }
    public static View toggle(Context c, String title, boolean checked,
                              Switch.OnChange cb) {
        return toggle(c, title, checked, cb, 0f);
    }
    public static View[] toggleWithDependents(Context c, String title, boolean checked,
                                              Switch.OnToggle cb, final View... dependents) {
        final LinearLayout holder = new LinearLayout(c);
        holder.setOrientation(LinearLayout.VERTICAL);
        SoftUi.markRowGroup(holder);
        for (View d : dependents) {
            holder.addView(d, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        applyFold(holder, checked, false);
        Row row = (Row) toggle(c, title, checked, null);
        row.setOnToggle(v -> {
            applyFold(holder, v, true);
            if (cb != null) cb.onToggle(v);
        });
        return new View[]{ row, holder };
    }
    public static void applyFold(final View holder, boolean visible, boolean animate) {
        if (holder == null) return;
        cancelFoldAnim(holder);
        final ViewGroup.LayoutParams lp = holder.getLayoutParams();
        if (lp == null) {
            holder.setVisibility(visible ? View.VISIBLE : View.GONE);
            return;
        }
        if (!animate) {

            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            holder.setLayoutParams(lp);
            holder.setVisibility(visible ? View.VISIBLE : View.GONE);
            holder.setAlpha(1f);
            Card.requestRefresh(holder);
            return;
        }
        final int targetH = measureContentHeight(holder);
        if (visible) {

            holder.setVisibility(View.VISIBLE);
            Card.requestRefresh(holder);
            int foldW = holder.getWidth();
            if (foldW <= 0) {
                android.view.ViewParent fp = holder.getParent();
                if (fp instanceof View) foldW = ((View) fp).getWidth();
            }
            if (foldW <= 0) {
                foldW = holder.getContext().getResources().getDisplayMetrics().widthPixels;
            }
            holder.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(foldW,
                            android.view.View.MeasureSpec.AT_MOST),
                    android.view.View.MeasureSpec.makeMeasureSpec(0,
                            android.view.View.MeasureSpec.UNSPECIFIED));
            final int fullH = Math.max(measureContentHeight(holder), holder.getMeasuredHeight());
            final int fromH = Math.max(0, holder.getHeight());
            ValueAnimator va = ValueAnimator.ofInt(fromH, fullH);
            va.setDuration(200);
            va.setInterpolator(new android.view.animation.DecelerateInterpolator());
            va.addUpdateListener(a -> {
                lp.height = (int) a.getAnimatedValue();
                holder.setLayoutParams(lp);
            });
            va.addListener(new android.animation.AnimatorListenerAdapter() {
                private boolean cancelled;
                @Override public void onAnimationCancel(android.animation.Animator a) {
                    cancelled = true;
                }
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (cancelled) return;
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    holder.setLayoutParams(lp);
                    Card.requestRefresh(holder);
                }
            });
            holder.setTag(FOLD_ANIM_TAG, va);
            va.start();
        } else {
            Card.requestRefresh(holder);
            int fromH = holder.getHeight() > 0 ? holder.getHeight() : measureContentHeight(holder);
            ValueAnimator va = ValueAnimator.ofInt(fromH, 0);
            va.setDuration(180);
            va.setInterpolator(new android.view.animation.AccelerateInterpolator());
            va.addUpdateListener(a -> {
                lp.height = (int) a.getAnimatedValue();
                holder.setLayoutParams(lp);
            });
            va.addListener(new android.animation.AnimatorListenerAdapter() {
                private boolean cancelled;
                @Override public void onAnimationCancel(android.animation.Animator a) {
                    cancelled = true;
                }
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (cancelled) return;
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    holder.setLayoutParams(lp);
                    holder.setVisibility(View.GONE);
                    Card.requestRefresh(holder);
                }
            });
            holder.setTag(FOLD_ANIM_TAG, va);
            va.start();
        }
    }
    private static final int FOLD_ANIM_TAG = "softui_fold_anim".hashCode();
    // ==== 对话框 / 面板体系：实现见 SoftUiDialogs，下方保留公开标记常量与回调接口 ====
    /** 弹窗按钮标记：用于判断面板是否带「取消 / 确定」按钮（没有则允许点空白处关闭）。 */
    static final int TAG_DIALOG_BUTTON = 0x7F00B1F2;
    /** 信息对话框正文标记：让调用方能在面板里定位到消息文本（例如做无障碍/测试 id）。 */
    public static final int TAG_DIALOG_MESSAGE = 0x7F00B1F3;
    /** 对话框标题标记（面板标题 TextView）。 */
    public static final int TAG_DIALOG_TITLE = 0x7F00B1F4;
    /** 对话框取消按钮标记（addDialogButtons 生成）。 */
    public static final int TAG_DIALOG_CANCEL = 0x7F00B1F5;
    /** 对话框确定按钮标记（addDialogButtons 生成）。 */
    public static final int TAG_DIALOG_OK = 0x7F00B1F6;
    /** 对话框单关闭按钮标记（addDialogButtons 生成）。 */
    public static final int TAG_DIALOG_CLOSE = 0x7F00B1F7;

    public interface ConfirmCb {
        void onConfirm();
    }

    public static PanelHandle infoDialog(View anchor, String title, String message, String closeText) {
        return SoftUiDialogs.infoDialog(anchor, title, message, closeText);
    }
    public static PanelHandle infoDialog(View anchor, String title, String subtitle, String message,
                                         String closeText, String actionText,
                                         Runnable onAction) {
        return SoftUiDialogs.infoDialog(anchor, title, subtitle, message, closeText,
                actionText, onAction);
    }
    public static PanelHandle infoDialog(View anchor, String title, String subtitle,
                                         View content, String closeText,
                                         String actionText, Runnable onAction) {
        return SoftUiDialogs.infoDialog(anchor, title, subtitle, content, closeText,
                actionText, onAction);
    }
    public static PanelHandle infoDialog(View anchor, String title, String subtitle,
                                         View content, String closeText,
                                         String actionText, int actionColor,
                                         Runnable onAction) {
        return SoftUiDialogs.infoDialog(anchor, title, subtitle, content, closeText,
                actionText, actionColor, onAction);
    }
    /** 把 Markdown（GitHub README / Release 更新日志风格）渲染为 SoftUi 主题风格的纵向视图。 */
    public static View markdownView(Context c, String markdown) {
        return SoftUiMarkdown.render(c, markdown);
    }
    /** Markdown 对话框：标题 + 渲染后的 Markdown 内容（官方滚动区）+ 单关闭按钮。 */
    public static PanelHandle markdownDialog(View anchor, String title, String markdown,
                                             String closeText) {
        return SoftUiDialogs.markdownDialog(anchor, title, null, markdown, closeText,
                null, 0, null);
    }
    /** Markdown 对话框：标题 + 副标题 + 渲染后的 Markdown 内容，可带主操作按钮。 */
    public static PanelHandle markdownDialog(View anchor, String title, String subtitle,
                                             String markdown, String closeText,
                                             String actionText, Runnable onAction) {
        return SoftUiDialogs.markdownDialog(anchor, title, subtitle, markdown, closeText,
                actionText, 0, onAction);
    }
    /** 同 {@link #markdownDialog(View, String, String, String, String, String, Runnable)}，actionColor 非 0 时主按钮使用危险操作样式。 */
    public static PanelHandle markdownDialog(View anchor, String title, String subtitle,
                                             String markdown, String closeText,
                                             String actionText, int actionColor,
                                             Runnable onAction) {
        return SoftUiDialogs.markdownDialog(anchor, title, subtitle, markdown, closeText,
                actionText, actionColor, onAction);
    }
    public static PanelHandle confirm(View anchor, String title, String message,
                                      String okText, String cancelText,
                                      ConfirmCb onConfirm) {
        return SoftUiDialogs.confirm(anchor, title, message, okText, cancelText, onConfirm);
    }
    public static PanelHandle confirm(View anchor, String title, String message,
                                      String okText, String cancelText,
                                      ConfirmCb onConfirm, ConfirmCb onCancel) {
        return SoftUiDialogs.confirm(anchor, title, message, okText, cancelText,
                onConfirm, onCancel);
    }
    /** 多选对话框结果回调。 */
    public interface MultiCb {
        void onResult(boolean[] checked);
    }
    /** 单选面板选项：标题 + 可选副标题；enabled=false 时置灰且不响应点击。 */
    public static final class ChoiceOption {
        public final String title;
        public final String subtitle;
        public final boolean enabled;
        public ChoiceOption(String title) { this(title, null, true); }
        public ChoiceOption(String title, String subtitle) { this(title, subtitle, true); }
        public ChoiceOption(String title, String subtitle, boolean enabled) {
            this.title = title;
            this.subtitle = subtitle;
            this.enabled = enabled;
        }
    }
    public static void singleChoiceDialog(final View anchor, String title,
                                          final String[] items, final int checked,
                                          final IntCb onPick) {
        SoftUiDialogs.singleChoiceDialog(anchor, title, items, checked, onPick);
    }
    public static void singleChoiceDialog(final View anchor, String title,
                                          final ChoiceOption[] options, final int checked,
                                          final IntCb onPick) {
        SoftUiDialogs.singleChoiceDialog(anchor, title, null, options, checked, onPick);
    }
    /** 单选面板：支持面板副标题、逐项副标题与禁用态（禁用项置灰且不响应点击）。 */
    public static void singleChoiceDialog(final View anchor, String title, String subtitle,
                                          final ChoiceOption[] options, final int checked,
                                          final IntCb onPick) {
        SoftUiDialogs.singleChoiceDialog(anchor, title, subtitle, options, checked, onPick);
    }
    public static void multiChoiceDialog(final View anchor, String title,
                                         final String[] items, final boolean[] checked,
                                         final MultiCb onResult) {
        SoftUiDialogs.multiChoiceDialog(anchor, title, items, checked, onResult);
    }
    /** 日期选择回调：month 为 1..12。 */
    public interface DateCb { void onDate(int year, int month, int day); }
    /** 时间选择回调：hour 0..23。 */
    public interface TimeCb { void onTime(int hour, int minute); }
    public static void datePickerDialog(Context c, int year, int month, int day,
                                        final DateCb cb) {
        SoftUiDialogs.datePickerDialog(c, year, month, day, cb);
    }
    public static void timePickerDialog(Context c, int hour, int minute, boolean is24Hour,
                                        final TimeCb cb) {
        SoftUiDialogs.timePickerDialog(c, hour, minute, is24Hour, cb);
    }
    public static android.widget.NumberPicker numberPicker(Context c, int min, int max,
                                                           int value, final IntCb cb) {
        return SoftUiDialogs.numberPicker(c, min, max, value, cb);
    }
    public interface PanelBuilder {
        void build(ViewGroup host, Context ctx, LinearLayout inner, android.widget.FrameLayout panel, Runnable dismiss);
    }

    /** 面板句柄：showPanel 返回，可关闭面板 / 控制点遮罩关闭 / 监听关闭完成。 */
    public interface PanelHandle {
        void dismiss();
        boolean isShowing();
        /** true 允许点击遮罩关闭；false 禁止。 */
        void setDismissOnScrim(boolean allow);
        /** 面板完全退场（或从窗口脱离）时回调一次。 */
        void setOnDismissListener(Runnable listener);
        /** 面板所在的遮罩容器视图（全屏 FrameLayout）。 */
        View getOverlayView();
    }
    /** 当前窗口是否存在已打开的 SoftUi 面板。 */
    public static boolean hasOpenPanel() { return SoftUiDialogs.hasOpenPanel(); }
    /** 关闭最上层 SoftUi 面板；有关闭返回 true（用于返回键优先关闭面板）。 */
    public static boolean dismissTopPanel() { return SoftUiDialogs.dismissTopPanel(); }
    public static PanelHandle showPanel(final View anchor, String title, float titleBottomMarginDp,
                                 final PanelBuilder builder) {
        return SoftUiDialogs.showPanel(anchor, title, titleBottomMarginDp, builder);
    }

    public static View segmentRow(Context c, String title, final String[] labels,
                                  int selected, final IntCb cb) {
        final SegmentedView seg = new SegmentedView(c, labels, selected, cb);
        LinearLayout line = hRow(c);
        line.setMinimumHeight(dp(c, ROW_H));
        if (title != null && title.length() > 0) {
            TextView tv = text(c, title, BODY_SIZE, TEXT_PRIMARY);
            line.addView(tv, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            line.addView(new View(c), new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                dp(c, 192f), dp(c, 32f));
        line.setClipChildren(false);
        line.setClipToPadding(false);
        line.addView(seg, slp);

        line.post(() -> {
            android.view.ViewParent p = line.getParent();
            while (p instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) p;
                g.setClipChildren(false);
                g.setClipToPadding(false);
                p = g.getParent();
            }
        });
        return line;
    }

    public interface IntCb { void run(int index); }


    static int darken(int color, float k) {
        int a = (color >>> 24) & 0xFF;
        int r = (int) (((color >> 16) & 0xFF) * k);
        int g = (int) (((color >> 8) & 0xFF) * k);
        int b = (int) ((color & 0xFF) * k);
        return (a << 24) | (clamp8(r) << 16) | (clamp8(g) << 8) | clamp8(b);
    }
    private static int clamp8(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }
    private static void cancelFoldAnim(View holder) {
        try {
            Object t = holder.getTag(FOLD_ANIM_TAG);
            if (t instanceof ValueAnimator) {
                ((ValueAnimator) t).cancel();
            }
            holder.setTag(FOLD_ANIM_TAG, null);
        } catch (Throwable ignored) {}
    }
    public static int measureContentHeight(View v) {
        try {
            int w = v.getWidth();
            if (w <= 0) {
                android.view.ViewParent p = v.getParent();
                w = (p instanceof View) ? ((View) p).getWidth() : 0;
            }
            if (w <= 0) {
                w = v.getContext().getResources().getDisplayMetrics().widthPixels;
            }
            int wSpec = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST);
            int hSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            v.measure(wSpec, hSpec);
            int h = v.getMeasuredHeight();
            return h > 0 ? h : 0;
        } catch (Throwable t) {
            return 0;
        }
    }
    public static Row toggle(Context c, String title, boolean checked,
                             Switch.OnChange cb, float extraDp) {
        return toggle(c, title, checked, cb, extraDp, true);
    }
    public static Row toggle(Context c, String title, boolean checked,
                             Switch.OnChange cb, float extraDp, boolean rowClickable) {
        Switch sw = new Switch(c);
        sw.setCheckedImmediate(checked);
        if (cb != null) sw.setOnChange(cb);
        Row r = new Row(c, title, sw, false);
        if (extraDp > 0f) r.indent(c, extraDp);
        if (rowClickable) r.setRowClickSwitch(sw);

        r.post(() -> {
            android.view.ViewParent p = r.getParent();
            while (p instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) p;
                g.setClipChildren(false);
                g.setClipToPadding(false);
                p = g.getParent();
            }
        });
        return r;
    }
    public static TextView group(Context c, String title) {
        TextView t = text(c, title, SUB_SIZE, TEXT_SECONDARY);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(c, SIDE + 4);
        lp.topMargin = dp(c, 14);
        lp.bottomMargin = dp(c, 6);
        t.setLayoutParams(lp);
        return t;
    }
    public static View group(Context c, String title, View action) {
        LinearLayout line = new LinearLayout(c);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lpl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpl.leftMargin = dp(c, SIDE + 4);
        lpl.rightMargin = dp(c, SIDE);
        lpl.topMargin = dp(c, 14);
        lpl.bottomMargin = dp(c, 6);
        line.setLayoutParams(lpl);
        TextView t = text(c, title, SUB_SIZE, TEXT_SECONDARY);
        line.addView(t, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (action != null) line.addView(action);
        return line;
    }
    public static Row link(Context c, String title, final OnClick cb) {
        TextView arrow = text(c, "›", BODY_SIZE + 4, TEXT_SECONDARY);
        Row r = new Row(c, title, arrow, false);
        markPressable(r);
        r.setOnClickListener(v -> { if (cb != null) cb.onClick(); });
        return r;
    }

    public static Row link(Context c, String title, int pressFillColor, final OnClick cb) {
        return link(c, title, cb).pressFill(pressFillColor);
    }
    public static TextView statusText(Context c, String s) {
        return text(c, s == null ? "" : s, SUB_SIZE, TEXT_SECONDARY);
    }
    public static void toast(Context c, String msg) {
        toast(c, msg, false);
    }
    public static void toast(Context c, String msg, boolean longDuration) {
        if (c == null || msg == null || msg.length() == 0) return;
        try {
            android.widget.Toast.makeText(c, msg,
                    longDuration ? android.widget.Toast.LENGTH_LONG
                                 : android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }
    /** 底部提示条（Snackbar）：约 2.5 秒后自动消失；anchor 传页面内任意视图即可。 */
    public static void snackbar(View anchor, String message) {
        snackbar(anchor, message, null, null);
    }
    /** 底部提示条：可带一个动作按钮（点击后执行 action 并关闭）。 */
    public static void snackbar(final View anchor, String message, final String actionLabel,
                                final OnClick action) {
        if (message == null) return;
        try {
            ViewGroup host = null;
            View v = anchor;
            while (v instanceof View) {
                if (v instanceof ViewGroup) host = (ViewGroup) v;
                android.view.ViewParent p = v.getParent();
                if (!(p instanceof View)) break;
                v = (View) p;
            }
            if (host == null) host = resolveHost(anchor);
            if (!(host instanceof android.widget.FrameLayout) && anchor != null) {
                View content = anchor.getRootView().findViewById(android.R.id.content);
                if (content instanceof ViewGroup) host = (ViewGroup) content;
            }
            if (host == null) {
                if (anchor != null) toast(anchor.getContext(), message);
                return;
            }
            final ViewGroup fhost = host;
            final View old = fhost.findViewWithTag("softui:snackbar");
            if (old != null) {
                try { fhost.removeView(old); } catch (Throwable ignored) {}
            }
            final Context ctx = fhost.getContext();
            // 外层容器画背景 / 毛玻璃 / 圆角裁切 / 投影（同对话框面板）；内层 LinearLayout 只放内容
            // 用 GlassBox（同 glass()）：它跳过 GlassView 子控件、先按内容（内层 bar）算自身高度，
            // 否则 LiveGlass 在 AT_MOST（wrap_content）下会取满可用高度，把提示条撑成满屏
            final android.widget.FrameLayout wrap = new SoftUiGlassKit.GlassBox(ctx);
            wrap.setTag("softui:snackbar");
            wrap.setClickable(true);
            wrap.setElevation(dp(ctx, 6f));
            wrap.setClipToOutline(true);
            wrap.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    int w = v.getWidth(), h = v.getHeight();
                    if (w <= 0 || h <= 0) { o.setEmpty(); return; }
                    o.setRoundRect(0, 0, w, h, Math.max(0f, dp(v.getContext(), RADIUS)));
                }
            });
            final LinearLayout bar = hRow(ctx);
            int ph = dp(ctx, PAD), pv = dp(ctx, 12f);
            bar.setPadding(ph, pv, ph, pv);
            bar.setClickable(true);
            // 与对话框面板 / 顶栏同一套毛玻璃：LiveGlass 采样页面滚动内容 + 壁纸；
            // 找不到可采样的滚动容器时退回主题 DIALOG_FILL 纯色背景
            final LiveGlass[] glassRef = new LiveGlass[1];
            final android.widget.ScrollView sample = scrollerOf(fhost);
            if (sample != null) {
                wrap.post(() -> {
                    try {
                        if (wrap.getParent() == null) return;
                        LiveGlass g = new LiveGlass(ctx, sample, BLUR_RADIUS, GLASS_TINT, RADIUS);
                        g.setClickable(false);
                        glassRef[0] = g;
                        wrap.addView(g, 0, new android.widget.FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT));
                        g.start();
                        g.doTick();
                    } catch (Throwable t2) {
                        reportError("SoftUi", "snackbar glass failed", t2);
                        wrap.setBackground(roundRect(DIALOG_FILL, RADIUS, ctx));
                    }
                });
            } else {
                wrap.setBackground(roundRect(DIALOG_FILL, RADIUS, ctx));
            }
            TextView msg = text(ctx, message, BODY_SIZE, TEXT_PRIMARY);
            msg.setMaxLines(3);
            msg.setEllipsize(android.text.TextUtils.TruncateAt.END);
            bar.addView(msg, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final Runnable dismiss = () -> {
                try {
                    if (wrap.getParent() == null) return;
                    wrap.animate().alpha(0f).translationY(dp(ctx, 12f)).setDuration(160)
                            .setUpdateListener(a -> {
                                LiveGlass g = glassRef[0];
                                if (g != null) g.doTick();
                            })
                            .withEndAction(() -> {
                                try { fhost.removeView(wrap); } catch (Throwable ignored) {}
                            }).start();
                } catch (Throwable ignored) {}
            };
            if (actionLabel != null && actionLabel.length() > 0) {
                TextView btn = text(ctx, actionLabel, BODY_SIZE, ACCENT);
                btn.setTypeface(btn.getTypeface(), android.graphics.Typeface.BOLD);
                android.graphics.drawable.StateListDrawable bsl =
                        new android.graphics.drawable.StateListDrawable();
                bsl.addState(new int[]{android.R.attr.state_pressed},
                        roundRect(BTN_SUBTLE_PRESS, RADIUS, ctx));
                bsl.addState(new int[]{}, roundRect(0x00000000, RADIUS, ctx));
                btn.setBackground(bsl);
                btn.setClickable(true);
                btn.setFocusable(true);
                int bh = dp(ctx, 10f), bv = dp(ctx, 6f);
                btn.setPadding(bh, bv, bh, bv);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                blp.leftMargin = dp(ctx, 8f);
                btn.setOnClickListener(x -> {
                    dismiss.run();
                    if (action != null) {
                        try { action.onClick(); } catch (Throwable ignored) {}
                    }
                });
                bar.addView(btn, blp);
            }
            bar.setOnClickListener(x -> dismiss.run());
            wrap.addView(bar, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            wrap.setOnClickListener(x -> dismiss.run());
            android.widget.FrameLayout.LayoutParams lp =
                    new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.BOTTOM;
            lp.leftMargin = dp(ctx, SIDE);
            lp.rightMargin = dp(ctx, SIDE);
            lp.bottomMargin = navBarH(ctx) + dp(ctx, 16f);
            fhost.addView(wrap, lp);
            wrap.setAlpha(0f);
            wrap.setTranslationY(dp(ctx, 16f));
            wrap.animate().alpha(1f).translationY(0f).setDuration(180)
                    .setUpdateListener(a -> {
                        LiveGlass g = glassRef[0];
                        if (g != null) g.doTick();
                    }).start();
            wrap.postDelayed(dismiss, 2600L);
        } catch (Throwable t) {
            reportError("SoftUi", "snackbar failed", t);
        }
    }
    /** 按钮样式：主按钮（强调色填充、白字）。 */
    public static final int BUTTON_PRIMARY = 0;
    /** 按钮样式：次按钮（浅色填充、强调色文字）。 */
    public static final int BUTTON_SECONDARY = 1;
    /** 按钮样式：文字按钮（无填充、强调色文字）。 */
    public static final int BUTTON_PLAIN = 2;
    /** 按钮样式：危险操作（浅色填充、红字）。 */
    public static final int BUTTON_DESTRUCTIVE = 3;
    /** 危险操作色。 */
    public static final int DESTRUCTIVE = 0xFFFF3B30;
    /** 通用按钮（默认主按钮样式）。返回 TextView，可继续 setEnabled() / setText()。 */
    public static TextView button(Context c, String label, final OnClick cb) {
        return button(c, label, BUTTON_PRIMARY, cb);
    }
    /** 通用按钮：style 取 {@link #BUTTON_PRIMARY} / {@link #BUTTON_SECONDARY} / {@link #BUTTON_PLAIN}。 */
    public static TextView button(Context c, String label, int style, final OnClick cb) {
        final boolean primary = style == BUTTON_PRIMARY;
        final boolean plain = style == BUTTON_PLAIN;
        final boolean destructive = style == BUTTON_DESTRUCTIVE;
        final int fg = destructive ? DESTRUCTIVE : ACCENT;
        final int normalFill = primary ? ACCENT : (plain ? 0x00000000 : BTN_SUBTLE);
        final int pressedFill = primary ? darken(ACCENT, 0.85f) : BTN_SUBTLE_PRESS;
        final int disabledFill = primary ? DISABLED_ACCENT
                : (plain ? 0x00000000 : (DARK ? 0x0DFFFFFF : 0x0A000000));
        // 圆角与 Card 等其它控件统一（RADIUS），毛玻璃化后不会和相邻面板圆角不一致而显得突兀
        final float radiusDp = RADIUS;
        android.graphics.drawable.StateListDrawable sl =
                new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{-android.R.attr.state_enabled},
                roundRect(disabledFill, radiusDp, c));
        sl.addState(new int[]{android.R.attr.state_pressed},
                roundRect(pressedFill, radiusDp, c));
        sl.addState(new int[]{android.R.attr.state_focused},
                roundRect(pressedFill, radiusDp, c));
        sl.addState(new int[]{}, roundRect(normalFill, radiusDp, c));
        TextView b = text(c, label == null ? "" : label, BODY_SIZE,
                primary ? 0xFFFFFFFF : fg);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{primary ? 0x99FFFFFF : (destructive ? 0x66FF3B30 : DISABLED_ACCENT),
                        primary ? 0xFFFFFFFF : fg}));
        b.setBackground(sl);
        int ph = dp(c, 20f), pv = dp(c, 11f);
        b.setPadding(ph, pv, ph, pv);
        b.setMinHeight(dp(c, 44f));
        b.setMinWidth(dp(c, 72f));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(v -> { if (cb != null) cb.onClick(); });
        return b;
    }
    /** 带图标的通用按钮：icon 显示在文字左侧（18dp）。 */
    public static TextView button(Context c, String label,
                                  android.graphics.drawable.Drawable icon, int style,
                                  final OnClick cb) {
        TextView b = button(c, label, style, cb);
        setIcon(b, icon, 18);
        return b;
    }
    /** 给 TextView 设置左侧图标（默认 18dp）；icon 传 null 清除图标。 */
    public static void setIcon(TextView tv, android.graphics.drawable.Drawable icon,
                               int sizeDp) {
        if (tv == null) return;
        if (icon == null) {
            tv.setCompoundDrawablesRelative(null, null, null, null);
            return;
        }
        int s = dp(tv.getContext(), sizeDp > 0 ? sizeDp : 18f);
        icon.setBounds(0, 0, s, s);
        tv.setCompoundDrawablesRelative(icon, null, null, null);
        tv.setCompoundDrawablePadding(dp(tv.getContext(), 6f));
    }
    /** 角标（小胶囊，默认红底白字）。 */
    public static TextView badge(Context c, String text) {
        return badge(c, text, 0xFFFF3B30);
    }
    /** 角标（自定义底色）。 */
    public static TextView badge(Context c, String text, int bgColor) {
        TextView b = text(c, text == null ? "" : text, SUB_SIZE - 1f, 0xFFFFFFFF);
        b.setBackground(roundRect(bgColor, 11f, c));
        b.setMinWidth(dp(c, 20f));
        b.setMinHeight(dp(c, 20f));
        b.setPadding(dp(c, 6f), 0, dp(c, 6f), 0);
        b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        return b;
    }
    /** 水平分割线（左右留边距，0.5dp）。 */
    public static View divider(Context c) {
        View d = new View(c);
        d.setBackgroundColor(DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.5f)));
        lp.leftMargin = dp(c, SIDE);
        lp.rightMargin = dp(c, SIDE);
        d.setLayoutParams(lp);
        return d;
    }
    /** 空状态占位视图：居中标题 + 可选说明。 */
    public static View emptyState(Context c, String title, String subtitle) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(dp(c, 180f));
        box.setPadding(dp(c, SIDE), dp(c, PAD), dp(c, SIDE), dp(c, PAD));
        TextView t1 = text(c, title == null ? "" : title, BODY_SIZE, TEXT_SECONDARY);
        t1.setGravity(Gravity.CENTER);
        box.addView(t1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (subtitle != null && subtitle.length() > 0) {
            TextView t2 = text(c, subtitle, SUB_SIZE, TEXT_SECONDARY);
            t2.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.topMargin = dp(c, 6f);
            box.addView(t2, lp2);
        }
        return box;
    }
    public static Row action(Context c, String title, View right, final OnClick cb) {
        Row r = new Row(c, title, right, false);
        markPressable(r);
        r.setOnClickListener(v -> { if (cb != null) cb.onClick(); });
        return r;
    }
    public static View actionArrowBlock(Context c, String title, String subtitle, final OnClick cb) {
        LinearLayout line = hRow(c);
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(c, title == null ? "" : title, BODY_SIZE, TEXT_PRIMARY);
        t1.setSingleLine(true);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (subtitle != null && subtitle.length() > 0) {
            TextView t2 = text(c, subtitle, SUB_SIZE, TEXT_SECONDARY);
            t2.setSingleLine(false);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.topMargin = dp(c, 2f);
            texts.addView(t2, lp2);
        }
        line.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = text(c, "›", BODY_SIZE + 4, TEXT_SECONDARY);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = dp(c, 6f);
        line.addView(arrow, alp);
        LinearLayout outer = new LinearLayout(c);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setMinimumHeight(dp(c, ROW_H));
        outer.setGravity(Gravity.CENTER_VERTICAL);
        outer.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        markPressable(outer);
        outer.setOnClickListener(v -> { if (cb != null) cb.onClick(); });
        return outer;
    }
    /** 带图标的可点击信息行：图标 + 标题 / 副标题 + 右箭头。 */
    public static View iconRow(Context c, android.graphics.drawable.Drawable icon,
                               String title, String subtitle, final OnClick cb) {
        LinearLayout line = hRow(c);
        line.setMinimumHeight(dp(c, ROW_H));
        if (icon != null) {
            int s = dp(c, 24f);
            icon.setBounds(0, 0, s, s);
            android.widget.ImageView iv = new android.widget.ImageView(c);
            iv.setImageDrawable(icon);
            iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(s, s);
            ilp.rightMargin = dp(c, 12f);
            line.addView(iv, ilp);
        }
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(c, title == null ? "" : title, BODY_SIZE, TEXT_PRIMARY);
        t1.setSingleLine(true);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (subtitle != null && subtitle.length() > 0) {
            TextView t2 = text(c, subtitle, SUB_SIZE, TEXT_SECONDARY);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.topMargin = dp(c, 2f);
            texts.addView(t2, lp2);
        }
        line.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = text(c, "›", BODY_SIZE + 4, TEXT_SECONDARY);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = dp(c, 6f);
        line.addView(arrow, alp);
        markPressable(line);
        line.setOnClickListener(v -> { if (cb != null) cb.onClick(); });
        return line;
    }
    public static Row actionArrow(Context c, String title, View right, final OnClick cb) {
        LinearLayout wrap = hRow(c);
        if (right != null) wrap.addView(right);
        TextView arrow = text(c, "›", BODY_SIZE + 4, TEXT_SECONDARY);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = dp(c, 6f);
        wrap.addView(arrow, alp);
        Row r = new Row(c, title, wrap, false);
        markPressable(r);
        r.setOnClickListener(v -> { if (cb != null) cb.onClick(); });
        return r;
    }
    public static View info(Context c, String title, String value) {
        TextView v = text(c, value == null ? "" : value, SUB_SIZE, TEXT_SECONDARY);
        return new Row(c, title, v, false);
    }
    public static View infoBlock(Context c, String title, String subtitle) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setMinimumHeight(dp(c, ROW_H));
        col.setGravity(Gravity.CENTER_VERTICAL);
        TextView t1 = text(c, title == null ? "" : title, BODY_SIZE, TEXT_PRIMARY);
        col.addView(t1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (subtitle != null && subtitle.length() > 0) {
            TextView t2 = text(c, subtitle, SUB_SIZE, TEXT_SECONDARY);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.topMargin = dp(c, 2f);
            col.addView(t2, lp2);
        }
        return col;
    }
    public static View infoBlock(Context c, String title, String subtitle, final OnClick cb) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setMinimumHeight(dp(c, ROW_H));
        col.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout line = hRow(c);
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(c, title == null ? "" : title, BODY_SIZE, TEXT_PRIMARY);
        texts.addView(t1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (subtitle != null && subtitle.length() > 0) {
            TextView t2 = text(c, subtitle, SUB_SIZE, TEXT_SECONDARY);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.topMargin = dp(c, 2f);
            texts.addView(t2, lp2);
        }
        line.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = text(c, "›", BODY_SIZE + 4, TEXT_SECONDARY);
        line.addView(arrow);
        col.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        col.setClickable(true);
        col.setFocusable(true);
        markPressable(col);
        col.setOnClickListener(v -> { if (cb != null) cb.onClick(); });
        return col;
    }
    public static View infoSub(Context c, String title, String subtitle, View right) {
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(c, title == null ? "" : title, BODY_SIZE, TEXT_PRIMARY);
        t1.setSingleLine(true);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(t1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (subtitle != null && subtitle.length() > 0) {
            TextView t2 = text(c, subtitle, SUB_SIZE, TEXT_SECONDARY);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.topMargin = dp(c, 2f);
            texts.addView(t2, lp2);
        }
        LinearLayout line = hRow(c);
        line.setMinimumHeight(dp(c, ROW_H));
        line.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) line.addView(right);
        return line;
    }
    public interface OnClick { void onClick(); }
    public static View slider(Context c, String title, float value,
                              float min, float max, final String unit,
                              Slider.OnChange cb) {
        return slider(c, title, value, min, max, unit, 0f, cb);
    }
    public static View slider(Context c, String title, float value,
                              float min, float max, final String unit,
                              final float step, Slider.OnChange cb) {
        LinearLayout right = hRow(c);
        final Slider sl = new Slider(c, value, min, max);
        if (step > 0f) sl.setStep(step);
        final TextView val = text(c, fmt(sl.getValue()) + (unit == null ? "" : unit),
                SUB_SIZE, TEXT_SECONDARY);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.rightMargin = dp(c, 8);
        right.addView(val, vlp);
        sl.attachValueLabel(val, unit);
        sl.setOnChange(cb);
        right.addView(sl);
        Row row = new Row(c, title, right, false);

        row.post(() -> {
            android.view.ViewParent p = row.getParent();
            while (p instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) p;
                g.setClipChildren(false);
                g.setClipToPadding(false);
                p = g.getParent();
            }
        });
        return row;
    }
    static String fmt(float v) {
        if (v == (long) v) return String.valueOf((long) v);
        return String.valueOf(Math.round(v));
    }
    /** 系统返回句柄：{@link #unregister()} 取消注册。 */
    public interface BackHandle { void unregister(); }

    /** 预测返回（Android 14+ 系统手势）进度回调，progress 取值 0..1。 */
    public interface BackAnim {
        void onBackStarted();
        void onBackProgressed(float progress);
        /** API 34+ 带滑动边缘（0=左边缘向右滑，1=右边缘向左滑）；默认忽略边缘。 */
        default void onBackStarted(int swipeEdge) { onBackStarted(); }
        default void onBackProgressed(float progress, int swipeEdge) {
            onBackProgressed(progress);
        }
        /** API 34+ 同时带手指坐标 touchX（px，未知时为负）；默认忽略。 */
        default void onBackProgressed(float progress, int swipeEdge, float touchX) {
            onBackProgressed(progress, swipeEdge);
        }
        void onBackCancelled();
        /** 手势完成、即将执行返回动作。 */
        void onBackInvoked();
        /**
         * 手势完成后的收尾：默认立即执行 invoke；需要先播完退出动画时可重写此方法，
         * 在动画结束时再调用 invoke（invoke 内会触发业务返回回调）。
         */
        default void onBackInvoked(Runnable invoke) {
            onBackInvoked();
            if (invoke != null) invoke.run();
        }
    }

    private static final BackHandle NOOP_BACK_HANDLE = () -> {};

    /** 从 Context 中取出 Activity（自动解包 ContextWrapper）。 */
    public static android.app.Activity findActivity(Context c) {
        Context cur = c;
        while (cur != null) {
            if (cur instanceof android.app.Activity) return (android.app.Activity) cur;
            if (cur instanceof android.content.ContextWrapper) {
                Context base = ((android.content.ContextWrapper) cur).getBaseContext();
                if (base == cur) break;
                cur = base;
            } else {
                break;
            }
        }
        return null;
    }

    /**
     * 把系统返回绑定到 onBack（用于带返回按钮的页面）：
     * API 33+ 走 OnBackInvokedDispatcher（不依赖 AndroidX），API 34+ 同时接收预测返回进度并
     * 默认对 view 做跟手水平滑动（完成时补完滑出动画再执行回调）；低版本需 Activity 继承
     * {@link #BackActivity}。
     * view 从窗口 detach 时自动注销。
     */
    public static BackHandle bindBack(final View view, final OnClick onBack) {
        return bindBack(view, null, onBack);
    }

    /**
     * 同 {@link #bindBack(View, OnClick)}，可自定义预测返回进度动画（API 34+）；
     * anim 传 null 时使用对 view 的默认跟手水平滑动过渡。
     */
    public static BackHandle bindBack(final View view, final BackAnim anim,
                                      final OnClick onBack) {
        if (view == null) return NOOP_BACK_HANDLE;
        final android.app.Activity act = findActivity(view.getContext());
        if (act == null) return NOOP_BACK_HANDLE;
        final BackAnim effAnim = anim != null ? anim : viewBackAnim(view);
        final BackHandle raw;
        if (act instanceof BackActivity) {
            raw = ((BackActivity) act).registerBack(onBack, effAnim);
        } else if (android.os.Build.VERSION.SDK_INT >= 33) {
            raw = registerDispatcherBack(act, effAnim, onBack);
        } else {
            SoftUi.diag("bindBack: API<33 且 Activity 未继承 SoftUi.BackActivity，无法接管系统返回");
            return NOOP_BACK_HANDLE;
        }
        if (raw == null) return NOOP_BACK_HANDLE;
        final boolean[] done = {false};
        final BackHandle handle = () -> {
            if (done[0]) return;
            done[0] = true;
            try { raw.unregister(); } catch (Throwable ignored) {}
        };
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) {
                handle.unregister();
                v.removeOnAttachStateChangeListener(this);
            }
        });
        return handle;
    }

    private static BackHandle registerDispatcherBack(final android.app.Activity act,
                                                      final BackAnim anim,
                                                      final OnClick onBack) {
        if (android.os.Build.VERSION.SDK_INT < 33) return null;
        try {
            final android.window.OnBackInvokedDispatcher dispatcher =
                    act.getWindow().getOnBackInvokedDispatcher();
            if (dispatcher == null) return null;
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                final android.window.OnBackAnimationCallback cb =
                        new android.window.OnBackAnimationCallback() {
                            @Override public void onBackStarted(android.window.BackEvent e) {
                                // 弹窗面板打开时，返回手势归面板，页面不再跟手位移（否则页面与面板「打架」）
                                if (SoftUi.hasOpenPanel()) return;
                                if (anim != null) anim.onBackStarted(e.getSwipeEdge());
                            }
                            @Override public void onBackProgressed(android.window.BackEvent e) {
                                if (SoftUi.hasOpenPanel()) return;
                                if (anim != null) {
                                    anim.onBackProgressed(e.getProgress(), e.getSwipeEdge(), e.getTouchX());
                                }
                            }
                            @Override public void onBackCancelled() {
                                if (SoftUi.hasOpenPanel()) return;
                                if (anim != null) anim.onBackCancelled();
                            }
                            @Override public void onBackInvoked() {
                                if (anim != null) {
                                    anim.onBackInvoked(() -> { if (onBack != null) onBack.onClick(); });
                                } else if (onBack != null) {
                                    onBack.onClick();
                                }
                            }
                        };
                dispatcher.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
                return () -> {
                    try { dispatcher.unregisterOnBackInvokedCallback(cb); } catch (Throwable ignored) {}
                };
            }
            final android.window.OnBackInvokedCallback cb =
                    new android.window.OnBackInvokedCallback() {
                        @Override public void onBackInvoked() {
                            if (anim != null) {
                                anim.onBackInvoked(() -> { if (onBack != null) onBack.onClick(); });
                            } else if (onBack != null) {
                                onBack.onClick();
                            }
                        }
                    };
            dispatcher.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            return () -> {
                try { dispatcher.unregisterOnBackInvokedCallback(cb); } catch (Throwable ignored) {}
            };
        } catch (Throwable t) {
            reportError("SoftUi", "registerDispatcherBack failed", t);
            return null;
        }
    }


    // ==== 景深 / 页面过渡（实现见 SoftUiDepth） ====
    /**
     * 登记位于上层二级页面下方的页面（如首页根视图），作为动画期间毛玻璃背景（类似弹窗玻璃）的采样源；
     * 底层页面不再缩放，仅在动画期间压暗。通常在底层 Activity 的 onResume 调用；传 null 清除登记。
     */
    public static void setUnderlay(final View v) { SoftUiDepth.setUnderlay(v); }
    /** 二级页面进入动画（右侧滑入 + 景深），可打断。 */
    public static void slideIn(final View page) { SoftUiDepth.slideIn(page); }
    /** 二级页面退出动画（向右滑出 + 景深），结束后执行 end。 */
    public static void slideOut(final View page, final Runnable end) { SoftUiDepth.slideOut(page, end); }
    /** Activity 销毁时清理景深动画与下层模糊覆盖层（由 BackActivity 调用）。 */
    static void onActivityDestroyed(final android.app.Activity a) { SoftUiDepth.onActivityDestroyed(a); }
    /** 一级页面 onPause 时预抓窗口快照（由 BackActivity 调用）。 */
    static void onActivityPaused(final android.app.Activity a) { SoftUiDepth.onActivityPaused(a); }
    /** 默认预测返回过渡（由 bindBack 使用）。 */
    private static BackAnim viewBackAnim(final View v) { return SoftUiDepth.viewBackAnim(v); }

    /**
     * 带预测返回（Predictive Back）支持的 Activity 基类（不依赖 AndroidX）。
     * API 33+ 通过 OnBackInvokedDispatcher 接管系统返回，API 34+ 接收手势进度并对内容做
     * 水平跟手滑动过渡；API &lt; 33 走 onBackPressed()。
     * 需在 AndroidManifest 的 application 上设置 android:enableOnBackInvokedCallback="true"。
     */
    /** 顶栏返回按钮（自绘「‹」、带按压态与无障碍文案）。 */
    /** 顶栏返回按钮（默认无障碍文案「返回」）。 */
    public static BackButton backButton(Context c, OnClick cb) {
        return new BackButton(c, "返回", cb);
    }
    /** 顶栏返回按钮（自定义无障碍文案）。 */
    public static BackButton backButton(Context c, String contentDescription, OnClick cb) {
        return new BackButton(c, contentDescription, cb);
    }
    public static android.widget.FrameLayout headerF(Context c, String title, final View sample) {
        return headerF(c, title, sample, statusBarH(c), null);
    }
    public static android.widget.FrameLayout headerF(Context c, String title, final View sample,
                                                     int padTop) {
        return headerF(c, title, sample, padTop, null);
    }
    /**
     * 顶栏（毛玻璃标题栏）。{@code left} 可传 {@link #backButton(Context, OnClick)} 等左侧控件
     * （按 44x44dp 放置在左下角，标题自动右移避让）；传 null 与旧行为一致。
     */
    public static android.widget.FrameLayout headerF(Context c, String title, final View sample,
                                                     int padTop, final View left) {
        final android.widget.FrameLayout bar = new android.widget.FrameLayout(c);
        bar.setClickable(false);
        bar.setFocusable(false);
        bar.setWillNotDraw(false);
        bar.setBackgroundColor(0x00000000);
        final android.widget.FrameLayout inner = new android.widget.FrameLayout(c);
        inner.setPadding(0, padTop, 0, 0);
        bar.addView(inner, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        if (left != null) {
            android.widget.FrameLayout.LayoutParams blp =
                    new android.widget.FrameLayout.LayoutParams(dp(c, 44f), dp(c, 44f));
            blp.gravity = Gravity.BOTTOM | Gravity.START;
            blp.leftMargin = dp(c, SIDE - 12f);
            blp.bottomMargin = dp(c, 4f);
            inner.addView(left, blp);
        }
        TextView t = text(c, title, TITLE_SIZE, TEXT_PRIMARY);
        android.widget.FrameLayout.LayoutParams tlp =
                new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.BOTTOM | Gravity.START;
        tlp.leftMargin = dp(c, left != null ? SIDE + 24f : SIDE);
        tlp.bottomMargin = dp(c, 10);
        inner.addView(t, tlp);
        t.setTag("softui:title");
        if (HEADER_LINE_H > 0f) {
            View line = new View(c);
            line.setBackgroundColor(HEADER_LINE_COLOR);
            android.widget.FrameLayout.LayoutParams llp =
                    new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(c, HEADER_LINE_H));
            llp.gravity = Gravity.BOTTOM;
            bar.addView(line, llp);
        }
        bar.post(() -> {
            try {
                blurBehind(bar, sample, HEADER_BLUR, true);
                bar.setBackgroundColor(0x00000000);
                if (diagEnabled()) {
                    SoftUi.diag("header.post: 毛玻璃（壁纸+内容）"
                            + " bar=" + bar.getWidth() + "x" + bar.getHeight()
                            + " children=" + bar.getChildCount());
                }
            } catch (Throwable t2) {
                if (diagEnabled()) SoftUi.diag("header.post 失败: " + t2);
            }
        });
        return bar;
    }
    public static View scrollingScreen(Context c, String title) {
        return scrollingScreen(c, title, (android.graphics.Bitmap) null, (View) null);
    }
    public static View scrollingScreen(Context c, String title,
                                       android.graphics.Bitmap bg) {
        return scrollingScreen(c, title, bg, (View) null);
    }
    /** 带顶栏返回按钮的页面壳（无壁纸背景）。 */
    public static View scrollingScreen(Context c, String title, OnClick onBack) {
        return scrollingScreen(c, title, null, backButton(c, onBack));
    }
    /** 带顶栏返回按钮的页面壳（可选壁纸背景）。 */
    public static View scrollingScreen(Context c, String title,
                                       android.graphics.Bitmap bg, OnClick onBack) {
        return scrollingScreen(c, title, bg, backButton(c, onBack));
    }
    private static View scrollingScreen(Context c, String title,
                                        final android.graphics.Bitmap bg, final View left) {
        final android.widget.FrameLayout shell = new android.widget.FrameLayout(c);
        shell.setBackgroundColor(CANVAS);
        if (bg != null && !bg.isRecycled()) {
            BackdropView backdrop = new BackdropView(c);
            backdrop.setBitmap(bg);
            shell.addView(backdrop, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        final int sbh = statusBarH(c);
        final LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(c, SIDE), sbh + dp(c, HEADER_H) + dp(c, HEADER_GAP),
                dp(c, SIDE), dp(c, SIDE));
        content.setClipToPadding(true);
        final android.widget.ScrollView sc = new android.widget.ScrollView(c);
        sc.setVerticalScrollBarEnabled(false);
        sc.setFillViewport(false);
        sc.setClickable(true);
        sc.setFocusable(true);
        sc.addView(content, new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(sc, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        final int basePadBottom = dp(c, SIDE);
        sc.setOnApplyWindowInsetsListener((v2, insets) -> {
            int ime = 0;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                try { ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom; } catch (Throwable ignored) {}
            }

            int extra = 0;
            try {
                Object ex = content.getTag(EXTRA_PAD_TAG);
                if (ex instanceof Integer) extra = (Integer) ex;
            } catch (Throwable ignored) {}
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(),
                    content.getPaddingRight(), basePadBottom + extra + ime);
            return insets;
        });
        sc.post(() -> { try { sc.requestApplyInsets(); } catch (Throwable ignored) {} });
        final android.widget.FrameLayout bar = headerF(c, title, sc, sbh, left);
        android.widget.FrameLayout.LayoutParams blp =
                new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        sbh + dp(c, HEADER_H));
        blp.gravity = Gravity.TOP;
        shell.addView(bar, blp);
        if (diagEnabled()) {
            SoftUi.diag("scrollingScreen 构建: HEADER_H(dp)=" + HEADER_H
                    + " statusBar(px)=" + sbh
                    + " padTop(px)=" + (sbh + dp(c, HEADER_H) + dp(c, HEADER_GAP))
                    + " headerH(px)=" + (sbh + dp(c, HEADER_H))
                    + " gap(px)=" + dp(c, HEADER_GAP));
        }
        return shell;
    }
    public static LinearLayout contentOf(View scrollingScreen) {
        if (scrollingScreen instanceof android.view.ViewGroup) {
            android.view.ViewGroup shell = (android.view.ViewGroup) scrollingScreen;
            for (int i = 0; i < shell.getChildCount(); i++) {
                View ch = shell.getChildAt(i);
                if (ch instanceof android.widget.ScrollView) {
                    android.widget.ScrollView sc = (android.widget.ScrollView) ch;
                    if (sc.getChildCount() > 0
                            && sc.getChildAt(0) instanceof LinearLayout) {
                        return (LinearLayout) sc.getChildAt(0);
                    }
                }
            }
        }
        return null;
    }
    public interface OnTab { void onTab(int index); }
    public static void attachFooter(View shell, TabBar bar, float heightDp) {
        if (!(shell instanceof android.widget.FrameLayout) || bar == null) return;
        android.widget.FrameLayout fl = (android.widget.FrameLayout) shell;
        Context c = bar.getContext();
        int nav = navBarH(c);
        bar.setBottomInset(nav);
        if (HEADER_LINE_H > 0f) {
            View line = new View(c);
            line.setBackgroundColor(HEADER_LINE_COLOR);
            android.widget.FrameLayout.LayoutParams llp =
                    new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(c, HEADER_LINE_H));
            llp.gravity = Gravity.TOP;
            bar.addView(line, llp);
        }
        int h = dp(c, heightDp) + nav;
        fl.addView(bar, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h, Gravity.BOTTOM));
        final LinearLayout content = contentOf(shell);
        if (content != null) {

            content.setTag(EXTRA_PAD_TAG, h);
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(),
                    content.getPaddingRight(), h + dp(c, SIDE));
            android.widget.ScrollView sc0 = scrollerOf(shell);
            if (sc0 != null) sc0.post(() -> { try { sc0.requestApplyInsets(); } catch (Throwable ignored) {} });
        }
        android.widget.ScrollView sc = scrollerOf(shell);
        if (sc != null) blurBehind(bar, sc, HEADER_BLUR, true);
    }
    public static android.widget.ScrollView scrollerOf(View shell) {
        return scrollerOf(shell, 0);
    }
    private static android.widget.ScrollView scrollerOf(View shell, int depth) {
        if (depth > 8 || !(shell instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) shell;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch instanceof android.widget.ScrollView) {
                return (android.widget.ScrollView) ch;
            }
        }
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            android.widget.ScrollView r = scrollerOf(ch, depth + 1);
            if (r != null) return r;
        }
        return null;
    }
    public static void scrollToTop(View shell) {
        android.widget.ScrollView sc = scrollerOf(shell);
        if (sc != null) sc.scrollTo(0, 0);
    }

    public static int scrollY(View shell) {
        android.widget.ScrollView sc = scrollerOf(shell);
        return sc != null ? sc.getScrollY() : 0;
    }

    public static void scrollToY(View shell, int y) {
        android.widget.ScrollView sc = scrollerOf(shell);
        if (sc != null) sc.scrollTo(0, Math.max(0, y));
    }
    public static void setTitle(View root, String title) {
        if (root == null || title == null) return;
        View t = root.findViewWithTag("softui:title");
        if (t instanceof TextView) ((TextView) t).setText(title);
    }
    public static void refreshGlass() {
        GlassSync.refresh();
    }
    static int blend(int c1, int c2, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = (int) (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * t);
        int r = (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t);
        int g = (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t);
        int b = (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t);
        return Color.argb(a, r, g, b);
    }
    /** 自 anchor 向上找第一个可承载 overlay 的 ViewGroup（snackbar / 对话框共用）。 */
    static ViewGroup resolveHost(View anchor) {
        if (anchor instanceof ViewGroup) return (ViewGroup) anchor;
        if (anchor != null) {
            android.view.ViewParent p = anchor.getParent();
            while (p != null) {
                if (p instanceof ViewGroup) return (ViewGroup) p;
                p = p.getParent();
            }
        }
        return null;
    }
}
