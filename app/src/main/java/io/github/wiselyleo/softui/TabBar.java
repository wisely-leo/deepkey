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
public class TabBar extends android.widget.FrameLayout {
    private final TextView[] labels;
    private final android.widget.FrameLayout inner;
    private int index;
    public TabBar(Context c, String[] items, final OnTab cb) {
        super(c);
        inner = new android.widget.FrameLayout(c);
        addView(inner, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        inner.addView(row, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        int n = (items == null) ? 0 : items.length;
        labels = new TextView[n];
        for (int i = 0; i < n; i++) {
            final int idx = i;
            TextView t = text(c, items[i], TAB_SIZE, TEXT_SECONDARY);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> {
                select(idx);
                if (cb != null) cb.onTab(idx);
            });
            row.addView(t, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            labels[i] = t;
        }
        if (n > 0) applySelection();
    }
    public void setBottomInset(int px) {
        inner.setPadding(0, 0, 0, Math.max(0, px));
    }
    public void select(int i) {
        if (labels.length == 0) return;
        index = Math.max(0, Math.min(labels.length - 1, i));
        applySelection();
    }
    private void applySelection() {
        for (int i = 0; i < labels.length; i++) {
            labels[i].setTextColor(i == index ? TAB_SEL : TEXT_SECONDARY);
        }
    }
}
