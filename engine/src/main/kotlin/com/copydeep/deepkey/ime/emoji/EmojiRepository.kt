package com.copydeep.deepkey.ime.emoji

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.Log
import com.copydeep.deepkey.core.model.EmojiCategory
import com.copydeep.deepkey.core.model.EmojiData
import com.copydeep.deepkey.core.model.EmojiSection
import com.copydeep.deepkey.ime.StoragePaths
import java.io.File

/**
 * Loads the packaged Unicode 17.0 emoji list grouped into iOS 18 categories
 * and drops sequences the device's emoji font cannot render. The font is the
 * system fallback, so nothing emoji related ships in the APK.
 *
 * The filtered catalog is cached in `cacheDir` keyed by OS fingerprint, app
 * version, and system emoji font file metadata so subsequent cold starts skip
 * all 1,914 `Paint.hasGlyph()` probes.
 */
object EmojiRepository {

    private const val TAG = "EmojiRepository"
    private const val ASSET = "emoji/emoji.tsv"
    private const val CACHE_HEADER_PREFIX = "#v1\t"
    private val EMOJI_FONT_PROBES = arrayOf(
        "/system/fonts/NotoColorEmoji.ttf",
        "/system/fonts/NotoColorEmojiLegacy.ttf",
        "/data/fonts/config/config.xml",
    )

    fun load(context: Context): EmojiData {
        val cacheFile = StoragePaths.emojiCatalogCacheFile(context)
        val cacheKey = buildCacheKey(context)
        readCache(cacheFile, cacheKey)?.let { cached ->
            Log.d(TAG, "loaded cached emoji catalog (${cached.sections.size} sections)")
            return cached
        }

        val all = try {
            context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).useLines { lines ->
                var firstLine = true
                lines.mapNotNull { rawLine ->
                    val line = if (firstLine) {
                        firstLine = false
                        rawLine.removePrefix("\uFEFF")
                    } else {
                        rawLine
                    }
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
        // Keep exact whole-sequence filtering even on older Android fonts (API 28–30
        // typically cover ~65–80% of Unicode 17.0); only fall back to lead-codepoint
        // probing when the font appears broken and rejects almost the entire catalog.
        val usable = if (wholeSequence.size >= all.size * 0.25f) {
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
        val data = EmojiData(sections)
        if (sections.isNotEmpty()) {
            writeCache(cacheFile, cacheKey, data)
        }
        Log.d(
            TAG,
            "loaded ${all.size} emoji, whole=${wholeSequence.size}, using=${usable.size}, sections=${sections.size}",
        )
        return data
    }

    internal fun buildCacheKey(context: Context): String {
        val fingerprint = sanitizeKeyPart(Build.FINGERPRINT.orEmpty())
        val version = sanitizeKeyPart(StoragePaths.appVersionSignature(context))
        val fontSig = buildString {
            EMOJI_FONT_PROBES.forEachIndexed { index, path ->
                if (index > 0) append(',')
                val file = File(path)
                if (file.isFile) {
                    append(file.length()).append(':').append(file.lastModified())
                } else {
                    append("0:0")
                }
            }
        }
        return "$CACHE_HEADER_PREFIX$fingerprint\t$version\t$fontSig"
    }

    internal fun readCache(file: File, expectedKey: String): EmojiData? {
        if (!file.isFile) return null
        return try {
            val grouped = LinkedHashMap<EmojiCategory, MutableList<String>>(EmojiCategory.CATALOG.size)
            for (category in EmojiCategory.CATALOG) {
                grouped[category] = ArrayList()
            }
            var total = 0
            file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                val iter = lines.iterator()
                if (!iter.hasNext()) return null
                val header = iter.next().removePrefix("\uFEFF")
                if (header != expectedKey) return null
                while (iter.hasNext()) {
                    val line = iter.next()
                    if (line.isEmpty()) continue
                    val tab = line.indexOf('\t')
                    if (tab <= 0 || tab >= line.length - 1) return null
                    val category = categoryByName(line.substring(0, tab)) ?: return null
                    val glyph = line.substring(tab + 1)
                    if (glyph.isEmpty()) return null
                    grouped[category]?.add(glyph)
                    total++
                }
            }
            if (total == 0) return null
            val sections = EmojiCategory.CATALOG.mapNotNull { category ->
                val items = grouped[category].orEmpty()
                if (items.isEmpty()) null else EmojiSection(category, items)
            }
            if (sections.isEmpty()) null else EmojiData(sections)
        } catch (error: Throwable) {
            runCatching { Log.w(TAG, "failed reading emoji cache ${file.name}", error) }
            null
        }
    }

    internal fun writeCache(file: File, cacheKey: String, data: EmojiData): Boolean {
        if (data.sections.isEmpty()) return false
        return StoragePaths.writeAtomically(file) { writer ->
            writer.write(cacheKey)
            writer.newLine()
            for (section in data.sections) {
                val name = section.category.name
                for (glyph in section.emoji) {
                    writer.write(name)
                    writer.write('\t'.code)
                    writer.write(glyph)
                    writer.newLine()
                }
            }
        }
    }

    private fun categoryByName(name: String): EmojiCategory? {
        for (category in EmojiCategory.CATALOG) {
            if (category.name == name) return category
        }
        return null
    }

    private fun sanitizeKeyPart(raw: String): String =
        raw.replace('\t', '_').replace('\r', '_').replace('\n', '_')
}
