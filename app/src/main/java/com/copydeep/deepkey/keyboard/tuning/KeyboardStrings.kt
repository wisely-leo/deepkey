package com.copydeep.deepkey.keyboard.tuning

import android.view.inputmethod.EditorInfo

/**
 * Single source of truth for IME-mode-coupled bilingual UI copy (selected by
 * `inputMode.isChinese`, independent of system/app locale).
 *
 * App settings screens continue to use Android `res/values/strings.xml`.
 */
object KeyboardStrings {

    // Key face labels
    const val SPACE_ZH = "空格"
    const val SPACE_EN = "space"
    const val SELECT_ZH = "选定"
    const val RETURN_ZH = "换行"
    const val RETURN_EN = "return"
    const val CONFIRM_ZH = "确认"
    const val DELIMITER_ZH = "分隔"
    const val SYLLABLE_BREAK_ZH = "分词"
    const val PINYIN_ZH = "拼音"
    const val PINYIN_SELECT_ZH = "选拼音"
    const val MORE_ZH = "更多"
    const val ABC = "ABC"
    const val NUMBERS = "123"
    const val SYMBOLS_QWERTY = "#+="
    const val SYMBOLS_T9 = "#@¥"
    const val KAOMOJI = "^_^"

    // Accent bar width badges
    const val WIDTH_BADGE_HALF = "半"
    const val WIDTH_BADGE_FULL = "全"

    fun spaceLabel(chinese: Boolean, composing: Boolean = false): String = when {
        chinese && composing -> SELECT_ZH
        chinese -> SPACE_ZH
        else -> SPACE_EN
    }

    fun returnLabel(chinese: Boolean): String = if (chinese) RETURN_ZH else RETURN_EN

    fun returnActionLabel(action: Int, chinese: Boolean): String? = when (action) {
        EditorInfo.IME_ACTION_GO -> if (chinese) "前往" else "go"
        EditorInfo.IME_ACTION_SEARCH -> if (chinese) "搜索" else "search"
        EditorInfo.IME_ACTION_SEND -> if (chinese) "发送" else "send"
        EditorInfo.IME_ACTION_NEXT -> if (chinese) "下一项" else "next"
        EditorInfo.IME_ACTION_DONE -> if (chinese) "完成" else "done"
        EditorInfo.IME_ACTION_PREVIOUS -> if (chinese) "上一项" else "previous"
        else -> null
    }

    // Globe long-press menu
    private val GLOBE_MENU_ZH = listOf("剪切板", "表情", "收起")
    private val GLOBE_MENU_EN = listOf("Clipboard", "Emoji", "Hide")

    fun globeMenuLabels(chinese: Boolean): List<String> =
        if (chinese) GLOBE_MENU_ZH else GLOBE_MENU_EN

    // Emoji page
    fun emojiRecentEmpty(chinese: Boolean): String =
        if (chinese) "暂无常用表情" else "No Recent Emoji"

    // Clipboard page & modal sessions
    fun clipboardEmpty(chinese: Boolean, favorites: Boolean): String = when {
        favorites && chinese -> "暂无收藏记录"
        favorites -> "No Favorites"
        chinese -> "无剪切板记录"
        else -> "No Clipboard Items"
    }

    fun clipboardConfirmPrompt(chinese: Boolean, deleteAll: Boolean): String = when {
        deleteAll && chinese -> "删除全部"
        deleteAll -> "Delete all"
        chinese -> "删除此条"
        else -> "Delete item"
    }

    fun clipboardCancel(chinese: Boolean): String = if (chinese) "取消" else "Cancel"
    fun clipboardConfirm(chinese: Boolean): String = if (chinese) "确认" else "Confirm"

    fun clipboardMenuView(chinese: Boolean): String = if (chinese) "查看" else "View"
    fun clipboardMenuFavorite(chinese: Boolean): String = if (chinese) "收藏" else "Favorite"
    fun clipboardMenuMovePrev(chinese: Boolean): String = if (chinese) "前移" else "Prev"
    fun clipboardMenuMoveNext(chinese: Boolean): String = if (chinese) "后移" else "Next"
    fun clipboardMenuDelete(chinese: Boolean): String = if (chinese) "删除" else "Delete"

    // Clipboard toast messages
    fun clipboardToastCleared(chinese: Boolean): String = if (chinese) "已清空" else "Cleared"
    fun clipboardToastDeleted(chinese: Boolean): String = if (chinese) "已删除" else "Deleted"
    fun clipboardToastFavorited(chinese: Boolean): String = if (chinese) "已加入收藏" else "Added to favorites"
    fun clipboardToastAlreadyFavorited(chinese: Boolean): String = if (chinese) "已在收藏中" else "Already in favorites"
    fun clipboardToastFavoritesFull(chinese: Boolean, maxFavorites: Int): String =
        if (chinese) "最多收藏 $maxFavorites 条" else "Up to $maxFavorites items can be favorited"

    // Rime initialization error toasts (always Chinese mode)
    fun rimeNoSpace(requiredMb: Int): String =
        "存储空间不足，无法准备中文引擎（需要约 ${requiredMb}MB）"

    const val RIME_UNSUPPORTED = "当前设备不支持中文引擎"
    const val RIME_VERSION_MISMATCH = "中文引擎资源版本不匹配，请更新应用"
    const val RIME_EXTRACT_FAILED = "中文引擎初始化失败，请稍后重试"
}
