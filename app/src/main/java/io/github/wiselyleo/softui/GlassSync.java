/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.wiselyleo.softui;

import android.view.View;
import android.view.ViewTreeObserver;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

final class GlassSync {
    static final int[] LOC1 = new int[2], LOC2 = new int[2];
    private static final ArrayList<WeakReference<GlassView>> VIEWS = new ArrayList<>();
    /** 注册去重（O(1)）：原来每次注册都线性扫一遍 VIEWS，开启「全部控件毛玻璃」时是 O(N²)。 */
    private static final WeakHashMap<GlassView, Boolean> REGISTERED = new WeakHashMap<>();
    /** 毛玻璃文字（FxText）：滚动 / 刷新时同样要实时重采样背后的模糊背景。 */
    private static final ArrayList<WeakReference<FxText>> TEXTS = new ArrayList<>();
    private static final WeakHashMap<FxText, Boolean> TEXT_REGISTERED = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> WATCHED = new WeakHashMap<>();
    private static final android.graphics.Rect TMP_RECT = new android.graphics.Rect();
    /**
     * 每个滚动容器（ScrollView）各自挂一份滚动监听。
     * 旧实现是全局只挂一个（hooked / hookedTvo）：系统深浅色切换时多个 Activity 同时
     * recreate()，后台 Activity 的 ScrollView 会把全局挂载顶掉（随后它 stop / destroy
     * 又把挂载清掉），前台页面已挂过的 ScrollView 不会再重挂，接收不到滚动回调，
     * relX / relY 不再更新，毛玻璃就“冻结”了；只能在界面里重建页面刷一次才好。
     * 按容器各自挂载后，谁的窗口在滚动谁自己回调，互不干扰。
     */
    private static final WeakHashMap<View, Hook> HOOKS = new WeakHashMap<>();
    private static boolean pending;
    private static long pendingAt;
    private static int ticks;

    private static final class Hook {
        /**
         * 弱引用观察者：ViewTreeObserver 通过 AttachInfo 反向引用整棵视图树（包含本 map 的 key），
         * 这里若强引用它，WeakHashMap 的条目就永远不可能随 key 一起回收（值引用键泄漏）。
         */
        final WeakReference<ViewTreeObserver> tvoRef;
        final ViewTreeObserver.OnScrollChangedListener listener;
        Hook(ViewTreeObserver tvo, ViewTreeObserver.OnScrollChangedListener listener) {
            this.tvoRef = new WeakReference<>(tvo);
            this.listener = listener;
        }
    }

    private GlassSync() {}
    static void register(GlassView v) {
        if (v == null) return;
        if (REGISTERED.put(v, Boolean.TRUE) != null) return;
        prune();
        VIEWS.add(new WeakReference<>(v));
    }
    static void registerText(FxText t) {
        if (t == null) return;
        if (TEXT_REGISTERED.put(t, Boolean.TRUE) != null) return;
        prune();
        TEXTS.add(new WeakReference<>(t));
    }
    static void attach(final View sc) {
        if (sc == null) return;
        hook(sc);
        if (WATCHED.put(sc, Boolean.TRUE) == null) {
            sc.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { hook(v); }
                @Override public void onViewDetachedFromWindow(View v) { unhook(v); }
            });
        }
    }
    private static void hook(final View sc) {
        ViewTreeObserver tvo = sc.getViewTreeObserver();
        Hook old = HOOKS.get(sc);
        if (old != null && old.tvoRef.get() == tvo) return;
        if (old != null) {
            ViewTreeObserver oldTvo = old.tvoRef.get();
            if (oldTvo != null) {
                try { oldTvo.removeOnScrollChangedListener(old.listener); } catch (Throwable ignored) {}
            }
            HOOKS.remove(sc);
        }
        final WeakReference<View> ref = new WeakReference<>(sc);
        ViewTreeObserver.OnScrollChangedListener l = () -> {
            long now = android.os.SystemClock.uptimeMillis();
            if (pending && now - pendingAt < 96L) return;
            pending = true;
            pendingAt = now;
            View v = ref.get();
            if (v == null) { pending = false; return; }
            v.post(() -> { pending = false; tick(); });
        };
        tvo.addOnScrollChangedListener(l);
        HOOKS.put(sc, new Hook(tvo, l));
        if (SoftUi.diagEnabled()) {
            SoftUi.diag("滚动监听挂载: sv@" + Integer.toHexString(System.identityHashCode(sc))
                    + " tvo@" + Integer.toHexString(System.identityHashCode(tvo))
                    + " 监听数=" + HOOKS.size());
        }
    }
    static void unhook(final View sc) {
        if (sc == null) return;
        Hook h = HOOKS.remove(sc);
        if (h != null) {
            ViewTreeObserver tvo = h.tvoRef.get();
            if (tvo != null) {
                try { tvo.removeOnScrollChangedListener(h.listener); } catch (Throwable ignored) {}
            }
        }
    }
    static void unhookIfDetached() {
        try {
            Iterator<Map.Entry<View, Hook>> it = HOOKS.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<View, Hook> e = it.next();
                View sc = e.getKey();
                if (sc != null && sc.isAttachedToWindow()) continue;
                Hook h = e.getValue();
                if (h != null) {
                    ViewTreeObserver tvo = h.tvoRef.get();
                    if (tvo != null) {
                        try { tvo.removeOnScrollChangedListener(h.listener); } catch (Throwable ignored) {}
                    }
                }
                it.remove();
            }
        } catch (Throwable ignored) {}
    }
    private static void tick() {
        prune();
        ticks++;
        int alive = 0;
        for (int i = 0; i < VIEWS.size(); i++) {
            GlassView v = VIEWS.get(i).get();
            if (v == null || !v.isAttachedToWindow()) continue;
            if (!v.isShown()) continue;
            // 滚动出可视区的玻璃层不需要跟着滚动刷新（滚回来时下一帧滚动回调会补上）
            if (!v.getGlobalVisibleRect(TMP_RECT)) continue;
            v.onTick();
            alive++;
        }
        for (int i = 0; i < TEXTS.size(); i++) {
            FxText t = TEXTS.get(i).get();
            if (t == null || !t.isAttachedToWindow()) continue;
            if (!t.isShown()) continue;
            if (!t.getGlobalVisibleRect(TMP_RECT)) continue;
            t.onGlassTick(false);
        }
        if (SoftUi.diagEnabled() && (ticks <= 3 || ticks % 120 == 0)) {
            SoftUi.diag("tick#" + ticks + " 层数=" + alive + " 监听数=" + HOOKS.size());
        }
    }
    static void refresh() {
        prune();
        for (int i = 0; i < VIEWS.size(); i++) {
            GlassView v = VIEWS.get(i).get();
            if (v == null || !v.isAttachedToWindow()) continue;
            v.doTick(true);
        }
        for (int i = 0; i < TEXTS.size(); i++) {
            FxText t = TEXTS.get(i).get();
            if (t == null || !t.isAttachedToWindow()) continue;
            t.onGlassTick(true);
        }
    }
    private static void prune() {
        for (int i = VIEWS.size() - 1; i >= 0; i--) {
            if (VIEWS.get(i).get() == null) VIEWS.remove(i);
        }
        for (int i = TEXTS.size() - 1; i >= 0; i--) {
            if (TEXTS.get(i).get() == null) TEXTS.remove(i);
        }
    }
}
