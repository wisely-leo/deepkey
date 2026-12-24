/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.wiselyleo.softui;
/**
 * 毛玻璃采样帧率策略：模糊半径不超过 {@link #SAMPLE_FPS_KNEE_DP}（50dp）时满帧 60fps；
 * 超过后随半径增大逐步降帧（60dp≈50fps、75dp≈40fps、100dp 及以上保持 30fps 下限）。
 * 预测返回跟手动画期间例外（不限帧，由 {@link SoftUiDepth} 维护 {@link #setPredictiveBackActive}）。
 */
final class GlassRate {
    /** 开始降帧的模糊半径门槛（dp）。 */
    static final float SAMPLE_FPS_KNEE_DP = 50f;
    /** 降帧下限（fps）。 */
    static final float SAMPLE_FPS_MIN = 30f;
    /** 满帧（fps）。 */
    static final float SAMPLE_FPS_MAX = 60f;
    private GlassRate() {}
    /** 模糊半径对应的采样帧率（fps）：半径越大越低，最低 30fps。 */
    static float sampleFps(float radiusDp) {
        if (radiusDp <= SAMPLE_FPS_KNEE_DP) return SAMPLE_FPS_MAX;
        float fps = SAMPLE_FPS_MAX * SAMPLE_FPS_KNEE_DP / radiusDp;
        return Math.max(SAMPLE_FPS_MIN, Math.min(SAMPLE_FPS_MAX, fps));
    }
    /** 采样帧间隔（毫秒）；0 表示不限制（满帧）。 */
    static long sampleIntervalMs(float radiusDp) {
        if (radiusDp <= SAMPLE_FPS_KNEE_DP) return 0L;
        return (long) Math.ceil(1000f / sampleFps(radiusDp));
    }
    /** 预测返回跟手 / 收尾动画进行中：玻璃采样不限帧。 */
    private static boolean predictiveBack;
    static void setPredictiveBackActive(boolean active) { predictiveBack = active; }
    static boolean predictiveBackActive() { return predictiveBack; }
}
