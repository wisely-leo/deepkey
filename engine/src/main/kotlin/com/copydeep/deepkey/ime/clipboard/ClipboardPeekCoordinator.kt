package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.core.spi.MainScheduler

/**
 * Owns the one-shot "fresh copy" chip parked at the head of the candidate
 * strip: a new copy is offered for [ttlMs] once, is dropped as soon as the
 * user starts typing, and is never restored after a focus change if it was
 * already shown, dismissed, or expired.
 *
 * Pure Kotlin (scheduler + callbacks) so the timing rules stay JVM-testable;
 * the view side only draws whatever [Target.setClipboardPeek] receives.
 */
class ClipboardPeekCoordinator(
    private val scheduler: MainScheduler,
    private val target: Target,
    private val isKeyboardShown: () -> Boolean,
    private val isEligible: () -> Boolean,
    private val isDestroyed: () -> Boolean = { false },
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    /** View side of the chip; returning false means no keyboard view is attached yet. */
    interface Target {
        fun setClipboardPeek(text: String?): Boolean
    }

    /** Newest copied text offered by the chip, or null when none is parked. */
    private var peekText: String? = null

    /** Copy time + [ttlMs]: the chip is only offered inside this window. */
    private var deadlineMs = 0L

    /** The current copy has already been shown once; focus must not re-park it. */
    private var shown = false

    /** The user typed, pasted, or the window elapsed; never restore this copy. */
    private var dismissed = false

    /** Invalidates the pending expiry runnable when a new copy or dismissal wins. */
    private var generation = 0

    /**
     * A fresh copy landed while the IME process is alive: start its one-shot
     * window and park a short label at the head of the strip.
     */
    fun onCopied(text: String) {
        if (text.isBlank() || isDestroyed()) return
        generation += 1
        val current = generation
        peekText = text
        deadlineMs = nowMs() + ttlMs
        shown = false
        dismissed = false
        scheduler.postDelayed(
            { if (generation == current) expire() },
            ttlMs,
        )
        if (isKeyboardShown()) showOnce()
    }

    /**
     * Called when the input view starts: only a copy that has not been shown
     * yet may appear. A copy that already appeared, was dismissed by typing,
     * or is older than [ttlMs] is never restored.
     */
    fun onViewShown() {
        if (peekText == null || dismissed) {
            target.setClipboardPeek(null)
            return
        }
        if (!withinWindow()) {
            expire()
            return
        }
        if (!shown) showOnce()
    }

    /**
     * The user started typing (or otherwise chose normal input): drop the chip
     * immediately and do not restore it for this copy.
     */
    fun onTyping() {
        if (peekText != null || shown) dismiss()
    }

    /** The user tapped the chip: returns the offered text and drops the chip. */
    fun takeSelection(): String? {
        val text = peekText ?: return null
        dismiss()
        return text
    }

    /**
     * A clipboard page record was inserted: the parked chip is obsolete. Unlike
     * [onTyping] this always clears the chip.
     */
    fun dismiss() {
        generation += 1
        dismissed = true
        peekText = null
        shown = false
        deadlineMs = 0L
        target.setClipboardPeek(null)
    }

    /** Ends the current copy's offer without letting focus re-create it. */
    private fun expire() {
        generation += 1
        dismissed = true
        peekText = null
        shown = false
        deadlineMs = 0L
        target.setClipboardPeek(null)
    }

    /**
     * Shows the current copy at most once. The view keeps the label across
     * refreshes until [expire] or [dismiss] clears it; a focus change must not
     * park the same copy again.
     */
    private fun showOnce() {
        val text = peekText ?: return
        if (dismissed || shown) return
        if (!withinWindow()) {
            expire()
            return
        }
        if (!isEligible()) return
        if (!target.setClipboardPeek(text)) return
        shown = true
    }

    private fun withinWindow(): Boolean = nowMs() <= deadlineMs

    companion object {
        /** A copied text is offered for 15 seconds, then it disappears for good. */
        const val DEFAULT_TTL_MS = 15_000L
    }
}
