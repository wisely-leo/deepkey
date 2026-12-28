package com.copydeep.deepkey.core.tuning

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Immutable UI copy bundle for one keyboard chrome language (Return key,
 * globe long-press menu, Emoji/Clipboard full pages, and clipboard toasts).
 *
 * Pure Kotlin (zero Android dependencies) so `:core-contract`, `:engine`,
 * `:keyboard-host`, and every `:packs:*` module can share it directly.
 */
data class KeyboardChromeLocale(
    val space: String,
    val composingSelect: String,
    val returnDefault: String,
    val composingConfirm: String,
    val returnActions: Map<Int, String>,
    val globeMenuClipboard: String,
    val globeMenuEmoji: String,
    val globeMenuHide: String,
    val emojiRecentEmpty: String,
    val clipboardEmptyRecent: String,
    val clipboardEmptyFavorites: String,
    val clipboardConfirmDeleteItem: String,
    val clipboardConfirmDeleteAll: String,
    val clipboardCancel: String,
    val clipboardConfirm: String,
    val clipboardMenuView: String,
    val clipboardMenuFavorite: String,
    val clipboardMenuMovePrev: String,
    val clipboardMenuMoveNext: String,
    val clipboardMenuDelete: String,
    val clipboardToastCleared: String,
    val clipboardToastDeleted: String,
    val clipboardToastFavorited: String,
    val clipboardToastAlreadyFavorited: String,
    val clipboardToastFavoritesFullTemplate: String,
) {
    /** Fixed 3-item globe long-press menu ordered `[Clipboard, Emoji, Hide]`. */
    val globeMenu: List<String>
        get() = listOf(globeMenuClipboard, globeMenuEmoji, globeMenuHide)

    fun spaceLabel(composing: Boolean = false): String =
        if (composing) composingSelect else space

    fun returnActionLabel(action: Int): String? = returnActions[action]

    fun clipboardToastFavoritesFull(maxFavorites: Int): String =
        clipboardToastFavoritesFullTemplate.replace("%d", maxFavorites.toString())
}

/**
 * Single source of truth for IME-mode-coupled UI copy, indexed by BCP-47
 * primary language tag (independent of system/app locale).
 *
 * Built-in locales cover `"en"` (default fallback) and `"zh"`. Third-party
 * keyboard packs can register additional chrome bundles via [registerLocale]
 * without modifying `:core-contract` or `:keyboard-host`.
 */
object KeyboardStrings {

    const val LANG_EN = "en"
    const val LANG_ZH = "zh"

    // Android EditorInfo.IME_ACTION_* stable ABI constants.
    private const val IME_ACTION_GO = 2
    private const val IME_ACTION_SEARCH = 3
    private const val IME_ACTION_SEND = 4
    private const val IME_ACTION_NEXT = 5
    private const val IME_ACTION_DONE = 6
    private const val IME_ACTION_PREVIOUS = 7

    // Key face constants (universal & built-in pack labels)
    const val SPACE_ZH = "空格"
    const val SPACE_EN = "space"
    const val SPACE_HINT_EN_US = "English (US)"
    const val SPACE_HINT_ZH_CN = "简体拼音"
    const val SELECT_ZH = "选定"
    const val RETURN_ZH = "换行"
    const val RETURN_EN = "return"
    const val CONFIRM_ZH = "确认"
    @Deprecated("Moved to T9Strings in :packs:zh-t9.")
    const val DELIMITER_ZH = "分隔"
    const val SYLLABLE_BREAK_ZH = "分词"
    const val PINYIN_ZH = "拼音"
    @Deprecated("Moved to T9Strings in :packs:zh-t9.")
    const val PINYIN_SELECT_ZH = "选拼音"
    @Deprecated("Moved to T9Strings in :packs:zh-t9.")
    const val MORE_ZH = "更多"
    const val ABC = "ABC"
    const val NUMBERS = "123"
    const val SYMBOLS_QWERTY = "#+="
    @Deprecated("Moved to T9Strings in :packs:zh-t9.")
    const val SYMBOLS_T9 = "#@¥"
    const val KAOMOJI = "^_^"

    // Accent bar width badges
    const val WIDTH_BADGE_HALF = "半"
    const val WIDTH_BADGE_FULL = "全"

