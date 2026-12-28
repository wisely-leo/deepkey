package com.copydeep.deepkey.packs.zht9

import android.graphics.RectF
import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.KeyboardPackDescriptor
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.Plane
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.PageSwitchRequest
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.keyboard.KeyRect
import com.copydeep.deepkey.keyboard.kit.QwertyGridKit
import com.copydeep.deepkey.keyboard.kit.QwertySymbolKit
import com.copydeep.deepkey.keyboard.kit.StandardSymbolAccents
import com.copydeep.deepkey.keyboard.kit.StandardSymbolJumpRules
import com.copydeep.deepkey.keyboard.pack.HostKeyboardPack
import com.copydeep.deepkey.keyboard.pack.HostPageBuildContext
import com.copydeep.deepkey.keyboard.pack.PackSurfaceExtension
import com.copydeep.deepkey.keyboard.pack.PackSurfaceHost
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.LayoutSpec
import java.util.concurrent.ConcurrentHashMap

/**
 * Self-contained Simplified Chinese 9-key (T9) keyboard pack owning its 3 grid
 * pages (`LETTERS`, `NUMBERS`, `NUMBERS_MORE`), 2 symbol pages
 * (`SYMBOLS_PRIMARY`, `SYMBOLS_SECONDARY`, reusing `:keyboard-host`'s
 * [QwertySymbolKit]), and [ZhT9Surface].
 */
object ZhT9Pack : HostKeyboardPack {

    private data class SymbolRowsCacheKey(
        val secondary: Boolean,
        val layout: LayoutSpec,
        val composing: Boolean,
    )

    private val symbolRowsCache = ConcurrentHashMap<SymbolRowsCacheKey, List<List<KeySpec>>>()

    override val id: KeyboardPackId = KeyboardPackId.ZH_T9
    override val group: String = KeyboardPackDescriptor.GROUP_ZH_CN
    override val capabilities: KeyboardCapabilities = KeyboardCapabilities(
        isAsciiSafe = false,
        supportsAutoCaps = false,
        usesComposingEngine = true,
        preferredLanguageTag = "zh",
        usesT9Grid = true,
    )
    override val defaultPageId: KeyPageId = KeyPageId.LETTERS

    override val pages: Set<KeyPageId> = setOf(
        KeyPageId.LETTERS,
        KeyPageId.NUMBERS,
        KeyPageId.NUMBERS_MORE,
        KeyPageId.SYMBOLS_PRIMARY,
        KeyPageId.SYMBOLS_SECONDARY,
    )

    override fun usesTopSuggestionBar(environment: KeyboardEnvironment): Boolean =
        !environment.isLandscape

    override fun resolveInitialPage(fieldConfig: KeyboardFieldConfig): KeyPageId =
        if (fieldConfig.initialPlane == Plane.NUMBERS) KeyPageId.NUMBERS else KeyPageId.LETTERS

    override fun resolvePageSwitch(current: KeyPageId, request: PageSwitchRequest): KeyPageId? =
        when (request) {
            PageSwitchRequest.ToNumbers -> if (current == KeyPageId.SYMBOLS_SECONDARY) {
                KeyPageId.SYMBOLS_PRIMARY
            } else {
                KeyPageId.NUMBERS
            }
            PageSwitchRequest.ToSymbols -> if (current == KeyPageId.SYMBOLS_PRIMARY) {
                KeyPageId.SYMBOLS_SECONDARY
            } else {
                KeyPageId.SYMBOLS_PRIMARY
            }
            PageSwitchRequest.ToLetters -> KeyPageId.LETTERS
            PageSwitchRequest.ToggleMore -> if (current == KeyPageId.NUMBERS_MORE) {
                KeyPageId.NUMBERS
            } else {
                KeyPageId.NUMBERS_MORE
            }
            is PageSwitchRequest.Explicit -> request.target.takeIf { it in pages }
        }

    override fun createSurfaceExtension(host: PackSurfaceHost): PackSurfaceExtension =
        ZhT9Surface(host)

