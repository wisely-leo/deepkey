package com.copydeep.deepkey.keyboard.theme

import android.content.Context
import android.content.ContextWrapper
import android.graphics.PixelFormat
import android.graphics.drawable.LayerDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.util.WeakHashMap

/**
 * Bridge to the AOSP cross-window background blur API
 * ([Window.setBackgroundBlurRadius], API 31+).
 *
 * The platform blurs what is behind the whole window surface, so this backend
 * only fits a window that is exactly the keyboard. The caller keeps it that
 * way: [KeyboardBackdrop.effectiveQuickPasteStyle] forces the candidate-strip
 * quick-paste presentation, and the IME container collapses the transparent
 * capsule header band while this blur is live.
 *
 * Several OEM builds (ColorOS included) honour the request even when
 * [WindowManager.isCrossWindowBlurEnabled] reports false, so that flag is
 * logged for diagnostics only and never used as a gate.
 *
 * All diagnostics go through [BlurLog], which is a no-op in release builds.
 */
internal object NativeWindowBlur {
    const val TAG = "DeepKeyNativeBlur"

    /** Live blur radius per view; presence in the map means the request went through. */
    private val activeRadii = WeakHashMap<View, Int>()
    private val savedFormats = WeakHashMap<View, Int>()

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /** True while the native window blur request is live for [view]. */
    fun isActive(view: View): Boolean = synchronized(activeRadii) { activeRadii.containsKey(view) }

    /**
     * Requests a background blur of [radiusPx] on the window carrying [view].
     * Repeated calls with the same radius are no-ops.
     *
     * @return true when the window blur request is live for [view].
     */
    fun apply(view: View, radiusPx: Int): Boolean {
        if (!isSupported()) return false
        synchronized(activeRadii) {
            if (activeRadii[view] == radiusPx) return true
        }
        val window = windowOf(view) ?: return false
        val formatBefore = window.attributes.format
        // AOSP blurs what is *behind* the window surface, so the surface needs an
        // alpha channel for the blur to show under our translucent scrim.
        if (!PixelFormat.formatHasAlpha(formatBefore)) {
            synchronized(savedFormats) {
                if (!savedFormats.containsKey(view)) savedFormats[view] = formatBefore
            }
            runCatching { window.setFormat(PixelFormat.TRANSLUCENT) }
                .onFailure { BlurLog.w(TAG, "setFormat(TRANSLUCENT) failed", it) }
        }
        val callOk = runCatching { window.setBackgroundBlurRadius(radiusPx) }
            .onFailure { BlurLog.w(TAG, "setBackgroundBlurRadius failed", it) }
            .isSuccess
        BlurLog.i(TAG) {
            val crossEnabled = runCatching {
                window.context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled()
            }.getOrNull()
            "apply radiusPx=$radiusPx ok=$callOk crossWindowBlur=$crossEnabled " +
                "sdk=${Build.VERSION.SDK_INT} format=$formatBefore->${window.attributes.format} " +
                "decorBg=${describeBackground(window)}"
        }
        if (!callOk) return false
        synchronized(activeRadii) { activeRadii[view] = radiusPx }
        return true
    }

    /** Clears the blur radius, restores the window format and drops [view] state. */
    fun release(view: View) {
        val radius = synchronized(activeRadii) { activeRadii.remove(view) }
        val saved = synchronized(savedFormats) { savedFormats.remove(view) }
        if (radius == null && saved == null) return
        val window = windowOf(view)
        if (window != null) {
            if (radius != null) {
                runCatching { window.setBackgroundBlurRadius(0) }
                    .onFailure { BlurLog.w(TAG, "clear blur failed", it) }
            }
            if (saved != null) {
                runCatching { window.setFormat(saved) }
                    .onFailure { BlurLog.w(TAG, "restore format failed", it) }
            }
        }
        BlurLog.i(TAG) { "release hadBlur=${radius != null} restoredFormat=$saved" }
    }

    private fun describeBackground(window: Window): String = runCatching {
        val bg = window.decorView.background
        when (bg) {
            null -> "null"
            is LayerDrawable -> "Layer[" +
                (0 until bg.numberOfLayers).joinToString(",") {
                    bg.getDrawable(it)?.javaClass?.simpleName ?: "null"
                } + "]"
            else -> bg.javaClass.simpleName
        }
    }.getOrElse { "err:" + it.javaClass.simpleName }

    private fun windowOf(view: View): Window? {
        var ctx: Context? = view.context
        while (ctx != null) {
            if (ctx is InputMethodService) {
                return runCatching { ctx.window?.window }.getOrNull()
            }
            ctx = (ctx as? ContextWrapper)?.baseContext
        }
        return null
    }
}
