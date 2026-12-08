package com.copydeep.deepkey.ime.emoji

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log

/**
 * Emoji picker categories in iOS 18 bottom-bar order:
 * Frequently Used (clock) followed by the eight standard catalog groups
 * (Unicode's Smileys & Emotion + People & Body are merged into the first
 * catalog group, matching iOS 18).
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
    val emoji: List<String> = sections.flatMap { it.emoji }
    val size: Int get() = emoji.size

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

/**
 * Loads the packaged Unicode 16.0 emoji list grouped into iOS 18 categories
 * and drops sequences the device's emoji font cannot render. The font is the
 * system fallback, so nothing emoji related ships in the APK.
 */
object EmojiRepository {

    private const val TAG = "EmojiRepository"
    private const val ASSET = "emoji/emoji.tsv"

    fun load(context: Context): EmojiData {
        val all = try {
            context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.mapNotNull { line ->
                    if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
                    val tab = line.indexOf('\t')
                    if (tab <= 0 || tab >= line.length - 1) return@mapNotNull null
                    val group = line.substring(0, tab)
                    val glyph = line.substring(tab + 1)
                    val category = EmojiCategory.fromUnicodeGroup(group) ?: return@mapNotNull null
                    category to glyph
                }.toList()
            }
        } catch (error: Exception) {
            Log.w(TAG, "could not load $ASSET", error)
            return EmojiData.Empty
        }
        if (all.isEmpty()) return EmojiData.Empty

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textSize = 64f
        }
        val wholeSequence = all.filter { (_, glyph) -> paint.hasGlyph(glyph) }
        // A ZWJ/flag sequence can be reported as unsupported even though the
        // font renders its parts. Keep the full list unless the filter is
        // clearly rejecting the whole asset.
        val usable = if (wholeSequence.size >= all.size * 0.85f) {
            wholeSequence
        } else {
            all.filter { (_, glyph) ->
                val first = glyph.codePointAt(0)
                paint.hasGlyph(String(Character.toChars(first)))
            }
        }
        val grouped = LinkedHashMap<EmojiCategory, MutableList<String>>(EmojiCategory.CATALOG.size)
        for (category in EmojiCategory.CATALOG) {
            grouped[category] = ArrayList()
        }
        for ((category, glyph) in usable) {
            grouped[category]?.add(glyph)
        }
        val sections = EmojiCategory.CATALOG.mapNotNull { category ->
            val items = grouped[category].orEmpty()
            if (items.isEmpty()) null else EmojiSection(category, items)
        }
        Log.d(
            TAG,
            "loaded ${all.size} emoji, whole=${wholeSequence.size}, using=${usable.size}, sections=${sections.size}",
        )
        return EmojiData(sections)
    }
}