    override fun buildKeyRects(
        pageId: KeyPageId,
        context: HostPageBuildContext,
        extension: PackSurfaceExtension?,
    ): List<KeyRect> {
        val surface = extension as? ZhT9Surface
        val t9 = surface?.ensureMetrics(context.environment, context.metrics, context.suggestionBarVisible)
            ?: if (context.environment.isLandscape) {
                T9Metrics.computeLandscape(context.environment, context.metrics)
            } else {
                T9Metrics.computePortrait(context.environment, context.suggestionBarVisible)
            }

        if (T9PageIds.isGridPage(pageId)) {
            val t9Page = T9PageIds.toT9Page(pageId)
            val specs = T9Layout.keys(
                page = t9Page,
                composing = context.composing,
                landscape = context.environment.isLandscape,
            )
            val result = ArrayList<KeyRect>(specs.size)
            for (key in specs) {
                val left = t9.xPx(key.xRef)
                val right = left + t9.widthPx(key.widthRef)
                val top = t9.rowTopPx(key.row)
                val bottom = t9.rowBottomPx(key.row, key.rowSpan)
                result += KeyRect(key, RectF(left, top, right, bottom))
            }
            return result
        }

        val keyAreaTop = if (!context.environment.isLandscape) {
            // Center the 213pt QWERTY symbol block inside the 217pt T9 key area
            // (row 0 at 85pt, row 3 bottom at 298pt — exact match to iOS 18).
            t9.keyAreaTopPx + ((t9.keyAreaHeightPx - context.metrics.keyAreaHeightPx) * 0.5f).coerceAtLeast(0f)
        } else {
            context.metrics.keyAreaTopPx
        }

        val rows = cachedSymbolRows(
            secondary = pageId == KeyPageId.SYMBOLS_SECONDARY,
            layout = context.metrics.layout,
            composing = context.composing,
        )

        return QwertyGridKit.projectKeys(
            rows = rows,
            metrics = context.metrics,
            keyAreaTopPx = keyAreaTop,
        )
    }

    private fun cachedSymbolRows(
        secondary: Boolean,
        layout: LayoutSpec,
        composing: Boolean,
    ): List<List<KeySpec>> = symbolRowsCache.getOrPut(
        SymbolRowsCacheKey(secondary, layout, composing),
    ) {
        val base = if (secondary) {
            QwertySymbolKit.chineseSymbolRows(layout, accentLookup = StandardSymbolAccents::chineseForBase)
        } else {
            QwertySymbolKit.chineseNumberRows(layout, accentLookup = StandardSymbolAccents::chineseForBase)
        }
        if (!composing) {
            base
        } else {
            base.map { row ->
                row.map { key ->
                    if (key.type == KeyType.SPACE) {
                        key.copy(label = KeyboardStrings.SELECT_ZH)
                    } else {
                        key
                    }
                }
            }
        }
    }

    override fun effectivePlane(pageId: KeyPageId): Plane = when (pageId) {
        KeyPageId.LETTERS -> Plane.LETTERS
        KeyPageId.SYMBOLS_SECONDARY -> Plane.SYMBOLS
        else -> Plane.NUMBERS
    }

    override fun isSymbolOrNumberPage(pageId: KeyPageId): Boolean =
        pageId == KeyPageId.SYMBOLS_PRIMARY || pageId == KeyPageId.SYMBOLS_SECONDARY

    override fun showsIdlePredictions(pageId: KeyPageId): Boolean =
        T9PageIds.isGridPage(pageId)

    override fun shouldCharJumpBack(
        pageId: KeyPageId,
        baseKey: String,
        chineseInputAllowed: Boolean,
    ): Boolean = isSymbolOrNumberPage(pageId) &&
        StandardSymbolJumpRules.charReturnsToLetters(chinese = true, baseKey = baseKey)

    override fun shouldSpaceJumpBack(
        pageId: KeyPageId,
        composing: Boolean,
        chineseInputAllowed: Boolean,
    ): Boolean = !composing &&
        isSymbolOrNumberPage(pageId) &&
        StandardSymbolJumpRules.spaceReturnsToLetters(chinese = true)

    override fun spaceHintLabel(pageId: KeyPageId): String? =
        if (pageId == KeyPageId.LETTERS) KeyboardStrings.SPACE_HINT_ZH_CN else null

    override fun spaceHintSpanKeyId(pageId: KeyPageId): String? =
        if (pageId == KeyPageId.LETTERS) T9Layout.KEY_ID_SELECT_PINYIN else null
}
