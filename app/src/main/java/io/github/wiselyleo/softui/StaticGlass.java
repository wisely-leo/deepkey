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
public class StaticGlass extends GlassView {
    public StaticGlass(Context c, float radiusDp, int tint, float cornerDp) {
        super(c, radiusDp, tint, cornerDp);
    }
    @Override void drawSource(Canvas cv) {
        if (relX == Integer.MIN_VALUE) cacheLocation();
        Backdrop.drawInto(cv, relX, relY, srcPaint, this);
    }
}
