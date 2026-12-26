package com.copydeep.deepkey.core.model

/** Logical pages inside the full-page clipboard picker (left to right). */
enum class ClipboardTab {
    FAVORITES,
    RECENT,
}

/** Result of adding a snippet to the independent favorites page. */
enum class FavoriteAddResult {
    ADDED,
    ALREADY_EXISTS,
    LIMIT_REACHED,
    IGNORED,
}

/** One stored clipboard snippet (either a recent copy or an independent favorite). */
data class ClipboardEntry(
    val text: String,
    val timestamp: Long,
    val favorite: Boolean = false,
)

/** Shared clipboard capacity limits decoupled from Android file storage paths. */
object ClipboardLimits {
    /** Rolling recent-copy history depth; the clipboard page scrolls through all of them. */
    const val MAX_ENTRIES = 100
    /** Curated favorites stay one fixed 2x3 grid page. */
    const val MAX_FAVORITES = 6
    const val MAX_STORED_CHARS = 65_536
    /**
     * 全部 recent 条目的总字数上限（UTF-16 char）。单条上限 × 100 条最坏会把堆和
     * 磁盘撑到 10MB 量级，超限时从最旧的条目开始丢弃，保证常驻内存有界。
     */
    const val MAX_TOTAL_CHARS = 262_144
    const val MAX_DISPLAY_CHARS = 256
}

/**
 * Emoji picker categories in iOS 18 bottom-bar order.
 */
enum class EmojiCategory {
    HISTORY,
    SMILEYS_PEOPLE,
    ANIMALS_NATURE,
    FOOD_DRINK,
    ACTIVITIES,
    TRAVEL_PLACES,
    OBJECTS,
    SYMBOLS,
    FLAGS,
    ;

    companion object {
        val CATALOG: List<EmojiCategory> = entries.filter { it != HISTORY }

        fun fromUnicodeGroup(group: String): EmojiCategory? = when (group) {
            "Smileys & Emotion",
            "People & Body",
            -> SMILEYS_PEOPLE
            "Animals & Nature" -> ANIMALS_NATURE
            "Food & Drink" -> FOOD_DRINK
            "Activities" -> ACTIVITIES
            "Travel & Places" -> TRAVEL_PLACES
            "Objects" -> OBJECTS
            "Symbols" -> SYMBOLS
            "Flags" -> FLAGS
            else -> null
        }
    }
}

/** One category slice inside the emoji catalog. */
data class EmojiSection(
    val category: EmojiCategory,
    val emoji: List<String>,
)

/** Categorized emoji catalog shown by the emoji page. */
data class EmojiData(
    val sections: List<EmojiSection>,
) {
    val emoji: List<String> by lazy(LazyThreadSafetyMode.NONE) { sections.flatMap { it.emoji } }
    val size: Int get() = sections.sumOf { it.emoji.size }

    companion object {
        val Empty = EmojiData(emptyList())

        /** Wraps a flat emoji list into the default smiley category (used by tests). */
        fun fromFlat(emoji: List<String>): EmojiData =
            if (emoji.isEmpty()) {
                Empty
            } else {
                EmojiData(listOf(EmojiSection(EmojiCategory.SMILEYS_PEOPLE, emoji)))
            }
    }
}

/** Shared emoji & kaomoji history capacity limits decoupled from storage paths. */
object EmojiLimits {
    const val EMOJI_HISTORY_MAX_ENTRIES = 40
    const val KAOMOJI_HISTORY_MAX_ENTRIES = 128
}

/** Identifier for a host-level global full-page plugin (e.g. Emoji, Clipboard). */
@JvmInline
value class FullPageId(val value: String) {
    companion object {
        val EMOJI = FullPageId("emoji")
        val CLIPBOARD = FullPageId("clipboard")
    }
}
