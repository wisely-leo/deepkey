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

final class Effects {
    static boolean selfBlur(View v, float r) {
        if (android.os.Build.VERSION.SDK_INT < 31) return false;
        try {
            float px = Math.max(0.1f, dp(v.getContext(), r));
            v.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                    px, px, android.graphics.Shader.TileMode.CLAMP));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
