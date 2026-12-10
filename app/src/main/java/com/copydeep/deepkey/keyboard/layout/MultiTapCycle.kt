package com.copydeep.deepkey.keyboard.layout

/**
 * Multi-tap state for a key that carries several characters on one face (the
 * nine-key `,。?!` key).
 *
 * A tap inside [windowMs] of the previous tap on the *same* key advances to the
 * next character; anything else restarts at the first one. The caller uses
 * [Result.repeated] to decide whether the previous character has to be deleted
 * first, so one tap run always leaves exactly one character in the editor.
 */
class MultiTapCycle(private val windowMs: Long = 800L) {

    data class Result(val index: Int, val repeated: Boolean)

    private var keyId: String? = null
    private var index = 0
    private var atMs = 0L

    fun tap(keyId: String, count: Int, nowMs: Long): Result {
        if (count <= 0) return Result(0, false)
        val repeated = keyId == this.keyId && nowMs - atMs <= windowMs
        val next = if (repeated) (index + 1) % count else 0
        this.keyId = keyId
        this.index = next
        this.atMs = nowMs
        return Result(next, repeated)
    }

    /**
     * Continues the run from [index] without counting a tap, used when the user
     * picks a variant from the readings row: the next tap then advances past it.
     */
    fun select(index: Int, nowMs: Long) {
        this.index = index.coerceAtLeast(0)
        this.atMs = nowMs
    }

    fun reset() {
        keyId = null
        index = 0
        atMs = 0L
    }
}
