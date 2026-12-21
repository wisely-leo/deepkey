package com.copydeep.deepkey.ime.clipboard

/**
 * Pure Kotlin state machine for the floating quick-paste clipboard capsule.
 *
 * Tracks the latest fresh unconsumed clip, enforces the freshness window, and
 * coordinates invalidation when the clip is pasted/dismissed, replaced by a
 * sensitive or empty system clip, deleted from Recent history, or disabled in
 * settings.
 */
class ClipboardCapsuleState(
    private val freshnessMs: Long = DEFAULT_FRESHNESS_MS,
    private val nowElapsedMs: () -> Long,
    private val nowWallMs: () -> Long,
) {
    private var pendingText: String? = null
    private var capturedAtElapsedMs: Long = 0L

    val hasPending: Boolean
        get() = pendingText != null

    /**
     * Records a newly observed system clip if Quick Paste is [enabled] and the
     * clip is fresh (always true for live listener callbacks; wall-clock checked
     * for startup/focus sync). Clears any stale earlier pending clip whenever a
     * newer clip fails eligibility so an outdated capsule is never left active.
     * Returns true when the capsule should present.
     */
    fun onClipCaptured(
        text: String,
        clipTimestampMs: Long,
        fromListener: Boolean,
        enabled: Boolean,
    ): Boolean {
        if (!enabled) {
            pendingText = null
            return false
        }
        val ageMs = if (fromListener) {
            0L
        } else {
            if (clipTimestampMs <= 0L) {
                pendingText = null
                return false
            }
            val rawAge = nowWallMs() - clipTimestampMs
            if (rawAge < -CLOCK_SKEW_TOLERANCE_MS || rawAge > freshnessMs) {
                pendingText = null
                return false
            }
            rawAge.coerceAtLeast(0L)
        }
        pendingText = text
        capturedAtElapsedMs = nowElapsedMs() - ageMs
        return true
    }

    /** Returns the pending unconsumed clip if still enabled and within [freshnessMs]. */
    fun pendingText(enabled: Boolean): String? {
        if (!enabled) return null
        val text = pendingText ?: return null
        if (nowElapsedMs() - capturedAtElapsedMs > freshnessMs) {
            pendingText = null
            return null
        }
        return text
    }

    /** Marks the active capsule consumed (tapped to paste or dismissed via `x`). */
    fun consume() {
        pendingText = null
    }

    /**
     * Consumes the pending capsule when [text] matches (e.g., pasted from or
     * deleted on the full-page clipboard). Returns true if a pending capsule
     * was cleared.
     */
    fun consumeIfMatches(text: String): Boolean {
        if (pendingText != text) return false
        pendingText = null
        return true
    }

    /**
     * Clears any pending capsule (system clipboard cleared or replaced by a
     * sensitive/non-text clip, Recent cleared, or Quick Paste disabled).
     * Returns true if a pending capsule was cleared.
     */
    fun invalidate(): Boolean {
        if (pendingText == null) return false
        pendingText = null
        return true
    }

    companion object {
        const val DEFAULT_FRESHNESS_MS = 3L * 60L * 1000L
        private const val CLOCK_SKEW_TOLERANCE_MS = 5_000L
    }
}
