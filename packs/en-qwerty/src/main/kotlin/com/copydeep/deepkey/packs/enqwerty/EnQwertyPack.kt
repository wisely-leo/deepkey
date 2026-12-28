package com.copydeep.deepkey.packs.enqwerty

import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeySpec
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
import com.copydeep.deepkey.keyboard.kit.StandardSymbolJumpRules
import com.copydeep.deepkey.keyboard.pack.HostKeyboardPack
import com.copydeep.deepkey.keyboard.pack.HostPageBuildContext
import com.copydeep.deepkey.keyboard.pack.PackSurfaceExtension
import com.copydeep.deepkey.keyboard.style.KeyboardLayoutMode
import com.copydeep.deepkey.keyboard.style.LayoutSpec
import java.util.concurrent.ConcurrentHashMap

/**
 * Self-contained English (US) QWERTY keyboard pack implementing the
 * 3-page layout (`LETTERS`, `NUMBERS`, `SYMBOLS`) over `:keyboard-host` kits.
 */
object EnQwertyPack : HostKeyboardPack {

    private data class RowsCacheKey(
        val pageId: KeyPageId,
        val layout: LayoutSpec,
        val fullscreenLayout: Boolean = false,
    )

    private val rowsCache = ConcurrentHashMap<RowsCacheKey, List<List<KeySpec>>>()

    override val id: KeyboardPackId = KeyboardPackId.EN_QWERTY
    override val group: String = KeyboardPackDescriptor.GROUP_ENGLISH
    override val capabilities: KeyboardCapabilities = KeyboardCapabilities(
        isAsciiSafe = true,
        supportsAutoCaps = true,
        usesComposingEngine = false,
        preferredLanguageTag = "en",
        usesT9Grid = false,
    )
    override val defaultPageId: KeyPageId = KeyPageId.LETTERS

    override val pages: Set<KeyPageId> = setOf(
        KeyPageId.LETTERS,
        KeyPageId.NUMBERS,
        KeyPageId.SYMBOLS,
    )

    override fun resolveInitialPage(fieldConfig: KeyboardFieldConfig): KeyPageId =
        if (fieldConfig.initialPlane == Plane.NUMBERS) KeyPageId.NUMBERS else KeyPageId.LETTERS

    override fun resolvePageSwitch(current: KeyPageId, request: PageSwitchRequest): KeyPageId? =
        when (request) {
            PageSwitchRequest.ToLetters -> KeyPageId.LETTERS
            PageSwitchRequest.ToNumbers -> KeyPageId.NUMBERS
            PageSwitchRequest.ToSymbols -> KeyPageId.SYMBOLS
            PageSwitchRequest.ToggleMore -> null
            is PageSwitchRequest.Explicit -> request.target.takeIf { it in pages }
        }

    fun rows(
        pageId: KeyPageId,
        layout: LayoutSpec,
        fullscreenLayout: Boolean = false,
    ): List<List<KeySpec>> {
        val normalizedPage = when (pageId) {
            KeyPageId.NUMBERS, KeyPageId.SYMBOLS -> pageId
            else -> KeyPageId.LETTERS
        }
        return rowsCache.getOrPut(RowsCacheKey(normalizedPage, layout, fullscreenLayout)) {
            when (normalizedPage) {
                KeyPageId.NUMBERS -> QwertySymbolKit.asciiNumberRows(
                    spec = layout,
                    accentLookup = EnAccentRows::forBase,
                    emojiBottomKey = fullscreenLayout,
                )
                KeyPageId.SYMBOLS -> QwertySymbolKit.asciiSymbolRows(
                    spec = layout,
                    accentLookup = EnAccentRows::forBase,
                    emojiBottomKey = fullscreenLayout,
                )
                else -> QwertyGridKit.standardQwertyLetterRows(
                    spec = layout,
                    spaceLabel = KeyboardStrings.SPACE_EN,
                    returnLabel = KeyboardStrings.RETURN_EN,
                    accentLookup = EnAccentRows::forBase,
                    emojiBottomKey = fullscreenLayout,
                )
            }
        }
    }

    override fun buildKeyRects(
        pageId: KeyPageId,
        context: HostPageBuildContext,
        extension: PackSurfaceExtension?,
    ): List<KeyRect> = QwertyGridKit.projectKeys(
        rows = rows(
            pageId = pageId,
            layout = context.metrics.layout,
            fullscreenLayout = context.environment.settings.keyboardLayoutMode ==
                KeyboardLayoutMode.FULLSCREEN,
        ),
        metrics = context.metrics,
    )

    override fun shouldCharJumpBack(
        pageId: KeyPageId,
        baseKey: String,
        chineseInputAllowed: Boolean,
    ): Boolean = isSymbolOrNumberPage(pageId) &&
        StandardSymbolJumpRules.charReturnsToLetters(chinese = false, baseKey = baseKey)

    override fun shouldSpaceJumpBack(
        pageId: KeyPageId,
        composing: Boolean,
        chineseInputAllowed: Boolean,
    ): Boolean = false

    override fun spaceHintLabel(pageId: KeyPageId): String? =
        if (pageId == KeyPageId.LETTERS) KeyboardStrings.SPACE_HINT_EN_US else null
}
