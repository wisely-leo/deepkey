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

public class BackActivity extends android.app.Activity {
    private static final class BackEntry {
        final OnClick cb;
        final BackAnim anim;
        BackEntry(OnClick cb, BackAnim anim) {
            this.cb = cb;
            this.anim = anim;
        }
    }
    private final java.util.ArrayList<BackEntry> backStack = new java.util.ArrayList<>();
    private Object dispatcherCallback;
    private boolean dispatcherRegistered;

    /** 注册返回回调（后注册者优先），返回句柄用于注销。 */
    public BackHandle registerBack(final OnClick cb, final BackAnim anim) {
        final BackEntry entry = new BackEntry(cb, anim);
        backStack.add(entry);
        ensureDispatcher();
        final boolean[] done = {false};
        return () -> {
            if (done[0]) return;
            done[0] = true;
            backStack.remove(entry);
            if (backStack.isEmpty()) releaseDispatcher();
        };
    }
    /** 注册返回回调（后注册者优先）。 */
    public BackHandle registerBack(final OnClick cb) {
        return registerBack(cb, null);
    }
    private BackEntry topEntry() {
        return backStack.isEmpty() ? null : backStack.get(backStack.size() - 1);
    }
    private void ensureDispatcher() {
        if (dispatcherRegistered || android.os.Build.VERSION.SDK_INT < 33) return;
        try {
            android.window.OnBackInvokedDispatcher d =
                    getWindow().getOnBackInvokedDispatcher();
            if (d == null) return;
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                final android.window.OnBackAnimationCallback cb =
                        new android.window.OnBackAnimationCallback() {
                            @Override public void onBackStarted(android.window.BackEvent e) {
                                // 弹窗面板打开时，返回手势归面板，页面不再跟手位移（否则页面与面板「打架」）
                                if (SoftUi.hasOpenPanel()) return;
                                BackEntry en = topEntry();
                                if (en != null && en.anim != null) {
                                    en.anim.onBackStarted(e.getSwipeEdge());
                                }
                            }
                            @Override public void onBackProgressed(android.window.BackEvent e) {
                                if (SoftUi.hasOpenPanel()) return;
                                BackEntry en = topEntry();
                                if (en != null && en.anim != null) {
                                    en.anim.onBackProgressed(e.getProgress(), e.getSwipeEdge(), e.getTouchX());
                                }
                            }
                            @Override public void onBackCancelled() {
                                if (SoftUi.hasOpenPanel()) return;
                                BackEntry en = topEntry();
                                if (en != null && en.anim != null) en.anim.onBackCancelled();
                            }
                            @Override public void onBackInvoked() { dispatchBack(); }
                        };
                d.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
                dispatcherCallback = cb;
            } else {
                final android.window.OnBackInvokedCallback cb =
                        new android.window.OnBackInvokedCallback() {
                            @Override public void onBackInvoked() { dispatchBack(); }
                        };
                d.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
                dispatcherCallback = cb;
            }
            dispatcherRegistered = true;
        } catch (Throwable t) {
            reportError("SoftUi", "BackActivity ensureDispatcher failed", t);
        }
    }
    private void releaseDispatcher() {
        if (!dispatcherRegistered) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                Object cbObj = dispatcherCallback;
                if (cbObj instanceof android.window.OnBackInvokedCallback) {
                    android.window.OnBackInvokedDispatcher d =
                            getWindow().getOnBackInvokedDispatcher();
                    if (d != null) {
                        d.unregisterOnBackInvokedCallback(
                                (android.window.OnBackInvokedCallback) cbObj);
                    }
                }
            }
        } catch (Throwable ignored) {}
        dispatcherRegistered = false;
        dispatcherCallback = null;
    }
    @SuppressWarnings("deprecation")
    private void dispatchBack() {
        // 弹窗面板打开时返回键优先关闭面板（面板窗口不接收触摸，按键会落到页面）。
        if (SoftUi.dismissTopPanel()) return;
        BackEntry en = topEntry();
        if (en != null) {
            if (en.anim != null) {
                en.anim.onBackInvoked(() -> { if (en.cb != null) en.cb.onClick(); });
            } else if (en.cb != null) {
                en.cb.onClick();
            }
            return;
        }
        super.onBackPressed();
    }
    // API 33+ 的返回由 OnBackInvokedDispatcher（见 ensureDispatcher）接管；
    // 此重写仅在 API < 33 的旧设备上被系统调用，作为低版本兜底。
    @Override @SuppressWarnings("deprecation")
    @SuppressLint("GestureBackNavigation")
    public void onBackPressed() {
        if (SoftUi.dismissTopPanel()) return;
        BackEntry en = topEntry();
        if (en != null) {
            if (en.anim != null) {
                en.anim.onBackInvoked(() -> { if (en.cb != null) en.cb.onClick(); });
            } else if (en.cb != null) {
                en.cb.onClick();
            }
        } else {
            super.onBackPressed();
        }
    }
    @Override protected void onPause() {
        super.onPause();
        // 一级页面在这里（窗口仍在前台）预抓带毛玻璃的快照，供二级页过渡的模糊覆盖层使用
        try { SoftUi.onActivityPaused(this); } catch (Throwable ignored) {}
    }
    @Override protected void onDestroy() {
        releaseDispatcher();
        backStack.clear();
        SoftUi.onActivityDestroyed(this);
        super.onDestroy();
    }
}
