package com.copydeep.deepkey.keyboard.fullpage

import android.graphics.Canvas
import android.view.MotionEvent
import com.copydeep.deepkey.core.model.FullPageId
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.theme.KeyboardTheme

/**
 * Self-contained host-level full-page plugin (such as Emoji or Clipboard)
 * mounted into [FullPageHost]. Every installed keyboard pack inherits all
 * registered full pages automatically.
 */
interface KeyboardFullPage {
    val id: FullPageId

    /** Ensures layout caches match [metrics]; invoked outside `onDraw()`. */
    fun ensureLayout(metrics: KeyboardMetrics)

    /** Rebuilds layout caches after metrics/orientation updates while preserving logical position. */
    fun onMetricsChanged(metrics: KeyboardMetrics)

    /** Releases layout caches while inactive. */
    fun clearLayout()

    /** Resets transient state and prepares layout when entering the page. */
    fun onEnter(metrics: KeyboardMetrics)

    /** Cleans up transient state and caches when leaving the page. */
    fun onExit(detaching: Boolean = false)

    /** Cancels active touch/fling/modal state without leaving the page. */
    fun cancelTouch(notifyDeleteEnded: Boolean = true)

    /** Pure read-only canvas draw; must never allocate or rebuild layouts. */
    fun draw(canvas: Canvas, metrics: KeyboardMetrics, theme: KeyboardTheme, languageTag: String)

    /** Handles all touch events while this page owns the keyboard surface. */
    fun onTouchEvent(event: MotionEvent): Boolean
}

/**
 * Registry and lifecycle coordinator for global full-page pickers mounted in
 * the keyboard host, eliminating scattered `when (activePage)` dispatch across
 * rendering, geometry, and touch hosts.
 */
class FullPageHost(
    pages: List<KeyboardFullPage>,
) {
    private val byId: Map<FullPageId, KeyboardFullPage> = pages.associateBy { it.id }

    var activePageId: FullPageId? = null
        private set

    val activePage: KeyboardFullPage?
        get() = activePageId?.let { byId[it] }

    val isActive: Boolean
        get() = activePageId != null

    fun isActive(id: FullPageId): Boolean = activePageId == id

    /**
     * Activates [id] and initializes its layout for [metrics]. Returns `true`
     * if the active page changed.
     */
    fun open(id: FullPageId, metrics: KeyboardMetrics): Boolean {
        val target = byId[id] ?: return false
        if (activePageId == id) return false
        activePage?.onExit(detaching = false)
        activePageId = id
        target.onEnter(metrics)
        return true
    }

    /**
     * Closes the active full page (or only [id] when non-null) and returns the
     * closed [FullPageId], or null when nothing was closed.
     */
    fun close(id: FullPageId? = null, detaching: Boolean = false): FullPageId? {
        val currentId = activePageId ?: return null
        if (id != null && currentId != id) return null
        val current = byId[currentId]
        activePageId = null
        current?.onExit(detaching = detaching)
        return currentId
    }

    /** Refreshes the active page's layout and drops inactive layout caches. */
    fun onMetricsChanged(metrics: KeyboardMetrics) {
        val current = activePage
        for (page in byId.values) {
            if (page === current) {
                page.onMetricsChanged(metrics)
            } else {
                page.clearLayout()
            }
        }
    }

    fun cancelAllTouches(detaching: Boolean = false) {
        for (page in byId.values) {
            page.cancelTouch(notifyDeleteEnded = !detaching)
        }
    }

    /** Releases active state and retained painter/layout caches for all pages on view detach. */
    fun onDetached() {
        activePageId = null
        for (page in byId.values) {
            page.onExit(detaching = true)
        }
    }

    /** Draws the active full page if any; returns `true` when it handled the frame. */
    fun drawActive(
        canvas: Canvas,
        metrics: KeyboardMetrics,
        theme: KeyboardTheme,
        languageTag: String,
    ): Boolean {
        val page = activePage ?: return false
        page.draw(canvas, metrics, theme, languageTag)
        return true
    }

    /** Routes touch events to the active full page if any; returns `true` if consumed. */
    fun dispatchTouchEvent(
        event: MotionEvent,
        metrics: KeyboardMetrics,
        onActionUp: () -> Unit,
    ): Boolean {
        val page = activePage ?: return false
        page.ensureLayout(metrics)
        if (event.actionMasked == MotionEvent.ACTION_UP) onActionUp()
        return page.onTouchEvent(event)
    }
}
