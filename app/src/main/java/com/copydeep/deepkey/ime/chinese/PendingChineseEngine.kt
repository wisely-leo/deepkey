package com.copydeep.deepkey.ime.chinese

/**
 * Lightweight placeholder engine used during the brief cold-start window while
 * librime is starting (or if the native engine is unavailable).
 *
 * Keeps typed pinyin letters buffered in the editor's composing span without
 * producing fake candidates; once [RimeChineseEngine] becomes ready, the
 * buffered letters are restored into Rime so the user never loses input.
 */
class PendingChineseEngine : ChineseEngine {

    private var buffer = ""
    private var state: ComposingState? = null

    override val composing: ComposingState?
        get() = state

    override fun input(letter: Char): ComposingState? {
        val lower = letter.lowercaseChar()
        if (lower !in 'a'..'z' || buffer.length >= ChineseEngine.MAX_BUFFER) return state
        buffer += lower
        return ComposingState(buffer, emptyList()).also { state = it }
    }

    override fun backspace(): ComposingState? {
        if (buffer.isEmpty()) return null
        buffer = buffer.dropLast(1)
        state = if (buffer.isEmpty()) null else ComposingState(buffer, emptyList())
        return state
    }

    override fun select(index: Int): CandidateSelection? = null

    override fun commit(): String? {
        if (buffer.isEmpty()) return null
        // The buffer may carry manual syllable separators; they are display
        // sugar, never literal text.
        val raw = buffer.filter { it in 'a'..'z' }
        reset()
        return raw
    }

    override fun restore(buffer: String): ComposingState? {
        reset()
        val sanitized = ChineseEngine.sanitizePinyinBuffer(buffer)
        if (sanitized.isEmpty()) return null
        this.buffer = sanitized
        return ComposingState(sanitized, emptyList()).also { state = it }
    }

    override fun reset() {
        buffer = ""
        state = null
    }
}