    val ENGLISH = KeyboardChromeLocale(
        space = SPACE_EN,
        composingSelect = SPACE_EN,
        returnDefault = RETURN_EN,
        composingConfirm = RETURN_EN,
        returnActions = mapOf(
            IME_ACTION_GO to "go",
            IME_ACTION_SEARCH to "search",
            IME_ACTION_SEND to "send",
            IME_ACTION_NEXT to "next",
            IME_ACTION_DONE to "done",
            IME_ACTION_PREVIOUS to "previous",
        ),
        globeMenuClipboard = "Clipboard",
        globeMenuEmoji = "Emoji",
        globeMenuHide = "Hide",
        emojiRecentEmpty = "No Recent Emoji",
        clipboardEmptyRecent = "No Clipboard Items",
        clipboardEmptyFavorites = "No Favorites",
        clipboardConfirmDeleteItem = "Delete item",
        clipboardConfirmDeleteAll = "Delete all",
        clipboardCancel = "Cancel",
        clipboardConfirm = "Confirm",
        clipboardMenuView = "View",
        clipboardMenuFavorite = "Favorite",
        clipboardMenuMovePrev = "Prev",
        clipboardMenuMoveNext = "Next",
        clipboardMenuDelete = "Delete",
        clipboardToastCleared = "Cleared",
        clipboardToastDeleted = "Deleted",
        clipboardToastFavorited = "Added to favorites",
        clipboardToastAlreadyFavorited = "Already in favorites",
        clipboardToastFavoritesFullTemplate = "Up to %d items can be favorited",
    )

    val CHINESE = KeyboardChromeLocale(
        space = SPACE_ZH,
        composingSelect = SELECT_ZH,
        returnDefault = RETURN_ZH,
        composingConfirm = CONFIRM_ZH,
        returnActions = mapOf(
            IME_ACTION_GO to "前往",
            IME_ACTION_SEARCH to "搜索",
            IME_ACTION_SEND to "发送",
            IME_ACTION_NEXT to "下一项",
            IME_ACTION_DONE to "完成",
            IME_ACTION_PREVIOUS to "上一项",
        ),
        globeMenuClipboard = "剪切板",
        globeMenuEmoji = "表情",
        globeMenuHide = "收起",
        emojiRecentEmpty = "暂无常用表情",
        clipboardEmptyRecent = "无剪切板记录",
        clipboardEmptyFavorites = "暂无收藏记录",
        clipboardConfirmDeleteItem = "删除此条",
        clipboardConfirmDeleteAll = "删除全部",
        clipboardCancel = "取消",
        clipboardConfirm = "确认",
        clipboardMenuView = "查看",
        clipboardMenuFavorite = "收藏",
        clipboardMenuMovePrev = "前移",
        clipboardMenuMoveNext = "后移",
        clipboardMenuDelete = "删除",
        clipboardToastCleared = "已清空",
        clipboardToastDeleted = "已删除",
        clipboardToastFavorited = "已加入收藏",
        clipboardToastAlreadyFavorited = "已在收藏中",
        clipboardToastFavoritesFullTemplate = "最多收藏 %d 条",
    )

    private val locales = ConcurrentHashMap<String, KeyboardChromeLocale>().apply {
        put(LANG_EN, ENGLISH)
        put(LANG_ZH, CHINESE)
    }

    /**
     * Resolves the [KeyboardChromeLocale] for [languageTag] (matching exact
     * normalized tag first, then primary BCP-47 subtag, falling back to [ENGLISH]).
     */
    fun locale(languageTag: String): KeyboardChromeLocale {
        val normalized = normalizeTag(languageTag)
        if (normalized.isEmpty()) return ENGLISH
        locales[normalized]?.let { return it }
        val primary = primarySubtag(normalized)
        return locales[primary] ?: ENGLISH
    }

    /** Registers or overrides a chrome locale bundle for [languageTag]. */
    fun registerLocale(languageTag: String, bundle: KeyboardChromeLocale) {
        val normalized = normalizeTag(languageTag)
        require(normalized.isNotEmpty()) { "languageTag must not be blank" }
        locales[normalized] = bundle
    }

    /** Unregisters a previously registered custom chrome locale bundle (built-in `"en"`/`"zh"` are protected). */
    fun unregisterLocale(languageTag: String) {
        val normalized = normalizeTag(languageTag)
        if (normalized == LANG_EN || normalized == LANG_ZH) return
        locales.remove(normalized)
    }

    private fun normalizeTag(raw: String): String =
        raw.trim().replace('_', '-').lowercase(Locale.ROOT)

    private fun primarySubtag(normalized: String): String {
        val sep = normalized.indexOf('-')
        return if (sep < 0) normalized else normalized.substring(0, sep)
    }

    // Legacy Rime initialization error copy retained for SPI source compatibility;
    // canonical definitions live in RimeErrorMessages (:engine).
    @Deprecated("Moved to RimeErrorMessages in :engine.")
    fun rimeNoSpace(requiredMb: Int): String =
        "存储空间不足，无法准备中文引擎（需要约 ${requiredMb}MB）"

    @Deprecated("Moved to RimeErrorMessages in :engine.")
    const val RIME_UNSUPPORTED = "当前设备不支持中文引擎"

    @Deprecated("Moved to RimeErrorMessages in :engine.")
    const val RIME_VERSION_MISMATCH = "中文引擎资源版本不匹配，请更新应用"

    @Deprecated("Moved to RimeErrorMessages in :engine.")
    const val RIME_EXTRACT_FAILED = "中文引擎初始化失败，请稍后重试"
}
