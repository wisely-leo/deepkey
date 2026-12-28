package com.copydeep.deepkey.packs.zht9

/**
 * Punctuation sets supporting iOS 18 T9 tap-to-cycle composing input:
 * - Letters page `,。?!`: cycles full-width `， → 。 → ？ → ！ → ，`.
 * - Numbers page `.,:`: cycles half-width `. → , → : → .`.
 */
enum class T9PunctSet(
    val keyId: String,
    val cycle: List<String>,
    val stripCandidates: List<String>,
) {
    CHINESE(
        keyId = T9FlickSpec.KEY_PUNCT_ZH,
        cycle = T9FlickSpec.ZH_PUNCT_CYCLE,
        stripCandidates = listOf(
            "。", "？", "！", "……", "～", "#", "：", "、", "“”",
            "；", "（", "）", "《", "》", "—", "·",
        ),
    ),
    NUMERIC(
        keyId = T9FlickSpec.KEY_PUNCT_NUM,
        cycle = T9FlickSpec.NUM_PUNCT_CYCLE,
        stripCandidates = listOf(
            ",", ":", "-", "/", "%", "¥", "$", "@", "#", "^",
            "_", "+", "=", "?",
        ),
    );

    companion object {
        fun forKeyId(keyId: String): T9PunctSet? = entries.firstOrNull { it.keyId == keyId }
    }
}

/**
 * Pure-Kotlin state machine for T9 punctuation tap cycling (`,。?!` and `.,:`).
 *
 * First tap writes the first punctuation mark as composing text in the editor,
 * highlights the punctuation key, shows the punctuation expansion row in the
 * candidate strip, and starts a confirmation timeout (default 850ms). Repeated
 * taps within the window replace the composing character in place and reset the
 * timer. Timeout or any other action confirms the current mark in place; tapping
 * a candidate in the expansion row replaces the composing mark immediately.
 */
class T9PunctuationCycler(
    private val host: Host,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {

    interface Host {
        fun scheduleTimeout(delayMs: Long, action: () -> Unit)
        fun cancelTimeout()
        fun setComposingPunctuation(text: String)
        fun commitReplacement(text: String)
        fun finishComposingPunctuation()
        fun clearComposingPunctuation()
        fun onStateChanged(activeKeyId: String?, stripCandidates: List<String>?)
    }

    var activeSet: T9PunctSet? = null
        private set

    var cycleIndex: Int = -1
        private set

    private var timeoutPaused = false

    val isActive: Boolean
        get() = activeSet != null

    val activeKeyId: String?
        get() = activeSet?.keyId

    /**
     * Starts or advances the punctuation cycle for [set] and returns the active mark.
     *
     * When [allowComposing] is false (strictly numeric or numeric-password fields
     * where the candidate strip is hidden), confirms any prior cycle and commits
     * the primary mark directly without opening a composing span.
     */
    fun tap(set: T9PunctSet, allowComposing: Boolean = true): String {
        if (!allowComposing) {
            confirm()
            val primary = set.cycle.first()
            host.commitReplacement(primary)
            return primary
        }
        val current = activeSet
        if (current != null && current != set) {
            confirm()
        }
        val nextIndex = if (activeSet == set) {
            (cycleIndex + 1) % set.cycle.size
        } else {
            0
        }
        activeSet = set
        cycleIndex = nextIndex
        timeoutPaused = false
        val text = set.cycle[nextIndex]
        host.setComposingPunctuation(text)
        host.onStateChanged(set.keyId, set.stripCandidates)
        armTimeout()
        return text
    }

    /**
     * Replaces the active composing punctuation with [text] chosen from the
     * expansion candidate strip and ends the cycle.
     */
    fun selectCandidate(text: String): Boolean {
        if (activeSet == null) return false
        clearInternal()
        host.commitReplacement(text)
        host.onStateChanged(null, null)
        return true
    }

    /** Removes the active composing punctuation on Backspace and ends the cycle. */
    fun backspace(): Boolean {
        if (activeSet == null) return false
        clearInternal()
        host.clearComposingPunctuation()
        host.onStateChanged(null, null)
        return true
    }

    /** Confirms the active composing punctuation in place and ends the cycle. */
    fun confirm(): Boolean {
        if (activeSet == null) return false
        clearInternal()
        host.finishComposingPunctuation()
        host.onStateChanged(null, null)
        return true
    }

    /**
     * Pauses the auto-confirm timer while the user browses the expanded
     * punctuation candidate panel; collapsing without selecting re-arms the timer.
     */
    fun setPanelExpanded(expanded: Boolean) {
        if (activeSet == null) return
        if (expanded) {
            timeoutPaused = true
            host.cancelTimeout()
        } else if (timeoutPaused) {
            timeoutPaused = false
            armTimeout()
        }
    }

    /** Clears state without mutating the editor (used on service teardown / input finish). */
    fun reset() {
        val wasActive = activeSet != null
        clearInternal()
        if (wasActive) {
            host.onStateChanged(null, null)
        }
    }

    private fun armTimeout() {
        host.cancelTimeout()
        if (timeoutPaused || timeoutMs <= 0L) return
        host.scheduleTimeout(timeoutMs) {
            confirm()
        }
    }

    private fun clearInternal() {
        host.cancelTimeout()
        activeSet = null
        cycleIndex = -1
        timeoutPaused = false
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = T9FlickSpec.DEFAULT_CYCLE_TIMEOUT_MS
    }
}
