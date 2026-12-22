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
    private static volatile String sDialogOkLabel = "确定";
    private static volatile String sDialogCancelLabel = "取消";
    private static volatile String sDialogCloseLabel = "关闭";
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

    private static LinearLayout hRow(Context c) {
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
        showPanel(anchor, title, 16f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                LinearLayout line = hRow(ctx);
                final View preview = new View(ctx);
                final android.graphics.drawable.GradientDrawable pv =
                        roundRect(0xFF000000 | (initialRgb & 0xFFFFFF), 12f, INPUT_STROKE, 1f, ctx);
                preview.setBackground(pv);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(ctx, 48f), dp(ctx, 48f));
                plp.rightMargin = dp(ctx, 12f);
                line.addView(preview, plp);

                final android.widget.EditText et = buildInput(ctx, BODY_SIZE + 4f);
                et.setText(String.format("%06X", initialRgb & 0xFFFFFF));
                et.setGravity(Gravity.CENTER);
                et.setHint("RRGGBB");
                et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                        | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
                et.setFilters(new android.text.InputFilter[]{
                        new android.text.InputFilter.LengthFilter(7),
                        new android.text.InputFilter() {
                            @Override public CharSequence filter(CharSequence src, int st, int en,
                                                                 android.text.Spanned dst, int dstart, int dend) {
                                StringBuilder sb = new StringBuilder();
                                for (int i2 = st; i2 < en; i2++) {
                                    char ch = Character.toUpperCase(src.charAt(i2));
                                    if ((ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F') || ch == '#') sb.append(ch);
                                }
                                return sb.toString();
                            }
                        }
                });
                line.addView(et, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams lnlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lnlp.bottomMargin = dp(ctx, 12f);
                inner.addView(line, lnlp);

                final int[] result = { initialRgb & 0xFFFFFF, 0 };
                final java.util.function.Consumer<String> eval = raw0 -> {
                    String raw = raw0.trim();
                    if (raw.startsWith("#")) raw = raw.substring(1);
                    if (raw.length() == 6) {
                        try {
                            int rgb = (int) Long.parseLong(raw, 16) & 0xFFFFFF;
                            result[0] = rgb; result[1] = 1;
                            pv.setColor(0xFF000000 | rgb);
                            preview.setBackground(pv);
                            return;
                        } catch (Throwable ignored) {}
                    }
                    result[1] = 0;
                    pv.setColor(0xFF9E9E9E);
                    preview.setBackground(pv);
                };
                et.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s2, int a, int b, int c2) {}
                    @Override public void onTextChanged(CharSequence s2, int a, int b, int c2) {}
                    @Override public void afterTextChanged(android.text.Editable s2) { eval.accept(s2.toString()); }
                });

                addDialogButtons(ctx, inner, sDialogCancelLabel, sDialogOkLabel, dismiss, null, () -> {
                    try { eval.accept(et.getText().toString()); } catch (Throwable ignored) {}
                    if (result[1] == 1 && cb != null) cb.onColor(result[0], true);
                });
                et.postDelayed(new Runnable() {
                    @Override public void run() {
                        try {
                            et.requestFocus();
                            et.setSelection(et.getText().length());
                            android.view.inputmethod.InputMethodManager imm =
                                    (android.view.inputmethod.InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                            if (imm != null) imm.showSoftInput(et, 0); // 0 = SHOW_IMPLICIT（已废弃常量）
                        } catch (Throwable ignored) {}
                    }
                }, 260);
            }
        });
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
    // ==== 控件毛玻璃（v1.3.8）：直接复用既有 StaticGlass / Card.enableGlass 的毛玻璃逻辑 ====
    static final int GLASS_TAG = 0x7F00B1F1;

    /**
     * 给控件开启毛玻璃背景（复用 StaticGlass：采样壁纸 + RenderEffect 模糊 + GlassDrawable 着色/描边）。
     * Card 走既有 enableGlass；其余控件（按钮/输入框/角标…）包一层 GlassBox 毛玻璃容器。
     * 返回代表该控件的视图（可能是包装容器）；无法处理时返回原视图。
     */
    public static View glass(View v) { return glass(v, GLASS_BLUR_DP); }

    /** 给控件开启毛玻璃背景（指定模糊半径 dp）。 */
    public static View glass(View v, float blurDp) {
        if (v == null) return null;
        if (v instanceof GlassView || v instanceof BackdropView) return v;
        try { if (v.getTag(GLASS_TAG) != null) return v; } catch (Throwable ignored) {}
        if (!Backdrop.ready()) return v;
        final Context c = v.getContext();
        android.graphics.drawable.Drawable bg = v.getBackground();
        android.graphics.drawable.GradientDrawable shape = baseShape(bg);
        if (shape == null) return v;
        int fill = shapeFill(shape);
        int accent = accentColorOf(v, fill);
        if ((fill >>> 24) == 0 && accent == 0) return v;
        float density = c.getResources().getDisplayMetrics().density;
        float cornerPx = Math.max(0f, shape.getCornerRadius());
        float cornerDp = density > 0f ? cornerPx / density : 0f;
        float radiusDp = blurDp > 0f ? blurDp : GLASS_BLUR_DP;
        // 填充本身是强调色 → 对应颜色的彩色毛玻璃；其余（含强调色文字控件）保持中性 / 通透毛玻璃，避免文字与背景同色
        int tint = glassTint(fill);
        if (v instanceof Card) {
            ((Card) v).enableGlass(radiusDp, tint);
            try { v.setTag(GLASS_TAG, Boolean.TRUE); } catch (Throwable ignored) {}
            return v;
        }
        // 其余控件（含 FrameLayout / LinearLayout 容器）：包一层 GlassBox 毛玻璃容器
        GlassBox box = new GlassBox(c);
        final android.view.ViewParent vp = v.getParent();
        final ViewGroup parent = vp instanceof ViewGroup ? (ViewGroup) vp : null;
        ViewGroup.LayoutParams oldLp = v.getLayoutParams();
        int index = parent != null ? parent.indexOfChild(v) : -1;
        if (parent != null) parent.removeView(v);
        StaticGlass g = new StaticGlass(c, radiusDp, tint, cornerDp);
        box.addView(g, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // 有按压态的控件（按钮等）背景只保留按压层，毛玻璃化后仍有点击反馈
        v.setBackground(bg != null && bg.isStateful()
                ? glassPressOverlay(c, cornerDp) : null);
        try { v.setTag(GLASS_TAG, Boolean.TRUE); } catch (Throwable ignored) {}
        int iw = (oldLp == null || oldLp.width == 0
                || oldLp.width == ViewGroup.LayoutParams.MATCH_PARENT)
                ? ViewGroup.LayoutParams.MATCH_PARENT : oldLp.width;
        int ih = oldLp == null
                ? ViewGroup.LayoutParams.WRAP_CONTENT
                : (oldLp.height == 0 ? ViewGroup.LayoutParams.MATCH_PARENT : oldLp.height);
        box.addView(v, new android.widget.FrameLayout.LayoutParams(iw, ih));
        try { box.setTag(GLASS_TAG, Boolean.TRUE); } catch (Throwable ignored) {}
        g.start();
        if (parent != null) {
            box.setLayoutParams(copyLp(oldLp));
            parent.addView(box, index);
        }
        return box;
    }

    /** 递归给 root 下所有带圆角实心背景的控件开启毛玻璃（复用 glass()）；返回处理数量。 */
    public static int glassAll(View root) { return glassAll(root, GLASS_BLUR_DP); }

    /** 递归给 root 下所有带圆角实心背景的控件开启毛玻璃（指定模糊半径 dp）；返回处理数量。 */
    public static int glassAll(View root, float blurDp) {
        if (root == null) return 0;
        if (!(root instanceof ViewGroup)) return glass(root, blurDp) != root ? 1 : 0;
        final ViewGroup g = (ViewGroup) root;
        int n = 0;
        if (hasGlassableBg(g) && glass(g, blurDp) == g) n++;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch == null) continue;
            if (ch instanceof GlassView || ch instanceof BackdropView) continue;
            if (ch instanceof ViewGroup) {
                n += glassAll(ch, blurDp);
            } else if (hasGlassableBg(ch)) {
                View out = glass(ch, blurDp);
                if (out != ch) n++;
            }
        }
        return n;
    }

    /** 判断颜色是否为「重点色」（高饱和彩色；黑 / 白 / 灰不算）。 */
    static boolean isAccentColor(int color) {
        if ((color >>> 24) < 0x20) return false;
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));
        return max - min >= 48;
    }
    /** 取控件身上的重点色：背景填充色优先，其次 TextView 的文字颜色；都没有返回 0。 */
    static int accentColorOf(View v, int fill) {
        if (isAccentColor(fill)) return fill;
        if (v instanceof android.widget.TextView) {
            try {
                android.content.res.ColorStateList csl =
                        ((android.widget.TextView) v).getTextColors();
                if (csl != null) {
                    int tc = csl.getDefaultColor();
                    if (isAccentColor(tc)) return tc;
                }
            } catch (Throwable ignored) {}
        }
        return 0;
    }
    /** 毛玻璃着色：填充本身是重点色 → GLASS_ACCENT_ALPHA 彩色毛玻璃；其余用填充色 + GLASS_FILL_ALPHA（文字用强调色的控件保持中性 / 通透玻璃，避免文字与背景同色分不开）。 */
    static int glassTint(int fill) {
        if (isAccentColor(fill)) return withAlpha(fill, GLASS_ACCENT_ALPHA);
        if (DARK) {
            // 深色主题里 INPUT_FILL / BTN_SUBTLE 本身是低透明度白色，直接沿用会得到浅色玻璃；
            // 中性控件统一用深色表面色着色，和卡片 / 对话框的深色毛玻璃保持一致。
            return withAlpha(0xFF1C1C1E, GLASS_FILL_ALPHA);
        }
        return withAlpha(fill, GLASS_FILL_ALPHA);
    }
    /**
     * 毛玻璃包装容器：FrameLayout 只有在「父测量非 EXACT 且 MATCH_PARENT 子控件多于 1 个」时
     * 才会重测 MATCH_PARENT 子控件，包一层单独控件时 StaticGlass 会停在 0 尺寸（按钮毛玻璃不可见）。
     * 这里在 onMeasure 里把 GlassView 子控件按容器最终尺寸显式测一次。
     */
    static final class GlassBox extends android.widget.FrameLayout {
        GlassBox(Context c) { super(c); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            // GlassView 本身是 FrameLayout，在 AT_MOST（wrap_content）约束下会取满可用宽高；
            // 所以先只按非玻璃子控件（被毛玻璃化的原控件）计算自身尺寸，再把玻璃层按最终尺寸显式测一次。
            int maxW = 0, maxH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch.getVisibility() == GONE || ch instanceof GlassView) continue;
                measureChildWithMargins(ch, widthSpec, 0, heightSpec, 0);
                int ml = 0, mt = 0, mr = 0, mb = 0;
                ViewGroup.LayoutParams glp = ch.getLayoutParams();
                if (glp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) glp;
                    ml = mlp.leftMargin; mt = mlp.topMargin;
                    mr = mlp.rightMargin; mb = mlp.bottomMargin;
                }
                maxW = Math.max(maxW, ch.getMeasuredWidth() + ml + mr);
                maxH = Math.max(maxH, ch.getMeasuredHeight() + mt + mb);
            }
            final int w = resolveSize(Math.max(maxW + getPaddingLeft() + getPaddingRight(),
                    getSuggestedMinimumWidth()), widthSpec);
            final int h = resolveSize(Math.max(maxH + getPaddingTop() + getPaddingBottom(),
                    getSuggestedMinimumHeight()), heightSpec);
            setMeasuredDimension(w, h);
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                if (ch instanceof GlassView) {
                    ch.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                }
            }
        }
    }
    /** 毛玻璃化后保留按压反馈：透明状态图，按下时叠一层按压色（圆角与原控件一致）。 */
    static android.graphics.drawable.Drawable glassPressOverlay(Context c, float cornerDp) {
        android.graphics.drawable.StateListDrawable sl =
                new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{-android.R.attr.state_enabled},
                roundRect(0x00000000, cornerDp, c));
        sl.addState(new int[]{android.R.attr.state_pressed},
                roundRect(defaultPressFill(), cornerDp, c));
        sl.addState(new int[]{}, roundRect(0x00000000, cornerDp, c));
        return sl;
    }
    static boolean hasGlassableBg(View v) {
        if (v == null) return false;
        if (v instanceof BackdropView || v instanceof GlassView) return false;
        try { if (v.getTag(TAG_PRESS_FEEDBACK) != null) return false; } catch (Throwable ignored) {}
        try { if (v.getTag(GLASS_TAG) != null) return false; } catch (Throwable ignored) {}
        android.graphics.drawable.Drawable bg = v.getBackground();
        if (!(bg instanceof android.graphics.drawable.GradientDrawable)
                && !(bg instanceof android.graphics.drawable.StateListDrawable)) return false;
        android.graphics.drawable.GradientDrawable shape = baseShape(bg);
        if (shape == null) return false;
        if ((shapeFill(shape) >>> 24) != 0) return true;
        // 背景透明但带重点色文字的控件（文字按钮）也能毛玻璃化
        return accentColorOf(v, 0) != 0;
    }

    static android.graphics.drawable.GradientDrawable baseShape(
            android.graphics.drawable.Drawable d) {
        if (d == null) return null;
        if (d instanceof android.graphics.drawable.GradientDrawable) {
            return (android.graphics.drawable.GradientDrawable) d;
        }
        try {
            if (d instanceof android.graphics.drawable.InsetDrawable) {
                return baseShape(((android.graphics.drawable.InsetDrawable) d).getDrawable());
            }
            if (d instanceof android.graphics.drawable.StateListDrawable) {
                android.graphics.drawable.StateListDrawable sl =
                        (android.graphics.drawable.StateListDrawable) d;
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    int n = sl.getStateCount();
                    android.graphics.drawable.GradientDrawable fallback = null;
                    for (int i = 0; i < n; i++) {
                        int[] st = sl.getStateSet(i);
                        android.graphics.drawable.GradientDrawable gd =
                                baseShape(sl.getStateDrawable(i));
                        if (gd == null) continue;
                        if (st == null || st.length == 0) return gd;
                        if (fallback == null) fallback = gd;
                    }
                    if (fallback != null) return fallback;
                }
                android.graphics.drawable.Drawable cur = sl.getCurrent();
                if (cur != null && cur != sl) return baseShape(cur);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static int shapeFill(android.graphics.drawable.GradientDrawable gd) {
        if (gd == null) return 0;
        try {
            android.content.res.ColorStateList csl = gd.getColor();
            if (csl != null) return csl.getDefaultColor();
            int[] colors = gd.getColors();
            if (colors != null && colors.length > 0) return colors[0];
        } catch (Throwable ignored) {}
        return 0;
    }

    static int withAlpha(int color, float factor) {
        int a = (int) (((color >>> 24) & 0xFF) * factor + 0.5f);
        if (a < 0) a = 0;
        if (a > 255) a = 255;
        return (a << 24) | (color & 0x00FFFFFF);
    }

    static ViewGroup.LayoutParams copyLp(ViewGroup.LayoutParams lp) {
        if (lp == null) return null;
        if (lp instanceof android.widget.LinearLayout.LayoutParams) {
            android.widget.LinearLayout.LayoutParams p =
                    (android.widget.LinearLayout.LayoutParams) lp;
            android.widget.LinearLayout.LayoutParams c2 =
                    new android.widget.LinearLayout.LayoutParams(p.width, p.height, p.weight);
            c2.gravity = p.gravity;
            c2.leftMargin = p.leftMargin;
            c2.topMargin = p.topMargin;
            c2.rightMargin = p.rightMargin;
            c2.bottomMargin = p.bottomMargin;
            return c2;
        }
        if (lp instanceof android.widget.FrameLayout.LayoutParams) {
            android.widget.FrameLayout.LayoutParams p =
                    (android.widget.FrameLayout.LayoutParams) lp;
            android.widget.FrameLayout.LayoutParams c2 =
                    new android.widget.FrameLayout.LayoutParams(p.width, p.height, p.gravity);
            c2.leftMargin = p.leftMargin;
            c2.topMargin = p.topMargin;
            c2.rightMargin = p.rightMargin;
            c2.bottomMargin = p.bottomMargin;
            return c2;
        }
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) lp;
            ViewGroup.MarginLayoutParams c2 =
                    new ViewGroup.MarginLayoutParams(p.width, p.height);
            c2.leftMargin = p.leftMargin;
            c2.topMargin = p.topMargin;
            c2.rightMargin = p.rightMargin;
            c2.bottomMargin = p.bottomMargin;
            return c2;
        }
        return new ViewGroup.LayoutParams(lp.width, lp.height);
    }

    public static void clearBackdrop() {
        Backdrop.setSource(null, null);
    }

    public static void GlassSyncUnhook() {
        try { GlassSync.unhookIfDetached(); } catch (Throwable ignored) {}
    }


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
    /** 弹窗面板入场动画 / 退出中标记（用于可打断）。 */
    private static final int PANEL_ENTER_TAG = "softui_panel_enter".hashCode();
    private static final int PANEL_DISMISS_TAG = "softui_panel_dismiss".hashCode();
    /** 当前仍挂在窗口上的 SoftUi 面板（用于返回键优先关闭最上层面板）。 */
    private static final java.util.ArrayList<PanelHandleImpl> ACTIVE_PANELS =
            new java.util.ArrayList<>();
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
    private static boolean hasDialogButtons(View v) {
        if (v == null) return false;
        try { if (v.getTag(TAG_DIALOG_BUTTON) != null) return true; } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (hasDialogButtons(g.getChildAt(i))) return true;
            }
        }
        return false;
    }

    public interface ConfirmCb {
        void onConfirm();
    }

    public static PanelHandle infoDialog(View anchor, String title, String message, String closeText) {
        final String msg = message;
        final String closeLabel = (closeText == null ? sDialogCloseLabel : closeText);
        return showPanel(anchor, title, 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                addDialogMessage(ctx, inner, msg, Gravity.START);

                addDialogButtons(ctx, inner, closeLabel, null, dismiss, null, null);
            }
        });
    }
    /** 信息对话框（带副标题与可选主操作按钮）：长文本走官方滚动消息区，关闭按钮官方渲染。 */
    public static PanelHandle infoDialog(View anchor, String title, String subtitle, String message,
                                         String closeText, String actionText,
                                         final Runnable onAction) {
        final String msg = message;
        final String sub = subtitle;
        final String actLabel = actionText;
        final String closeLabel = (closeText == null ? sDialogCloseLabel : closeText);
        final boolean hasSub = sub != null && sub.length() > 0;
        final boolean hasAction = actLabel != null && actLabel.length() > 0;
        return showPanel(anchor, title, hasSub ? 6f : 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                if (hasSub) {
                    TextView tvSub = text(ctx, sub, SUB_SIZE, TEXT_SECONDARY);
                    tvSub.setGravity(Gravity.CENTER);
                    tvSub.setLineSpacing(dp(ctx, 3f), 1f);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.bottomMargin = dp(ctx, 12f);
                    inner.addView(tvSub, slp);
                }
                addDialogMessage(ctx, inner, msg, Gravity.START);
                if (hasAction) {
                    addDialogButtons(ctx, inner, closeLabel, actLabel, dismiss, null, onAction);
                } else {
                    addDialogButtons(ctx, inner, closeLabel, null, dismiss, null, null);
                }
            }
        });
    }
    /**
     * 信息对话框（自定义内容）：标题 + 副标题 + 任意内容视图（官方滚动区，自动裁剪 / 限高）
     * + 关闭按钮与可选主操作按钮。
     */
    public static PanelHandle infoDialog(View anchor, String title, String subtitle,
                                         View content, String closeText,
                                         String actionText, final Runnable onAction) {
        return infoDialog(anchor, title, subtitle, content, closeText, actionText, 0, onAction);
    }
    /**
     * 同 {@link #infoDialog(View, String, String, View, String, String, Runnable)}，
     * actionColor 非 0 时主操作按钮改用「浅色填充 + 该色文字」样式（例如 {@link #DESTRUCTIVE}）。
     */
    public static PanelHandle infoDialog(View anchor, String title, String subtitle,
                                         final View content, String closeText,
                                         String actionText, final int actionColor,
                                         final Runnable onAction) {
        final String sub = subtitle;
        final String actLabel = actionText;
        final String closeLabel = (closeText == null ? sDialogCloseLabel : closeText);
        final boolean hasSub = sub != null && sub.length() > 0;
        final boolean hasAction = actLabel != null && actLabel.length() > 0;
        return showPanel(anchor, title, hasSub ? 6f : 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                if (hasSub) {
                    TextView tvSub = text(ctx, sub, SUB_SIZE, TEXT_SECONDARY);
                    tvSub.setGravity(Gravity.CENTER);
                    tvSub.setLineSpacing(dp(ctx, 3f), 1f);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.bottomMargin = dp(ctx, 12f);
                    inner.addView(tvSub, slp);
                }
                addDialogContent(ctx, inner, content);
                if (hasAction) {
                    addDialogButtons(ctx, inner, closeLabel, actLabel, dismiss, null, onAction,
                            actionColor);
                } else {
                    addDialogButtons(ctx, inner, closeLabel, null, dismiss, null, null);
                }
            }
        });
    }
    public static PanelHandle confirm(View anchor, String title, String message,
                                      String okText, String cancelText,
                                      final ConfirmCb onConfirm) {
        return confirm(anchor, title, message, okText, cancelText, onConfirm, null);
    }
    public static PanelHandle confirm(View anchor, String title, String message,
                                      String okText, String cancelText,
                                      final ConfirmCb onConfirm, final ConfirmCb onCancel) {
        final String msg = message;
        final String cancelLabel = (cancelText == null ? sDialogCancelLabel : cancelText);
        final String okLabel = (okText == null ? sDialogOkLabel : okText);
        return showPanel(anchor, title, 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                addDialogMessage(ctx, inner, msg, Gravity.CENTER);
                addDialogButtons(ctx, inner, cancelLabel, okLabel, dismiss,
                        onCancel == null ? null : () -> {
                            try { onCancel.onConfirm(); } catch (Throwable ignored) {}
                        },
                        onConfirm == null ? null : () -> {
                            try { onConfirm.onConfirm(); } catch (Throwable ignored) {}
                        });
            }
        });
    }
    /** 多选对话框结果回调。 */
    public interface MultiCb {
        void onResult(boolean[] checked);
    }
    private static void setCheckMark(TextView mark, boolean on) {
        final String s = on ? "✓" : "";
        mark.setText(s);
    }
    /**
     * 对话框列表行按压反馈：只做左右铺满到面板边缘（与面板左右对齐），上下不越出行的范围。
     * 面板内容有内边距（标题 / 按钮 / 底部留白）时，行并不贴着面板圆角，
     * 之前按首末行向上/下扩展并加圆角会画出「悬空的圆角灰条」（还盖住底部留白），所以这里不做上下扩展与圆角。
     */
    private static void applyDialogRowsPressGroup(final LinearLayout inner,
                                                   final java.util.List<View> rows) {
        if (inner != null) {
            inner.setClipChildren(false);
            inner.setClipToPadding(false);
        }
        final int n = rows.size();
        for (int i = 0; i < n; i++) {
            View r = rows.get(i);
            if (isPressable(r)) applyPressFeedback(r, false, false, null);
        }
    }
    /** 单选列表对话框：点击一项即回传下标并关闭。 */
    public static void singleChoiceDialog(final View anchor, String title,
                                          final String[] items, final int checked,
                                          final IntCb onPick) {
        if (items == null || items.length == 0) return;
        showPanel(anchor, title, 10f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                final java.util.ArrayList<View> rows = new java.util.ArrayList<>();
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    final TextView mark = text(ctx, "", BODY_SIZE + 2f, ACCENT);
                    setCheckMark(mark, idx == checked);
                    Row row = new Row(ctx, items[i] == null ? "" : items[i], mark, false);
                    markPressable(row);
                    row.setOnClickListener(v -> {
                        dismiss.run();
                        if (onPick != null) {
                            try { onPick.run(idx); } catch (Throwable ignored) {}
                        }
                    });
                    inner.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    rows.add(row);
                }
                applyDialogRowsPressGroup(inner, rows);
            }
        });
    }
    /** 多选列表对话框：点“确定”后回传选中状态数组。 */
    public static void multiChoiceDialog(final View anchor, String title,
                                         final String[] items, final boolean[] checked,
                                         final MultiCb onResult) {
        if (items == null || items.length == 0) return;
        final boolean[] sel = new boolean[items.length];
        if (checked != null) {
            System.arraycopy(checked, 0, sel, 0, Math.min(checked.length, items.length));
        }
        showPanel(anchor, title, 10f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                final java.util.ArrayList<View> rows = new java.util.ArrayList<>();
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    final TextView mark = text(ctx, "", BODY_SIZE + 2f, ACCENT);
                    setCheckMark(mark, sel[idx]);
                    Row row = new Row(ctx, items[i] == null ? "" : items[i], mark, false);
                    markPressable(row);
                    row.setOnClickListener(v -> {
                        sel[idx] = !sel[idx];
                        setCheckMark(mark, sel[idx]);
                    });
                    inner.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    rows.add(row);
                }
                applyDialogRowsPressGroup(inner, rows);
                addDialogButtons(ctx, inner, sDialogCancelLabel, sDialogOkLabel, dismiss,
                        null,
                        () -> {
                            if (onResult != null) {
                                try { onResult.onResult(sel); } catch (Throwable ignored) {}
                            }
                        });
            }
        });
    }
    /** 日期选择回调：month 为 1..12。 */
    public interface DateCb { void onDate(int year, int month, int day); }
    /** 时间选择回调：hour 0..23。 */
    public interface TimeCb { void onTime(int hour, int minute); }
    /** 日期选择对话框（系统 DatePickerDialog，按当前 SoftUi 深浅色选择主题）。 */
    public static void datePickerDialog(Context c, int year, int month, int day,
                                        final DateCb cb) {
        if (c == null) return;
        try {
            int theme = DARK ? android.R.style.Theme_Material_Dialog_Alert
                             : android.R.style.Theme_Material_Light_Dialog_Alert;
            android.app.DatePickerDialog d = new android.app.DatePickerDialog(c, theme,
                    (view, y, m, d2) -> { if (cb != null) cb.onDate(y, m + 1, d2); },
                    year, Math.max(0, Math.min(11, month - 1)),
                    Math.max(1, Math.min(31, day)));
            d.show();
        } catch (Throwable t) {
            reportError("SoftUi", "datePickerDialog failed", t);
        }
    }
    /** 时间选择对话框（系统 TimePickerDialog）。 */
    public static void timePickerDialog(Context c, int hour, int minute, boolean is24Hour,
                                        final TimeCb cb) {
        if (c == null) return;
        try {
            int theme = DARK ? android.R.style.Theme_Material_Dialog_Alert
                             : android.R.style.Theme_Material_Light_Dialog_Alert;
            android.app.TimePickerDialog d = new android.app.TimePickerDialog(c, theme,
                    (view, h, m) -> { if (cb != null) cb.onTime(h, m); },
                    Math.max(0, hour), Math.max(0, minute), is24Hour);
            d.show();
        } catch (Throwable t) {
            reportError("SoftUi", "timePickerDialog failed", t);
        }
    }
    /** 滚轮数字选择器（系统 NumberPicker，值变化时回调）。 */
    public static android.widget.NumberPicker numberPicker(Context c, int min, int max,
                                                           int value, final IntCb cb) {
        // 系统 NumberPicker 的文字 / 分隔线颜色取自 Context 主题，而本库的 Activity 主题恒为浅色，
        // 深色模式下滚轮文字会是一团黑；这里用深色 ContextThemeWrapper 创建它，并显式设置文字色
        Context npc = c;
        if (DARK) {
            try {
                npc = new android.view.ContextThemeWrapper(c, android.R.style.Theme_Material);
            } catch (Throwable ignored) {}
        }
        android.widget.NumberPicker np = new android.widget.NumberPicker(npc);
        if (DARK && android.os.Build.VERSION.SDK_INT >= 29) {
            try { np.setTextColor(TEXT_PRIMARY); } catch (Throwable ignored) {}
        }
        np.setMinValue(min);
        np.setMaxValue(max);
        np.setValue(Math.max(min, Math.min(max, value)));
        np.setWrapSelectorWheel(false);
        np.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (cb != null) {
            np.setOnValueChangedListener((picker, oldVal, newVal) -> cb.run(newVal));
        }
        return np;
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
    private static final class PanelHandleImpl implements PanelHandle {
        private final View overlayView;
        private final Runnable dismissRunnable;
        private Runnable onDismiss;
        private boolean dismissed;
        private Object backDispatcher;
        private Object backCallback;
        PanelHandleImpl(final View overlayView, final Runnable dismissRunnable, final Context ctx) {
            this.overlayView = overlayView;
            this.dismissRunnable = dismissRunnable;
            ACTIVE_PANELS.add(this);
            attachBack(ctx);
            overlayView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}
                @Override public void onViewDetachedFromWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    fireDismissed();
                }
            });
        }
        @Override public void dismiss() {
            if (dismissRunnable != null) dismissRunnable.run();
        }
        @Override public boolean isShowing() {
            return overlayView.getParent() != null
                    && !Boolean.TRUE.equals(overlayView.getTag(PANEL_DISMISS_TAG));
        }
        @Override public void setDismissOnScrim(boolean allow) {
            if (allow) {
                overlayView.setOnClickListener(v -> {
                    if (dismissRunnable != null) dismissRunnable.run();
                });
            } else {
                overlayView.setOnClickListener(null);
            }
        }
        @Override public void setOnDismissListener(Runnable listener) {
            onDismiss = listener;
        }
        @Override public View getOverlayView() {
            return overlayView;
        }
        /** API 33+：面板打开期间在宿主 Activity 窗口登记返回回调，返回键先关闭面板。 */
        private void attachBack(Context ctx) {
            if (android.os.Build.VERSION.SDK_INT < 33) return;
            try {
                final android.app.Activity a = findActivity(ctx);
                if (a == null) return;
                android.view.Window win = a.getWindow();
                if (win == null) return;
                final android.window.OnBackInvokedDispatcher d = win.getOnBackInvokedDispatcher();
                if (d == null) return;
                // API 34+ 用 OnBackAnimationCallback：手势开始 / 进度都只交给本面板，
                // 避免宿主页面的预测返回跟手动画插进来和面板「打架」；松手时关闭面板。
                final android.window.OnBackInvokedCallback cb;
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    cb = new android.window.OnBackAnimationCallback() {
                        @Override public void onBackStarted(android.window.BackEvent e) {}
                        @Override public void onBackProgressed(android.window.BackEvent e) {}
                        @Override public void onBackCancelled() {}
                        @Override public void onBackInvoked() {
                            unregisterBack();
                            if (dismissRunnable != null) dismissRunnable.run();
                        }
                    };
                } else {
                    cb = new android.window.OnBackInvokedCallback() {
                        @Override public void onBackInvoked() {
                            unregisterBack();
                            if (dismissRunnable != null) dismissRunnable.run();
                        }
                    };
                }
                d.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
                backDispatcher = d;
                backCallback = cb;
            } catch (Throwable ignored) {}
        }
        private void unregisterBack() {
            Object cb = backCallback;
            Object d = backDispatcher;
            backCallback = null;
            backDispatcher = null;
            if (cb == null || d == null) return;
            if (android.os.Build.VERSION.SDK_INT < 33) return;
            try {
                ((android.window.OnBackInvokedDispatcher) d)
                        .unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) cb);
            } catch (Throwable ignored) {}
        }
        void fireDismissed() {
            if (dismissed) return;
            dismissed = true;
            unregisterBack();
            ACTIVE_PANELS.remove(this);
            Runnable l = onDismiss;
            if (l != null) {
                try { l.run(); } catch (Throwable ignored) {}
            }
        }
    }
    /** 当前窗口是否存在已打开的 SoftUi 面板。 */
    public static boolean hasOpenPanel() {
        for (int i = ACTIVE_PANELS.size() - 1; i >= 0; i--) {
            if (ACTIVE_PANELS.get(i).isShowing()) return true;
        }
        return false;
    }
    /** 关闭最上层 SoftUi 面板；有关闭返回 true（用于返回键优先关闭面板）。 */
    public static boolean dismissTopPanel() {
        for (int i = ACTIVE_PANELS.size() - 1; i >= 0; i--) {
            PanelHandleImpl p = ACTIVE_PANELS.get(i);
            if (p.isShowing()) {
                p.dismiss();
                return true;
            }
            ACTIVE_PANELS.remove(i);
        }
        return false;
    }
    public static PanelHandle showPanel(final View anchor, String title, float titleBottomMarginDp,
                                 final PanelBuilder builder) {
        try {

            ViewGroup host = null;
            View v0 = anchor;
            while (v0 instanceof View) {
                if (v0 instanceof ViewGroup) host = (ViewGroup) v0;
                android.view.ViewParent pp = v0.getParent();
                if (!(pp instanceof View)) break;
                v0 = (View) pp;
            }
            if (host == null) host = resolveHost(anchor);
            if (host == null) return null;
            final ViewGroup fhost = host;
            final Context ctx = host.getContext();
            final android.widget.ScrollView sample = scrollerOf(host);

            final android.widget.FrameLayout overlay = new android.widget.FrameLayout(ctx);
            overlay.setBackgroundColor(SCRIM);
            overlay.setClickable(true);
            overlay.setFocusable(true);
            final android.widget.FrameLayout panel = new android.widget.FrameLayout(ctx);
            panel.setClickable(true);
            final float corner = 28f;
            panel.setClipToOutline(true);
            panel.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    int w = v.getWidth(), h = v.getHeight();
                    if (w <= 0 || h <= 0) { o.setEmpty(); return; }
                    o.setRoundRect(0, 0, w, h, dp(v.getContext(), corner));
                }
            });
            final Runnable[] adjustPanelHeight = new Runnable[1];
            adjustPanelHeight[0] = () -> {
                try {
                    int w = panel.getWidth();
                    if (w <= 0) w = ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 24f);
                    panel.measure(
                            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    int targetH = panel.getMeasuredHeight();

                    int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
                    int maxPanelH = screenH - dp(ctx, 40f) * 2 - navBarH(ctx);
                    if (maxPanelH < dp(ctx, 120f)) maxPanelH = screenH - dp(ctx, 40f) * 2;
                    if (targetH > maxPanelH) targetH = maxPanelH;
                    android.widget.FrameLayout.LayoutParams p2 =
                            (android.widget.FrameLayout.LayoutParams) panel.getLayoutParams();
                    if (p2 != null) {
                        p2.height = targetH;
                        panel.setLayoutParams(p2);
                    }
                } catch (Throwable ignored) {}
            };

            final LinearLayout inner = new LinearLayout(ctx);
            inner.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(ctx, PAD + 6f);
            inner.setPadding(pad, pad, pad, pad);
            inner.setClipChildren(false);
            inner.setClipToPadding(false);
            if (title != null && title.length() > 0) {
                TextView tvT = text(ctx, title, BODY_SIZE + 2f, TEXT_PRIMARY);
                tvT.setTypeface(tvT.getTypeface(), android.graphics.Typeface.BOLD);
                tvT.setGravity(Gravity.CENTER);
                try { tvT.setTag(TAG_DIALOG_TITLE, Boolean.TRUE); } catch (Throwable ignored) {}
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.bottomMargin = dp(ctx, titleBottomMarginDp);
                inner.addView(tvT, tlp);
            }

            final LiveGlass[] glassRef = new LiveGlass[1];
            final PanelHandleImpl[] handleRef = new PanelHandleImpl[1];
            final Runnable dismiss = () -> dismissPanelRaw(fhost, overlay, panel, ctx,
                    glassRef[0], handleRef[0]);
            final PanelHandleImpl handle = new PanelHandleImpl(overlay, dismiss, ctx);
            handleRef[0] = handle;

            if (builder != null) {
                builder.build(fhost, ctx, inner, panel, dismiss);
            }
            // 没有任何「取消 / 确定」按钮的弹窗：点空白处（遮罩）即可关闭
            if (!hasDialogButtons(inner)) {
                overlay.setOnClickListener(v -> dismiss.run());
            }

            panel.addView(inner, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            final android.widget.FrameLayout.LayoutParams plp =
                    new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.gravity = Gravity.BOTTOM;
            plp.leftMargin = dp(ctx, 12f);
            plp.rightMargin = dp(ctx, 12f);
            final int baseBottom = dp(ctx, 40f);
            plp.bottomMargin = baseBottom;
            overlay.addView(panel, plp);

            final int[] curMargin = { baseBottom };
            final android.animation.ValueAnimator[] insetAnim =
                    new android.animation.ValueAnimator[1];
            overlay.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                    int ime = 0;
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        try { ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom; } catch (Throwable ignored) {}
                    }
                    final int toMargin = (ime > 0) ? ime + dp(ctx, 12f) : baseBottom;
                    if (toMargin == curMargin[0]) return insets;
                    curMargin[0] = toMargin;
                    if (insetAnim[0] != null) insetAnim[0].cancel();
                    android.animation.ValueAnimator va =
                            android.animation.ValueAnimator.ofInt(plp.bottomMargin, toMargin);
                    insetAnim[0] = va;
                    va.setDuration(200);
                    va.setInterpolator(new android.view.animation.DecelerateInterpolator());
                    va.addUpdateListener(a -> {
                        plp.bottomMargin = (Integer) a.getAnimatedValue();
                        panel.setLayoutParams(plp);
                        LiveGlass g = glassRef[0];
                        if (g != null) g.doTick();
                    });
                    va.start();
                    return insets;
                }
            });

            panel.post(new Runnable() {
                @Override public void run() {
                    adjustPanelHeight[0].run();
                    if (sample != null) {
                        try {
                            LiveGlass g = new LiveGlass(ctx, sample, BLUR_RADIUS, GLASS_TINT, corner);
                            g.setClickable(false);
                            glassRef[0] = g;
                            panel.addView(g, 0, new android.widget.FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                            g.start();
                        } catch (Throwable t2) {
                            reportError("SoftUi", "showPanel glass failed", t2);
                            panel.setBackground(roundRect(CARD_FILL, corner, ctx));
                        }
                    } else {
                        panel.setBackground(roundRect(DIALOG_FILL, corner, ctx));
                    }
                }
            });

            overlay.requestApplyInsets();
            fhost.addView(overlay, new android.view.ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            overlay.setAlpha(0f);
            overlay.animate().alpha(1f).setDuration(180).start();
            panel.setTranslationY(dp(ctx, 80f));
            final android.animation.ValueAnimator enter =
                    android.animation.ValueAnimator.ofFloat(dp(ctx, 80f), 0f);
            enter.setDuration(240);
            enter.setInterpolator(new android.view.animation.DecelerateInterpolator());
            enter.addUpdateListener(a -> {
                panel.setTranslationY((Float) a.getAnimatedValue());
                LiveGlass g = glassRef[0];
                if (g != null) g.doTick();
            });
            enter.start();
            panel.setTag(PANEL_ENTER_TAG, enter);
            return handle;
        } catch (Throwable t) {
            reportError("SoftUi", "showPanel failed", t);
            return null;
        }
    }

    private static void dismissPanelRaw(final ViewGroup host, final View overlayView,
                                        final View panelView, final Context ctx,
                                        final LiveGlass glass, final PanelHandleImpl handle) {
        try {
            if (overlayView.getParent() == null) return;
            if (Boolean.TRUE.equals(overlayView.getTag(PANEL_DISMISS_TAG))) return;
            overlayView.setTag(PANEL_DISMISS_TAG, Boolean.TRUE);
            // 可打断：取消仍在进行的入场动画，从当前位置继续滑出 / 淡出
            Object enterTag = panelView.getTag(PANEL_ENTER_TAG);
            if (enterTag instanceof android.animation.ValueAnimator) {
                ((android.animation.ValueAnimator) enterTag).cancel();
                panelView.setTag(PANEL_ENTER_TAG, null);
            }
            panelView.animate().translationY(dp(ctx, 80f)).setDuration(200)
                    .setInterpolator(new android.view.animation.AccelerateInterpolator())
                    .setUpdateListener(a -> { if (glass != null) glass.doTick(); })
                    .start();
            overlayView.animate().alpha(0f).setDuration(200)
                    .setListener(new android.animation.AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(android.animation.Animator a) {
                            try { host.removeView(overlayView); } catch (Throwable ignored) {}
                            if (handle != null) handle.fireDismissed();
                        }
                    }).start();
        } catch (Throwable ignored) {}
    }

    private static ViewGroup resolveHost(View anchor) {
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

    @SuppressLint("ClickableViewAccessibility") // onTouch 只负责按压态（返回 false，点击仍由 View 处理）
    private static TextView dialogButton(Context c, String label, int color,
                                         boolean filled, boolean stretch) {
        TextView t = text(c, label, BODY_SIZE, filled ? 0xFFFFFFFF : color);
        t.setGravity(Gravity.CENTER);
        try { t.setTag(TAG_DIALOG_BUTTON, Boolean.TRUE); } catch (Throwable ignored) {}
        final float radius = dp(c, 24f);
        int ph = stretch ? dp(c, 8f) : dp(c, 22f), pv = dp(c, 10f);
        t.setPadding(ph, pv, ph, pv);
        final int baseColor = filled ? ACCENT : BTN_SUBTLE;
        final int pressColor = filled ? darken(ACCENT, 0.85f) : BTN_SUBTLE_PRESS;
        final android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setCornerRadius(radius);
        bg.setColor(baseColor);
        t.setBackground(bg);
        t.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    bg.setColor(pressColor);
                    v.invalidate();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    bg.setColor(baseColor);
                    v.invalidate();
                    break;
            }
            return false;
        });
        return t;
    }

    private static void addDialogMessage(final Context ctx, final LinearLayout inner,
                                         final String msg, final int gravity) {
        if (msg == null || msg.length() == 0) return;
        TextView tvM = text(ctx, msg, SUB_SIZE + 2f, TEXT_SECONDARY);
        tvM.setGravity(gravity);
        tvM.setLineSpacing(dp(ctx, 5f), 1f);
        try { tvM.setTag(TAG_DIALOG_MESSAGE, Boolean.TRUE); } catch (Throwable ignored) {}
        addDialogContent(ctx, inner, tvM);
    }
    /**
     * 对话框自定义内容区：把内容视图放进官方滚动容器（自动裁剪视口并限高）。
     * 对话框的 inner 为了按压反馈能左右铺满设置了 clipChildren=false，
     * 这会让 ScrollView 的滚动内容也不再被裁剪（滚出视口的部分会画到标题 / 按钮上）。
     * 这里用一个默认裁剪的 FrameLayout 把 ScrollView 包住，把滚动视口重新裁掉。
     */
    private static void addDialogContent(final Context ctx, final LinearLayout inner,
                                         final View content) {
        if (content == null) return;
        final android.widget.ScrollView msgScroll = new android.widget.ScrollView(ctx);
        msgScroll.setVerticalFadingEdgeEnabled(true);
        msgScroll.setFadingEdgeLength(dp(ctx, 20f));
        msgScroll.setVerticalScrollBarEnabled(false);
        msgScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        msgScroll.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        final android.widget.FrameLayout msgClip = new android.widget.FrameLayout(ctx);
        msgClip.setClipChildren(true);
        msgClip.setClipToPadding(true);
        msgClip.addView(msgScroll, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.bottomMargin = dp(ctx, 16f);
        inner.addView(msgClip, mlp);
        try {
            int panelW = ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 24f);
            int contentW = panelW - dp(ctx, (PAD + 6f) * 2f);
            content.measure(
                    View.MeasureSpec.makeMeasureSpec(contentW, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int maxMsgH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.55f);
            int th = content.getMeasuredHeight();
            if (th > maxMsgH) {
                mlp.height = maxMsgH;
                msgClip.setLayoutParams(mlp);
            }
        } catch (Throwable ignored) {}
    }

    private static void addDialogButtons(final Context ctx, final LinearLayout inner,
                                         final String cancelLabel, final String okLabel,
                                         final Runnable dismiss,
                                         final Runnable onCancel, final Runnable onOk) {
        addDialogButtons(ctx, inner, cancelLabel, okLabel, dismiss, onCancel, onOk, 0);
    }
    private static void addDialogButtons(final Context ctx, final LinearLayout inner,
                                         final String cancelLabel, final String okLabel,
                                         final Runnable dismiss,
                                         final Runnable onCancel, final Runnable onOk,
                                         final int okColor) {
        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.BOTTOM);
        if (okLabel == null) {
            TextView btnClose = dialogButton(ctx, cancelLabel, ACCENT, true, true);
            try { btnClose.setTag(TAG_DIALOG_CLOSE, Boolean.TRUE); } catch (Throwable ignored) {}
            btnClose.setOnClickListener(v -> {
                dismiss.run();
                if (onOk != null) {
                    try { onOk.run(); } catch (Throwable ignored) {}
                }
            });
            btnRow.addView(btnClose, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46f)));
        } else {
            TextView btnCancel = dialogButton(ctx, cancelLabel, TEXT_SECONDARY, false, true);
            try { btnCancel.setTag(TAG_DIALOG_CANCEL, Boolean.TRUE); } catch (Throwable ignored) {}
            btnCancel.setOnClickListener(v -> {
                dismiss.run();
                if (onCancel != null) {
                    try { onCancel.run(); } catch (Throwable ignored) {}
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(ctx, 46f), 1f);
            clp.rightMargin = dp(ctx, 8f);
            btnRow.addView(btnCancel, clp);
            // okColor 非 0：浅色填充 + 该色文字（危险操作按钮）；否则沿用强调色填充主按钮
            TextView btnOk = okColor != 0
                    ? dialogButton(ctx, okLabel, okColor, false, true)
                    : dialogButton(ctx, okLabel, ACCENT, true, true);
            try { btnOk.setTag(TAG_DIALOG_OK, Boolean.TRUE); } catch (Throwable ignored) {}
            btnOk.setOnClickListener(v -> {
                dismiss.run();
                if (onOk != null) {
                    try { onOk.run(); } catch (Throwable ignored) {}
                }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, dp(ctx, 46f), 1f);
            olp.leftMargin = dp(ctx, 8f);
            btnRow.addView(btnOk, olp);
        }
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(ctx, 12f);
        inner.addView(btnRow, brlp);
    }
    private static int darken(int color, float k) {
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
            final android.widget.FrameLayout wrap = new GlassBox(ctx);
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

    private static int animWidth(final View v) {
        int w = v.getWidth();
        if (w <= 0) w = v.getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, w);
    }
    private static android.view.animation.Interpolator slideEaseOut() {
        return new android.view.animation.PathInterpolator(0.2f, 0.85f, 0.3f, 1f);
    }
    private static android.view.animation.Interpolator slideEaseIn() {
        return new android.view.animation.PathInterpolator(0.35f, 0f, 0.85f, 0.4f);
    }

    /* ---------- 景深（depth）：上层毛玻璃面板 + 投影阴影 ---------- */
    /** 上层页面滑动时的最大投影高度（dp）。 */
    private static final float DEPTH_ELEVATION_DP = 14f;
    /** 上层毛玻璃面板背景的高斯模糊半径（dp）。 */
    private static final float DEPTH_GLASS_BLUR_DP = 18f;
    /** 下层（一级）页面在动画期间的最大压暗强度（0~1）。 */
    private static final float UNDERLAY_DIM = 0.24f;
    /** 下层（一级）页面在预测返回 / 动画期间的最大高斯模糊半径（dp）。 */
    private static final float UNDERLAY_BLUR_DP = 18f;
    private static java.lang.ref.WeakReference<View> underlayRef;
    /** 动画令牌：被手势 / 新动画打断后，挂起的 post 不再启动旧动画。 */
    private static final java.util.WeakHashMap<View, Object> depthTokens =
            new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View, android.animation.ValueAnimator> depthAnims =
            new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View, DepthOutline> depthOutlines =
            new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View, DepthGlassView> depthGlasses =
            new java.util.WeakHashMap<>();
    /** 下层（一级）页面渐进模糊覆盖层（每个 underlay 一份：一次性快照 + 固定模糊半径，只调 alpha）。 */
    private static final java.util.WeakHashMap<View, UnderlayBlurView> underlayBlurs =
            new java.util.WeakHashMap<>();
    /** 一级页面「前景快照」(v1.3.23)：onPause 时窗口仍在前台先抓一次带毛玻璃的画面，过渡时直接复用。 */
    private static java.lang.ref.WeakReference<View> preSnapView;
    private static android.graphics.Bitmap preSnapBuf;
    private static int preSnapSrcW, preSnapSrcH;
    private static boolean preSnapPending;
    private static long preSnapAt;
    private static java.lang.ref.WeakReference<UnderlayBlurView> preSnapWaiter;
    /** 圆角随进度变化的面板 outline（半径由 applyDepth 写入）。 */
    private static final class DepthOutline extends android.view.ViewOutlineProvider {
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
    private static final class DepthGlassView extends View {
        private final android.graphics.Bitmap buf;
        private final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Rect dst = new android.graphics.Rect();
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
                float r = dp(c, DEPTH_GLASS_BLUR_DP);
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
            if ((GLASS_TINT >>> 24) != 0) cv.drawColor(GLASS_TINT);
        }
    }
    /**
     * 下层（一级）页面「随覆盖度渐强 / 渐弱」的高斯模糊覆盖层：
     * 硬件快照（PixelCopy 抓取一级页面窗口画面，保留其自身 GlassView 的 RenderEffect 毛玻璃）
     * + 预置的多级固定模糊半径层；动画期间只在相邻两级之间做不透明混合
     * （底层始终不透明，不是“半透明模糊图”），不逐帧改动模糊核，因此不会像素颤抖，
     * 也不会用软件重绘快照把一级页面自己的毛玻璃“洗掉”。
     */
    private static final class UnderlayBlurView extends android.widget.FrameLayout {
        private static final int LEVELS = 8;
        private final java.lang.ref.WeakReference<View> srcRef;
        private final android.graphics.Bitmap buf;
        private final int srcW, srcH;
        private final BlurLayer base, top;
        /** 快照是否已就绪（未就绪前覆盖层不可见，让一级页面保持原样）。 */
        private final boolean[] ready = new boolean[1];
        private boolean disposed;
        private int baseLevel = -1, topLevel = -1;
        private int dimAlpha = 0;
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
        private boolean fillFromPreSnapshot() {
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
        private void captureHardware(final View source, final android.content.Context c,
                                     final int bw, final int bh) {
            if (android.os.Build.VERSION.SDK_INT < 31) { captureSoftware(source, bw, bh); return; }
            android.view.Window win = null;
            try {
                android.app.Activity act = findActivity(source.getContext());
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
        private void onCaptured(final android.graphics.Bitmap full, final boolean ok,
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
        private void captureSoftware(final View source, final int bw, final int bh) {
            if (disposed) return;
            try {
                android.graphics.Canvas cc = new android.graphics.Canvas(buf);
                cc.scale((float) bw / Math.max(1, srcW), (float) bh / Math.max(1, srcH));
                source.draw(cc);
                cc.setBitmap(null);
            } catch (Throwable ignored) {}
            markReady();
        }
        private void markReady() {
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
        private static final class BlurLayer extends View {
            private final android.graphics.Bitmap buf;
            private final android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            private final android.graphics.Rect dst = new android.graphics.Rect();
            private final int[] locA = new int[2], locB = new int[2];
            private final int srcW, srcH;
            private final java.lang.ref.WeakReference<View> srcRef;
            private final boolean[] ready;
            private final float blurMaxPx;
            private int level = -1;
            BlurLayer(android.content.Context c, UnderlayBlurView owner,
                      android.graphics.Bitmap buf, int srcW, int srcH, boolean[] ready) {
                super(c);
                this.buf = buf;
                this.srcW = srcW;
                this.srcH = srcH;
                this.srcRef = owner.srcRef;
                this.ready = ready;
                this.blurMaxPx = dp(c, UNDERLAY_BLUR_DP);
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
    private static float screenCornerRadius(final View v) {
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
        return dp(v.getContext(), 24f);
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
    private static void resetUnderlay(final View v) {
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
    private static void clearDepthEffect(final View v) {
        if (v == null || android.os.Build.VERSION.SDK_INT < 31) return;
        try { v.setRenderEffect(null); } catch (Throwable ignored) {}
    }
    private static boolean activityFinishing(final View v) {
        try {
            android.app.Activity a = findActivity(v.getContext());
            return a != null && (a.isFinishing() || a.isDestroyed());
        } catch (Throwable ignored) {
            return false;
        }
    }
    private static void clearUnderlayBlur(final View u) {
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
                if (v != null && findActivity(v.getContext()) == a) dead.add(v);
            }
            for (View v : dead) cancelDepth(v);
        } catch (Throwable ignored) {}
        try {
            java.util.ArrayList<View> keys = new java.util.ArrayList<>(underlayBlurs.keySet());
            for (View u : keys) {
                UnderlayBlurView b = underlayBlurs.get(u);
                if (b == null) continue;
                boolean fromThis = findActivity(b.getContext()) == a;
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
            if (findActivity(u.getContext()) != a) return;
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
    private static void onPreSnapshot(final View u, final android.graphics.Bitmap full,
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
    private static View underlay() {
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
    private static void applyDepth(final View page, final float p) {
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
        float elev = dp(c, DEPTH_ELEVATION_DP) * q;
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
    private static void cancelDepth(final View page) {
        if (page == null) return;
        depthTokens.remove(page);
        page.animate().cancel();
        android.animation.ValueAnimator a = depthAnims.remove(page);
        if (a != null) a.cancel();
    }
    /** 统一用 ValueAnimator 驱动进度 p，同步上层页面与下层页面的景深变换。 */
    private static void animateDepth(final View page, final float fromP, final float toP,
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
    private static BackAnim viewBackAnim(final View v) {
        return new BackAnim() {
            /** BackEvent.EDGE_LEFT=0，EDGE_RIGHT=1。 */
            private int edge = 0;
            private float touchX = -1f;
            /** 手势开始时的页面进度（可打断：从当前停顿处继续）。 */
            private float startP = 0f;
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
                animateDepth(v, cur, 0f, 220, slideEaseOut(), null);
            }
            @Override public void onBackInvoked() {
                // 旧入口：没有回调可延迟，直接走默认完成动画（无后续动作）
                finishSlide(null);
            }
            @Override public void onBackInvoked(final Runnable invoke) {
                finishSlide(invoke);
            }
            private void finishSlide(final Runnable invoke) {
                final int w = animWidth(v);
                float cur = Math.max(0f, Math.min(w, v.getTranslationX())) / w;
                long dur = Math.max(120L, Math.round(220f * (1f - cur)));
                animateDepth(v, cur, 1f, dur, slideEaseIn(), () -> {
                    if (invoke != null) invoke.run();
                    v.post(() -> {
                        android.app.Activity a = findActivity(v.getContext());
                        if (a != null && (a.isFinishing() || a.isDestroyed())) return;
                        if (!v.isAttachedToWindow()) return;
                        float p = Math.max(0f, Math.min(1f, v.getTranslationX() / animWidth(v)));
                        animateDepth(v, p, 0f, 200, slideEaseOut(), null);
                    });
                });
            }
        };
    }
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
                SoftUi.diag("header.post: 毛玻璃（壁纸+内容）"
                        + " bar=" + bar.getWidth() + "x" + bar.getHeight()
                        + " children=" + bar.getChildCount());
            } catch (Throwable t2) {
                SoftUi.diag("header.post 失败: " + t2);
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
        SoftUi.diag("scrollingScreen 构建: HEADER_H(dp)=" + HEADER_H
                + " statusBar(px)=" + sbh
                + " padTop(px)=" + (sbh + dp(c, HEADER_H) + dp(c, HEADER_GAP))
                + " headerH(px)=" + (sbh + dp(c, HEADER_H))
                + " gap(px)=" + dp(c, HEADER_GAP));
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
}
