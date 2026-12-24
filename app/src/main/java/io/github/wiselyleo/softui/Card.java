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

public class Card extends android.widget.FrameLayout {
    private final LinearLayout inner;
    private StaticGlass glass;
    public Card(Context c) {
        super(c);
        setBackground(roundRect(CARD_FILL, RADIUS, c));

        setClipToOutline(true);
        inner = new LinearLayout(c);
        inner.setOrientation(LinearLayout.VERTICAL);
        addView(inner, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        inner.setPadding(dp(c, PAD), dp(c, PAD / 2f), dp(c, PAD), dp(c, PAD / 2f));

        inner.setClipToPadding(false);
    }

    public void refreshPressGroup() {
        // 已经同步刷新过：取消排队中的那次重复刷新（卡片构建时 addView 会 post，card() 之后又会同步刷新一次）
        pressGroupScheduled = false;
        java.util.List<View> rows = new java.util.ArrayList<>();
        collectRows(inner, rows);
        final int m = rows.size();
        for (int k = 0; k < m; k++) {
            View ch = rows.get(k);
            boolean first = (k == 0), last = (k == m - 1);
            if (SoftUi.isPressable(ch)) {
                SoftUi.applyPressFeedback(ch, first, last, cardPressFill);
            }
        }
        inner.setClipChildren(false);
    }

    private Integer cardPressFill = null;

    public Card setPressFill(int color) {
        cardPressFill = color;
        postRefreshPressGroup();
        return this;
    }

    public Card clearPressFill() {
        cardPressFill = null;
        postRefreshPressGroup();
        return this;
    }
    private static void collectRows(ViewGroup parent, java.util.List<View> out) {
        if (parent == null) return;
        final int n = parent.getChildCount();
        for (int i = 0; i < n; i++) {
            View ch = parent.getChildAt(i);
            if (ch.getVisibility() != View.VISIBLE) continue;
            if (SoftUi.isPressable(ch)) {
                out.add(ch);
            } else if (SoftUi.isRowGroup(ch)) {
                ((ViewGroup) ch).setClipChildren(false);
                ((ViewGroup) ch).setClipToPadding(false);
                collectRows((ViewGroup) ch, out);
            } else {
                out.add(ch);
            }
        }
    }
    @Override public void addView(View child, int index, ViewGroup.LayoutParams params) {
        if (inner != null && child != inner) {
            inner.addView(child, params);
            postRefreshPressGroup();
            return;
        }
        super.addView(child, index, params);
    }
    @Override public void addView(View child) {
        if (inner != null && child != inner) {
            inner.addView(child);
            postRefreshPressGroup();
            return;
        }
        super.addView(child);
    }
    private boolean pressGroupScheduled = false;

    public static void requestRefresh(View v) {
        try {
            android.view.ViewParent p = v == null ? null : v.getParent();
            while (p instanceof android.view.View) {
                if (p instanceof Card) { ((Card) p).postRefreshPressGroup(); return; }
                p = ((android.view.View) p).getParent();
            }
        } catch (Throwable ignored) {}
    }

    public void postRefreshPressGroup() {
        if (pressGroupScheduled) return;
        pressGroupScheduled = true;
        post(new Runnable() {
            @Override public void run() {
                if (!pressGroupScheduled) return; // 期间已经同步刷新过
                pressGroupScheduled = false;
                refreshPressGroup();
            }
        });
    }
    public void enableGlass(float radiusDp, int tintColor) {
        if (glass != null) return;
        setBackground(null);
        glass = new StaticGlass(getContext(), radiusDp, tintColor, RADIUS);
        super.addView(glass, 0, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        glass.start();
    }
}
