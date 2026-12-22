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

public class BackdropView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    public BackdropView(Context c) {
        super(c);
        p.setDither(true);
    }
    public void setBitmap(android.graphics.Bitmap b) {
        Backdrop.setSource(b, this);
        invalidate();
    }
    public android.graphics.Bitmap getBitmap() { return Backdrop.src; }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // 构造时 setBitmap 还没 attach（getRootView 不是 DecorView），attach 后按当前窗口重新登记锚点
        if (Backdrop.src != null) Backdrop.setSource(Backdrop.src, this);
    }
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        invalidate();
    }
    @Override protected void onDraw(Canvas cv) {
        if (!Backdrop.ready()) return;
        Backdrop.drawInto(cv, 0, 0, p, this);
    }
}
