/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.wiselyleo.softui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * 控件毛玻璃（控件毛玻璃 / 毛玻璃着色规则）的实现，供 {@link SoftUi#glass} 与
 * {@link SoftUi#glassAll} 调用；拆分自 SoftUi 门面类，不直接对外公开。
 */
final class SoftUiGlassKit {
    private SoftUiGlassKit() {}

    // ==== 控件毛玻璃（v1.3.8）：直接复用既有 StaticGlass / Card.enableGlass 的毛玻璃逻辑 ====
    static final int GLASS_TAG = 0x7F00B1F1;

    /**
     * 给控件开启毛玻璃背景（复用 StaticGlass：采样壁纸 + RenderEffect 模糊 + GlassDrawable 着色/描边）。
     * Card 走既有 enableGlass；其余控件（按钮/输入框/角标…）包一层 GlassBox 毛玻璃容器。
     * 返回代表该控件的视图（可能是包装容器）；无法处理时返回原视图。
     */
    public static View glass(View v) { return glass(v, SoftUi.GLASS_BLUR_DP); }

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
        float radiusDp = blurDp > 0f ? blurDp : SoftUi.GLASS_BLUR_DP;
        // 填充本身是强调色 → 对应颜色的彩色毛玻璃；其余（含强调色文字控件）保持中性 / 通透毛玻璃，避免文字与背景同色。
        // Card 统一用 SoftUi.GLASS_TINT：与「有壁纸时卡片自动毛玻璃」的着色一致（原来按 CARD_FILL 以 0.62 白着色太白）。
        int tint = (v instanceof Card) ? SoftUi.GLASS_TINT : glassTint(fill);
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
    public static int glassAll(View root) { return glassAll(root, SoftUi.GLASS_BLUR_DP); }

    /** 递归给 root 下所有带圆角实心背景的控件开启毛玻璃（指定模糊半径 dp）；返回处理数量。 */
    public static int glassAll(View root, float blurDp) {
        if (root == null) return 0;
        // 没有壁纸时 glass() 对每个控件都会直接返回原视图：先短路，省掉整棵视图树的遍历
        if (!Backdrop.ready()) return 0;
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
    /** 毛玻璃着色：填充本身是重点色 → SoftUi.GLASS_ACCENT_ALPHA 彩色毛玻璃；其余用填充色 + SoftUi.GLASS_FILL_ALPHA（文字用强调色的控件保持中性 / 通透玻璃，避免文字与背景同色分不开）。 */
    static int glassTint(int fill) {
        if (isAccentColor(fill)) return withAlpha(fill, SoftUi.GLASS_ACCENT_ALPHA);
        if (SoftUi.DARK) {
            // 深色主题里 INPUT_FILL / BTN_SUBTLE 本身是低透明度白色，直接沿用会得到浅色玻璃；
            // 中性控件统一用深色表面色着色，和卡片 / 对话框的深色毛玻璃保持一致。
            return withAlpha(0xFF1C1C1E, SoftUi.GLASS_FILL_ALPHA);
        }
        return withAlpha(fill, SoftUi.GLASS_FILL_ALPHA);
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
                SoftUi.roundRect(0x00000000, cornerDp, c));
        sl.addState(new int[]{android.R.attr.state_pressed},
                SoftUi.roundRect(SoftUi.defaultPressFill(), cornerDp, c));
        sl.addState(new int[]{}, SoftUi.roundRect(0x00000000, cornerDp, c));
        return sl;
    }
    static boolean hasGlassableBg(View v) {
        if (v == null) return false;
        if (v instanceof BackdropView || v instanceof GlassView) return false;
        try { if (v.getTag(SoftUi.TAG_PRESS_FEEDBACK) != null) return false; } catch (Throwable ignored) {}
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

}
