package com.copydeep.deepkey.ime

import android.graphics.RectF
import android.os.Build
import android.view.View
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.TextBoundsInfoResult
import com.copydeep.deepkey.keyboard.popup.PreviewCursorPopup
import com.copydeep.deepkey.keyboard.style.TrackpadDragMode
import java.util.concurrent.Executor
import java.util.function.Consumer

/**
 * Owns one space-trackpad cursor gesture from long press to release: the drag
 * mode picked for this gesture, the anchor the drag resolves against, the
 * API34 bounds request with its composing-span fallback, and the preview
 * overlay.
 *
 * The whole gesture lives in a single [Session], so there is no set of loose
 * flags that can disagree. [DeepKeyService] only forwards events and applies
 * the landed offset, which keeps the fork's footprint in the upstream service
 * small.
 */
internal class TrackpadCursorController(
    private val host: Host,
) {

    interface Host {
        /** Drag style chosen in settings; read once when the gesture starts. */
        val dragMode: TrackpadDragMode
        val connection: InputConnection?

        /** True while the pinyin buffer owns a composing span in the editor. */
        val chineseComposing: Boolean

        /** Editor caret offset, or -1 when unknown. */
        val cursorIndex: Int

        /** View that hosts the preview overlay, or null before the keyboard exists. */
        val overlayHost: View?

        /** Accent colour for the preview cursor. */
        val accentColor: Int

        fun post(runnable: Runnable)
        fun postDelayed(runnable: Runnable, delayMs: Long)
        fun removeCallbacks(runnable: Runnable)

        /** Applies [offset] to the editor (or to the pinyin caret). */
        fun applyOffset(anchor: PreviewCursorAnchor, offset: Int, refresh: Boolean)
    }

    private class Session(
        val mode: TrackpadDragMode,
        val generation: Int,
    ) {
        var anchor: PreviewCursorAnchor? = null

        /** API34 character boxes for this drag, preferred over [anchor]'s. */
        var bounds: TextBoundsAnchor? = null
        var popup: PreviewCursorPopup? = null

        var hasGeometry = false
        var startX = 0f
        var startTop = 0f
        var startBottom = 0f
        var x = 0f
        var top = 0f
        var bottom = 0f

        var hasReference = false
        var referenceX = 0f
        var referenceY = 0f
        var moved = false

        /** Last offset the direct (non-overlay) drag already applied. */
        var lastAppliedOffset = -1

        /** True while we marked a range as composing only to get bounds. */
        var boxComposing = false

        /** Pending API34 answer timeout for this drag. */
        var fallback: Runnable? = null

        /** Nearest insertion offset to the dragged point from whichever boxes exist. */
        fun locateAtDrag(): Int? {
            val centerY = (top + bottom) / 2f
            return bounds?.locate(x, centerY) ?: anchor?.locate(x, centerY)
        }
    }

    /** Latest anchor reported while idle, so a new gesture starts from it. */
    private var lastAnchor: CursorAnchorInfo? = null
    private var session: Session? = null

    /** Bumped per gesture so a late `requestTextBoundsInfo` answer is ignored. */
    private var generation = 0
    private val hostLocation = IntArray(2)
    private val resultExecutor = Executor { command -> host.post(command) }

    /** Space is held; fetch a fresh anchor before the long press fires. */
    fun onPending() {
        if (!host.dragMode.isActive) return
        requestCursorAnchor()
    }

    fun onStarted() {
        val mode = host.dragMode
        if (!mode.isActive) return
        endSession()
        val current = Session(mode, ++generation)
        session = current
        lastAnchor?.let { attachAnchor(current, PreviewCursorAnchor(it)) }
        if (!requestTextBounds(current)) {
            markComposing(current)
            return
        }
        // If the editor never answers (or answers too late), fall back.
        val fallback = Runnable {
            current.fallback = null
            if (session !== current) return@Runnable
            if (current.bounds != null || current.boxComposing) return@Runnable
            markComposing(current)
        }
        current.fallback = fallback
        host.postDelayed(fallback, TEXT_BOUNDS_FALLBACK_DELAY_MS)
    }

    fun onCursorAnchor(info: CursorAnchorInfo?) {
        if (info == null) return
        lastAnchor = info
        val current = session ?: return
        val anchor = PreviewCursorAnchor(info)
        if (current.hasGeometry) {
            // A newer anchor (for example the one that finally carries
            // character bounds) must be the one the drop resolves against.
            current.anchor = anchor
        } else {
            attachAnchor(current, anchor)
        }
    }

    /**
     * Called with every drag sample while the trackpad is active. Returns
     * true for the whole gesture of an active mode so the step controller
     * never moves the caret alongside the drag.
     */
    fun onDrag(x: Float, y: Float): Boolean {
        val current = session ?: return false
        if (!current.hasGeometry) return true
        if (!current.hasReference) {
            current.hasReference = true
            current.referenceX = x
            current.referenceY = y
            return true
        }
        val dx = x - current.referenceX
        val dy = y - current.referenceY
        current.x = current.startX + dx
        current.top = current.startTop + dy
        current.bottom = current.startBottom + dy
        if (dx != 0f || dy != 0f) current.moved = true
        if (current.mode == TrackpadDragMode.PREVIEW) {
            current.popup?.move(current.x, current.top, current.bottom)
        } else {
            dropAtCurrent(current)
        }
        return true
    }

    fun onStopped() {
        val current = session ?: return
        session = null
        cancelFallback(current)
        current.popup?.hide()
        current.popup = null
        val offset = if (current.moved) current.locateAtDrag() else null
        clearComposing(current)
        val anchor = current.anchor ?: return
        if (offset == null) return
        host.applyOffset(anchor, offset, refresh = true)
    }

    /** Drops the gesture without landing it (input view or session change). */
    fun discard() {
        endSession()
        lastAnchor = null
    }

    /**
     * [TrackpadDragMode.DIRECT]: moves the editor's real caret while the
     * finger drags, using the same geometry the preview cursor would have
     * been dropped at.
     */
    private fun dropAtCurrent(current: Session) {
        val offset = current.locateAtDrag() ?: return
        if (offset == current.lastAppliedOffset) return
        val anchor = current.anchor ?: return
        current.lastAppliedOffset = offset
        host.applyOffset(anchor, offset, refresh = false)
    }

    private fun attachAnchor(current: Session, anchor: PreviewCursorAnchor) {
        val marker = anchor.insertionMarker ?: return
        current.anchor = anchor
        current.startX = marker.centerX()
        current.startTop = marker.top
        current.startBottom = marker.bottom
        current.x = current.startX
        current.top = current.startTop
        current.bottom = current.startBottom
        current.hasGeometry = true
        if (current.mode == TrackpadDragMode.PREVIEW) showOverlay(current)
    }

    private fun showOverlay(current: Session) {
        val view = host.overlayHost ?: return
        val popup = PreviewCursorPopup(view)
        popup.show(current.x, current.top, current.bottom, host.accentColor)
        current.popup = popup
    }

    /** Asks the editor for a one-shot CursorAnchorInfo while Space is held. */
    private fun requestCursorAnchor() {
        val connection = host.connection ?: return
        runCatching { connection.requestCursorUpdates(InputConnection.CURSOR_UPDATE_IMMEDIATE) }
    }

    /**
     * Asks for character boxes through API34's requestTextBoundsInfo, which
     * also covers plain text. Returns false when the call cannot be used and
     * the caller should fall back to the composing-span trick.
     */
    private fun requestTextBounds(current: Session): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        if (host.chineseComposing) return false
        val connection = host.connection ?: return false
        val rect = textAreaOnScreen() ?: return false
        val consumer = Consumer<TextBoundsInfoResult> { result ->
            onTextBoundsResult(current, result)
        }
        return runCatching {
            connection.requestTextBoundsInfo(rect, resultExecutor, consumer)
        }.isSuccess
    }

    private fun onTextBoundsResult(current: Session, result: TextBoundsInfoResult) {
        if (session !== current) return
        val info = result.textBoundsInfo
        if (result.resultCode == TextBoundsInfoResult.CODE_SUCCESS &&
            info != null &&
            info.endIndex > info.startIndex
        ) {
            current.bounds = TextBoundsAnchor(info)
            cancelFallback(current)
            return
        }
        // Editors such as WebView do not implement the call: fall back to
        // the composing-span trick for this drag.
        markComposing(current)
    }

    /** Screen-space area the text field can occupy: everything above our window. */
    private fun textAreaOnScreen(): RectF? {
        val view = host.overlayHost ?: return null
        val metrics = view.resources.displayMetrics
        view.getLocationOnScreen(hostLocation)
        val bottom = if (hostLocation[1] > 0) {
            hostLocation[1].toFloat()
        } else {
            metrics.heightPixels.toFloat()
        }
        return RectF(0f, 0f, metrics.widthPixels.toFloat(), bottom)
    }

    /**
     * Standard editors (AOSP TextView included) only report character bounds
     * for composing text, so a plain caret leaves the preview cursor nothing
     * to snap to. Marking a window of text around the caret as composing for
     * the duration of the drag makes the editor report bounds for it; the
     * characters themselves are untouched and the range is cleared as soon as
     * the finger lifts.
     */
    private fun markComposing(current: Session) {
        if (host.chineseComposing || current.boxComposing) return
        val connection = host.connection ?: return
        val caret = host.cursorIndex
        if (caret < 0) return
        val start = (caret - BOUNDS_RADIUS).coerceAtLeast(0)
        val end = caret + BOUNDS_RADIUS
        val accepted = runCatching { connection.setComposingRegion(start, end) }
            .getOrDefault(false)
        if (!accepted) return
        current.boxComposing = true
        requestCursorAnchor()
    }

    /** Ends the throwaway composing range that only existed to get bounds. */
    private fun clearComposing(current: Session) {
        if (!current.boxComposing) return
        current.boxComposing = false
        runCatching { host.connection?.finishComposingText() }
    }

    private fun cancelFallback(current: Session) {
        current.fallback?.let(host::removeCallbacks)
        current.fallback = null
    }

    /** Tears the gesture down without landing it. */
    private fun endSession() {
        val current = session ?: return
        session = null
        cancelFallback(current)
        current.popup?.hide()
        current.popup = null
        clearComposing(current)
    }

    private companion object {
        /** Characters on each side of the caret marked composing while dragging. */
        const val BOUNDS_RADIUS = 256

        /** How long to wait for a requestTextBoundsInfo answer before falling back. */
        const val TEXT_BOUNDS_FALLBACK_DELAY_MS = 120L
    }
}