package com.copydeep.deepkey.keyboard.kit

import android.graphics.RectF
import com.copydeep.deepkey.core.model.AccentRow
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.KeyboardMetrics
import com.copydeep.deepkey.keyboard.style.LayoutSpec
import kotlin.math.sqrt

/**
 * Reusable QWERTY grid building blocks, pixel projection, seamless nearest-key
 * hit-testing, and spatial lowercase-letter tap-hint computation shared across
 * QWERTY packs and standard symbol overlays.
 */
object QwertyGridKit {

    private const val MAX_TAP_HINT_CENTER_DIST = 1.75f
    private const val MAX_TAP_HINT_NEIGHBOR_DIST = 1.65f
    @PublishedApi internal const val MAX_TAP_HINT_CENTER_DIST_SQ = MAX_TAP_HINT_CENTER_DIST * MAX_TAP_HINT_CENTER_DIST
    @PublishedApi internal const val MAX_TAP_HINT_NEIGHBOR_DIST_SQ = MAX_TAP_HINT_NEIGHBOR_DIST * MAX_TAP_HINT_NEIGHBOR_DIST

    fun letterKey(
        c: Char,
        x: Float,
        width: Float,
        row: Int,
        accentLookup: (String) -> AccentRow? = { null },
    ): KeySpec {
        val lower = c.toString()
        val upper = c.uppercase()
        return KeySpec(
            id = "letter:$lower",
            type = KeyType.CHAR,
            chars = listOf(lower, upper),
            xRef = x,
            widthRef = width,
            row = row,
            accentRows = buildMap {
                accentLookup(lower)?.let { put(lower, it) }
                accentLookup(upper)?.let { put(upper, it) }
            },
        )
    }

    fun charKey(
        base: String,
        x: Float,
        width: Float,
        row: Int,
        accentLookup: (String) -> AccentRow? = { null },
    ): KeySpec = KeySpec(
        id = "char:$base:$row:$x",
        type = KeyType.CHAR,
        chars = listOf(base),
        xRef = x,
        widthRef = width,
        row = row,
        accentRows = accentLookup(base)?.let { mapOf(base to it) }.orEmpty(),
    )

    fun shiftKey(spec: LayoutSpec): KeySpec = KeySpec(
        id = "shift",
        type = KeyType.SHIFT,
        xRef = spec.outerMargin,
        widthRef = spec.wideModifier,
        row = 2,
    )

    fun deleteKey(spec: LayoutSpec): KeySpec = KeySpec(
        id = "delete",
        type = KeyType.DELETE,
        xRef = spec.row3DeleteX,
        widthRef = spec.row3DeleteWidth,
        row = 2,
    )

    fun switchSymbolsKey(spec: LayoutSpec): KeySpec = KeySpec(
        id = "switch_symbols",
        type = KeyType.SWITCH_SYMBOLS,
        label = KeyboardStrings.SYMBOLS_QWERTY,
        xRef = spec.outerMargin,
        widthRef = spec.wideModifier,
        row = 2,
    )

    fun switchNumbersKey(spec: LayoutSpec, row: Int = 2, widthRef: Float = spec.wideModifier): KeySpec = KeySpec(
        id = "switch_numbers",
        type = KeyType.SWITCH_NUMBERS,
        label = KeyboardStrings.NUMBERS,
        xRef = spec.outerMargin,
        widthRef = widthRef,
        row = row,
    )

    fun bottomRow(
        plane: Plane,
        spec: LayoutSpec,
        alphaSwitchLabel: String,
        spaceLabel: String,
        returnLabel: String,
        emojiBottomKey: Boolean = false,
    ): List<KeySpec> {
        val left = when (plane) {
            Plane.LETTERS -> switchNumbersKey(spec, row = 3, widthRef = spec.bottomLeftWidth)
            Plane.NUMBERS, Plane.SYMBOLS -> KeySpec(
                id = "switch_alpha",
                type = KeyType.SWITCH_ALPHA,
                label = alphaSwitchLabel,
                xRef = spec.outerMargin,
                widthRef = spec.bottomLeftWidth,
                row = 3,
            )
        }
        val secondKey = if (emojiBottomKey) {
            KeySpec(
                id = "emoji",
                type = KeyType.EMOJI,
                xRef = spec.bottomLanguageX,
                widthRef = spec.bottomLanguageWidth,
                row = 3,
            )
        } else {
            KeySpec(
                id = "language",
                type = KeyType.LANGUAGE,
                xRef = spec.bottomLanguageX,
                widthRef = spec.bottomLanguageWidth,
                row = 3,
            )
        }
        return listOf(
            left,
            secondKey,
            KeySpec(
                id = "space",
                type = KeyType.SPACE,
                label = spaceLabel,
                xRef = spec.bottomSpaceX,
                widthRef = spec.bottomSpaceWidth,
                row = 3,
            ),
            KeySpec(
                id = "return",
                type = KeyType.RETURN,
                label = returnLabel,
                xRef = spec.bottomReturnX,
                widthRef = spec.bottomReturnWidth,
                row = 3,
            ),
        )
    }

