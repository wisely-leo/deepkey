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
public class Row extends LinearLayout {
    // DeepKey: 标题列（纵向容器）与可选副标题（G1：行副标题）。
    private LinearLayout titleCol;
    private TextView subView;

    public Row(Context c, String title, View right, boolean divider) {
        super(c);
        setOrientation(VERTICAL);
        LinearLayout line = new LinearLayout(c);
        line.setOrientation(HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(c, ROW_H));
        TextView tv = text(c, title, BODY_SIZE, TEXT_PRIMARY);
        tv.setId(ROW_TITLE_ID);
        // DeepKey: 标题放进纵向容器，供 subtitle() 追加副标题。
        titleCol = new LinearLayout(c);
        titleCol.setOrientation(VERTICAL);
        titleCol.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(titleCol, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) line.addView(right);
        addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (divider) {
            View d = new View(c);
            d.setBackgroundColor(DIVIDER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.5f)));
            d.setLayoutParams(lp);
            addView(d);
        }
    }
    public Row setRowClickSwitch(final Switch sw) {
        if (sw == null) return this;
        setClickable(true);
        setFocusable(true);
        markPressable(this, rowPressFill);
        setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        return this;
    }

    private Integer rowPressFill = null;

    public Row pressFill(int color) {
        rowPressFill = color;
        setTag(PRESS_FILL_TAG, (Integer) color);
        requestRefresh();
        return this;
    }

    public Row clearPressFill() {
        rowPressFill = null;
        setTag(PRESS_FILL_TAG, (Integer) null);
        requestRefresh();
        return this;
    }

    private void requestRefresh() {
        SoftUi.schedulePressGroupRefresh(this);
    }

    public Switch switchView() {
        View v = findSwitch(this);
        return (v instanceof Switch) ? (Switch) v : null;
    }
    public Row setOnToggle(final Switch.OnToggle cb) {
        final View right = findSwitch(this);
        if (right instanceof Switch) {
            ((Switch) right).setOnChange(value -> {
                if (cb != null) cb.onToggle(value);
            });
        }
        setClickable(true);
        setFocusable(true);
        markPressable(this, rowPressFill);
        setOnClickListener(v -> {
            if (right instanceof Switch) {
                Switch sw = (Switch) right;
                sw.setChecked(!sw.isChecked());
            }
        });
        return this;
    }
    private static View findSwitch(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c instanceof Switch) return c;
            if (c instanceof ViewGroup) {
                View r = findSwitch((ViewGroup) c);
                if (r != null) return r;
            }
        }
        return null;
    }
    /**
     * DeepKey: 行副标题（G1）。传 null / 空串可清除已有副标题。
     * 副标题与库内其它副标题一致：{@code SUB_SIZE} + {@code TEXT_SECONDARY} + 2dp 上间距。
     */
    public Row subtitle(CharSequence s) {
        if (s == null || s.length() == 0) {
            if (subView != null && titleCol != null) {
                titleCol.removeView(subView);
                subView = null;
            }
            return this;
        }
        if (subView == null) {
            subView = text(getContext(), s.toString(), SUB_SIZE, TEXT_SECONDARY);
            subView.setTag("softui:row-subtitle");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(getContext(), 2f);
            titleCol.addView(subView, lp);
        } else {
            subView.setText(s);
        }
        return this;
    }

    /** DeepKey: 当前是否带副标题。 */
    public boolean hasSubtitle() {
        return subView != null;
    }

    public Row indent(Context c, float dpExtra) {
        View v = getChildAt(0);
        if (v instanceof LinearLayout) {
            LinearLayout line = (LinearLayout) v;
            if (line.getChildCount() > 0) {
                View title = line.getChildAt(0);
                title.setPadding(dp(c, dpExtra), title.getPaddingTop(),
                        title.getPaddingRight(), title.getPaddingBottom());
            }
        }
        return this;
    }
}
