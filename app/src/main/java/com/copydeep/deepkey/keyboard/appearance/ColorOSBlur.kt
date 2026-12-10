package com.copydeep.deepkey.keyboard.appearance

import android.graphics.drawable.Drawable
import android.view.View
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * ColorOS (OPPO / OnePlus / realme) private backdrop-blur bridge.
 *
 * Routes through the whitelisted `com.oplus.view.ViewRootManager` wrapper instead of the
 * @hide `ViewRootImpl#createBackgroundBlurDrawable()`, so plain reflection works from an
 * ordinary app process: no root, no LSPosed, no extra permission, no network.
 *
 * On every other ROM the single class lookup below fails once and all entry points become
 * no-ops, so callers may invoke it unconditionally.
 */
internal object ColorOSBlur {

    private const val MANAGER_CLASS = "com.oplus.view.ViewRootManager"
    private const val RETRY_DELAY_MS = 200L
    private const val MAX_ATTEMPTS = 4

    private var ctor: Constructor<*>? = null
    private var getDrawable: Method? = null
    private var setBlurRadius: Method? = null
    private var setColor: Method? = null
    private var setCornerRadius: Method? = null
    private var resolved = false

    private class Session(
        val manager: Any,
        val drawable: Drawable,
        val originalBackground: Drawable?,
    )

    private val sessions = WeakHashMap<View, Session>()

    /**
     * Views that currently want a blur layer. Kept separate from [sessions] so a release
     * that arrives while the first install is still posted cancels it instead of letting
     * it land a frame later.
     */
    private val desired = WeakHashMap<View, Boolean>()

    fun isSupported(): Boolean {
        if (!resolved) resolve()
        return ctor != null
    }

    private fun resolve() {
        synchronized(this) {
            if (resolved) return
            resolved = true
            try {
                val cls = Class.forName(MANAGER_CLASS)
                ctor = cls.getConstructor(View::class.java)
                getDrawable = cls.getMethod("getBackgroundBlurDrawable")
                setBlurRadius = cls.getMethod("setBlurRadius", Int::class.javaPrimitiveType!!)
                setColor = runCatching {
                    cls.getMethod("setColor", Int::class.javaPrimitiveType!!)
                }.getOrNull()
                setCornerRadius = runCatching {
                    cls.getMethod("setCornerRadius", Float::class.javaPrimitiveType!!)
                }.getOrNull()
            } catch (t: Throwable) {
                ctor = null
                getDrawable = null
                setBlurRadius = null
                setColor = null
                setCornerRadius = null
            }
        }
    }

    /**
     * Installs the blur drawable when needed; otherwise only refreshes its parameters so a
     * theme/size change never registers a second blur layer.
     *
     * @return true when a blur drawable is currently attached to [view].
     */
    fun attachOrUpdate(view: View, radiusPx: Int, tint: Int, cornerPx: Float = 0f): Boolean {
        if (!isSupported()) return false
        synchronized(desired) { desired[view] = true }
        val existing = synchronized(sessions) { sessions[view] }
        if (existing != null) {
            applyParams(existing.manager, radiusPx, tint, cornerPx)
            return true
        }
        view.post { install(view, radiusPx, tint, cornerPx, MAX_ATTEMPTS) }
        return false
    }

    /** True while a blur drawable is installed on [view]; used by the draw path. */
    fun isActive(view: View): Boolean = synchronized(sessions) { sessions.containsKey(view) }

    /**
     * Releases the blur layer and restores whatever background the view owned before.
     * Never sets a null background: the host may have painted one itself.
     */
    fun detach(view: View) {
        synchronized(desired) { desired.remove(view) }
        val session = synchronized(sessions) { sessions.remove(view) } ?: return
        runCatching { session.drawable.setVisible(false, false) }
        view.background = session.originalBackground
        view.invalidate()
    }

    private fun install(view: View, radiusPx: Int, tint: Int, cornerPx: Float, attemptsLeft: Int) {
        if (synchronized(desired) { desired[view] } != true) return
        if (synchronized(sessions) { sessions.containsKey(view) }) return

        // getViewRootImpl() is null until the view is attached, which surfaces here as a
        // null manager; the drawable is likewise null for a detached view.
        val manager = runCatching { ctor?.newInstance(view) }.getOrNull()
        if (manager == null) {
            retry(view, radiusPx, tint, cornerPx, attemptsLeft)
            return
        }
        val drawable = runCatching { getDrawable?.invoke(manager) as? Drawable }.getOrNull()
        if (drawable == null) {
            retry(view, radiusPx, tint, cornerPx, attemptsLeft)
            return
        }

        applyParams(manager, radiusPx, tint, cornerPx)
        val original = view.background
        synchronized(sessions) { sessions[view] = Session(manager, drawable, original) }
        view.background = drawable
        view.invalidate()
    }

    private fun retry(view: View, radiusPx: Int, tint: Int, cornerPx: Float, attemptsLeft: Int) {
        if (attemptsLeft <= 0) return
        if (synchronized(desired) { desired[view] } != true) return
        if (!view.isAttachedToWindow) return
        view.postDelayed(
            { install(view, radiusPx, tint, cornerPx, attemptsLeft - 1) },
            RETRY_DELAY_MS,
        )
    }

    private fun applyParams(manager: Any, radiusPx: Int, tint: Int, cornerPx: Float) {
        runCatching { setBlurRadius?.invoke(manager, radiusPx) }
        runCatching { setColor?.invoke(manager, tint) }
        runCatching { setCornerRadius?.invoke(manager, cornerPx) }
    }
}