    /** Builds standard 4-row QWERTY letter rows using [spec] and [accentLookup]. */
    fun standardQwertyLetterRows(
        spec: LayoutSpec,
        spaceLabel: String,
        returnLabel: String,
        accentLookup: (String) -> AccentRow? = { null },
        emojiBottomKey: Boolean = false,
    ): List<List<KeySpec>> {
        val row1 = "qwertyuiop".mapIndexed { i, c ->
            letterKey(c, spec.outerMargin + i * spec.keyPitch, spec.keyWidth, 0, accentLookup)
        }
        val row2 = "asdfghjkl".mapIndexed { i, c ->
            letterKey(c, spec.row2Side + i * spec.keyPitch, spec.keyWidth, 1, accentLookup)
        }
        val row3 = ArrayList<KeySpec>(9)
        row3 += shiftKey(spec)
        "zxcvbnm".forEachIndexed { i, c ->
            row3 += letterKey(c, spec.row3LetterX + i * spec.row3LetterPitch, spec.keyWidth, 2, accentLookup)
        }
        row3 += deleteKey(spec)
        return listOf(
            row1,
            row2,
            row3,
            bottomRow(
                plane = Plane.LETTERS,
                spec = spec,
                alphaSwitchLabel = KeyboardStrings.ABC,
                spaceLabel = spaceLabel,
                returnLabel = returnLabel,
                emojiBottomKey = emojiBottomKey,
            ),
        )
    }

    /** Projects reference-space QWERTY [rows] into screen-pixel [KeyRect]s. */
    inline fun projectKeys(
        rows: List<List<KeySpec>>,
        metrics: KeyboardMetrics,
        keyAreaTopPx: Float = metrics.keyAreaTopPx,
        transform: (KeySpec) -> KeySpec = { it },
    ): List<KeyRect> {
        val result = ArrayList<KeyRect>()
        for (row in rows) {
            for (key in row) {
                val drawn = transform(key)
                val left = metrics.contentLeftPx + drawn.xRef * metrics.scaleX
                val right = metrics.contentLeftPx + (drawn.xRef + drawn.widthRef) * metrics.scaleX
                val top = keyAreaTopPx + drawn.row * metrics.rowPitchPx
                val bottom = top + metrics.keyHeightPx
                result += KeyRect(drawn, RectF(left, top, right, bottom))
            }
        }
        return result
    }

    /**
     * Seamless key-area hit test: direct hit first, then nearest key within
     * `[contentLeft, contentRight] × [keyAreaTop, keyAreaBottom]`.
     */
    fun findNearestKey(
        x: Float,
        y: Float,
        keyRects: List<KeyRect>,
        contentLeft: Float,
        contentRight: Float,
        keyAreaTop: Float,
        keyAreaBottom: Float,
    ): KeyRect? {
        if (!x.isFinite() || !y.isFinite()) return null
        for (item in keyRects) {
            if (item.rect.contains(x, y)) return item
        }
        if (x < contentLeft || x > contentRight || y < keyAreaTop || y > keyAreaBottom) {
            return null
        }
        var best: KeyRect? = null
        var bestDistance = Float.MAX_VALUE
        for (item in keyRects) {
            val dx = when {
                x < item.rect.left -> item.rect.left - x
                x > item.rect.right -> x - item.rect.right
                else -> 0f
            }
            val dy = when {
                y < item.rect.top -> item.rect.top - y
                y > item.rect.bottom -> y - item.rect.bottom
                else -> 0f
            }
            val distance = dx * dx + dy * dy
            if (distance < bestDistance) {
                bestDistance = distance
                best = item
            }
        }
        return best
    }

    /**
     * Captures the closest adjacent lowercase letter key and directional
     * off-center bias for a 26-key lowercase letter tap.
     */
    inline fun findLetterTapHint(
        x: Float,
        y: Float,
        primary: KeyRect,
        keyRects: List<KeyRect>,
        labelOf: (KeySpec) -> String,
    ): PinyinTapHint? {
        if (primary.key.type != KeyType.CHAR) return null
        val label = labelOf(primary.key)
        if (label.length != 1) return null
        val primaryChar = label[0]
        if (primaryChar !in 'a'..'z') return null

        val invW = 1f / primary.rect.width().coerceAtLeast(1f)
        val invH = 1f / primary.rect.height().coerceAtLeast(1f)
        val cx1 = primary.rect.centerX()
        val cy1 = primary.rect.centerY()
        val dx1 = (x - cx1) * invW
        val dy1 = (y - cy1) * invH
        val d1Sq = dx1 * dx1 + dy1 * dy1

        var bestChar: Char? = null
        var bestD2Sq = Float.MAX_VALUE
        for (item in keyRects) {
            if (item.key.id == primary.key.id || item.key.type != KeyType.CHAR) continue
            val itemLabel = labelOf(item.key)
            if (itemLabel.length != 1) continue
            val ch = itemLabel[0]
            if (ch !in 'a'..'z' || ch == primaryChar) continue
            val cx2 = item.rect.centerX()
            val cy2 = item.rect.centerY()
            val cdx = (cx2 - cx1) * invW
            val cdy = (cy2 - cy1) * invH
            val centerDistSq = cdx * cdx + cdy * cdy
            if (centerDistSq > MAX_TAP_HINT_CENTER_DIST_SQ) continue
            val dx2 = (x - cx2) * invW
            val dy2 = (y - cy2) * invH
            val d2Sq = dx2 * dx2 + dy2 * dy2
            if (d2Sq < centerDistSq && d2Sq < bestD2Sq) {
                bestD2Sq = d2Sq
                bestChar = ch
            }
        }
        if (bestChar == null || bestD2Sq > MAX_TAP_HINT_NEIGHBOR_DIST_SQ) {
            return PinyinTapHint(primaryChar)
        }
        val bias = when {
            bestD2Sq > 0f -> sqrt(d1Sq / bestD2Sq).coerceIn(0f, 1f)
            d1Sq > 0f -> 1f
            else -> 0f
        }
        return PinyinTapHint(primaryChar, bestChar, bias)
    }
}
