package com.copydeep.deepkey.packs.zht9

import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.keyboard.kit.FlickDirection
import com.copydeep.deepkey.keyboard.kit.FlickGridSpec
import com.copydeep.deepkey.keyboard.kit.FlickOption
import com.copydeep.deepkey.keyboard.kit.GridKeyDirections

/** Cardinal direction for T9 4-way flick bubbles and cross / inverted-T long-press popups. */
typealias T9FlickDirection = FlickDirection

/** Character mapped to one direction of a flickable T9 key. */
typealias T9FlickOption = FlickOption

/** Directional mapping for a flickable T9 key (the 8 letter keys + `,。?!` + `.,:`). */
typealias T9KeyDirections = GridKeyDirections

/**
 * Single source of truth for T9 flick/cross-popup directional mappings and
 * key-role classification on portrait/landscape T9 grid pages.
 */
object T9FlickSpec : FlickGridSpec {

    const val KEY_PUNCT_ZH = "t9:punct_zh"
    const val KEY_PUNCT_NUM = "t9:punct_num"
    const val DEFAULT_CYCLE_TIMEOUT_MS = 850L

    fun letterKeyId(digit: Int): String = "t9:letter:$digit"

    val ZH_PUNCT_CYCLE: List<String> = listOf("，", "。", "？", "！")
    val NUM_PUNCT_CYCLE: List<String> = listOf(".", ",", ":")

    private fun letter3(a: Char, b: Char, c: Char) = T9KeyDirections(
        left = letterOption(a),
        up = letterOption(b),
        right = letterOption(c),
        down = null,
    )

    private fun letter4(a: Char, b: Char, c: Char, d: Char) = T9KeyDirections(
        left = letterOption(a),
        up = letterOption(b),
        right = letterOption(c),
        down = letterOption(d),
    )

    private fun letterOption(lower: Char) = T9FlickOption(
        displayLabel = lower.uppercaseChar().toString(),
        commitText = lower.toString(),
        isLetterToken = true,
    )

    private fun punctOption(symbol: String) = T9FlickOption(
        displayLabel = symbol,
        commitText = symbol,
        isLetterToken = false,
    )

    private val BY_KEY_ID: Map<String, T9KeyDirections> = mapOf(
        letterKeyId(2) to letter3('a', 'b', 'c'),
        letterKeyId(3) to letter3('d', 'e', 'f'),
        letterKeyId(4) to letter3('g', 'h', 'i'),
        letterKeyId(5) to letter3('j', 'k', 'l'),
        letterKeyId(6) to letter3('m', 'n', 'o'),
        letterKeyId(7) to letter4('p', 'q', 'r', 's'),
        letterKeyId(8) to letter3('t', 'u', 'v'),
        letterKeyId(9) to letter4('w', 'x', 'y', 'z'),
        KEY_PUNCT_ZH to T9KeyDirections(
            left = punctOption(ZH_PUNCT_CYCLE[0]),
            up = punctOption(ZH_PUNCT_CYCLE[1]),
            right = punctOption(ZH_PUNCT_CYCLE[2]),
            down = punctOption(ZH_PUNCT_CYCLE[3]),
        ),
        KEY_PUNCT_NUM to T9KeyDirections(
            left = punctOption(NUM_PUNCT_CYCLE[0]),
            up = punctOption(NUM_PUNCT_CYCLE[1]),
            right = punctOption(NUM_PUNCT_CYCLE[2]),
            down = null,
        ),
    )

    override fun directionsFor(type: KeyType, keyId: String): T9KeyDirections? =
        if (isFlickableKey(type, keyId)) BY_KEY_ID[keyId] else null

    /**
     * True for T9 numeric / "More" character keys (`1`–`9`, `0`, and the 11
     * extra symbols) that lock on press, stay highlighted regardless of finger
     * travel, and always commit on release.
     */
    override fun isLockOnPressKey(type: KeyType): Boolean = type == KeyType.CHAR

    override fun centerReleaseCommitsPrimaryOption(type: KeyType): Boolean =
        type == KeyType.T9_PUNCT_CYCLE

    /** True for keys governed by the 4-state T9 flick/cross-popup state machine. */
    fun isFlickableKey(type: KeyType, keyId: String): Boolean =
        (type == KeyType.T9_LETTER || type == KeyType.T9_PUNCT_CYCLE) && keyId in BY_KEY_ID
}
