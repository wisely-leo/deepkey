package com.copydeep.deepkey.packs.zhqwerty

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
import com.copydeep.deepkey.keyboard.kit.StandardSymbolJumpRules
import com.copydeep.deepkey.keyboard.pack.HostKeyboardPack
import com.copydeep.deepkey.keyboard.pack.HostPageBuildContext
import com.copydeep.deepkey.keyboard.pack.PackSurfaceExtension
import com.copydeep.deepkey.keyboard.style.KeyboardLayoutMode
import com.copydeep.deepkey.keyboard.style.LayoutSpec

/**
 * Self-contained Simplified Chinese 26-key Pinyin QWERTY keyboard pack
 * (`LETTERS`, `NUMBERS`, `SYMBOLS` with kaomoji, composing space override,
 * and spatial tap-hint capture).
 */
object ZhQwertyPack : HostKeyboardPack {

    override val id: KeyboardPackId = KeyboardPackId.ZH_QWERTY
    override val group: String = KeyboardPackDescriptor.GROUP_ZH_CN
    override val capabilities: KeyboardCapabilities = KeyboardCapabilities(
        isAsciiSafe = false,
        supportsAutoCaps = false,
        usesComposingEngine = true,
        preferredLanguageTag = "zh",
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
    ): List<List<KeySpec>> = when (pageId) {
        KeyPageId.LETTERS -> QwertyGridKit.standardQwertyLetterRows(
            spec = layout,
            spaceLabel = KeyboardStrings.SPACE_ZH,
            returnLabel = KeyboardStrings.RETURN_ZH,
            accentLookup = ZhAccentRows::forBase,
            emojiBottomKey = fullscreenLayout,
        )
        KeyPageId.NUMBERS -> QwertySymbolKit.chineseNumberRows(
            spec = layout,
            accentLookup = ZhAccentRows::forBase,
            emojiBottomKey = fullscreenLayout,
        )
        KeyPageId.SYMBOLS -> QwertySymbolKit.chineseSymbolRows(
            spec = layout,
            accentLookup = ZhAccentRows::forBase,
            emojiBottomKey = fullscreenLayout,
        )
        else -> QwertyGridKit.standardQwertyLetterRows(
            spec = layout,
            spaceLabel = KeyboardStrings.SPACE_ZH,
            returnLabel = KeyboardStrings.RETURN_ZH,
            accentLookup = ZhAccentRows::forBase,
            emojiBottomKey = fullscreenLayout,
        )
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
    ) { key ->
        if (context.composing && key.type == KeyType.SPACE) {
            key.copy(label = KeyboardStrings.SELECT_ZH)
        } else {
            key
        }
    }

    override fun allowsTapHint(pageId: KeyPageId): Boolean = pageId == KeyPageId.LETTERS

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
}
