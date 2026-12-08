package com.copydeep.deepkey.keyboard.emoji

import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.ime.emoji.EmojiCategory
import com.copydeep.deepkey.ime.emoji.EmojiSection
import com.copydeep.deepkey.keyboard.EmojiPageMetrics
import kotlin.math.floor
import kotlin.math.max

/** One category band inside the continuous emoji strip. */
data class EmojiLayoutSection(
    val category: EmojiCategory,
    val emoji: List<String>,
    val startXPx: Float,
    val endXPx: Float,
    val columnCount: Int,
    /** True for History, which fills left-to-right row by row inside one viewport. */
    val rowMajor: Boolean = false,
) {
    val widthPx: Float get() = endXPx - startXPx
}

/** Resolved emoji cell under a screen touch point. */
data class EmojiHit(
    val sectionIndex: Int,
    val category: EmojiCategory,
    val itemIndex: Int,
    val emoji: String,
    val column: Int,
    val row: Int,
)

/**
 * Column-major continuous horizontal layout for the emoji picker, matching
 * iOS 18.
 *
 * Section 0 is always [EmojiCategory.HISTORY] occupying at least one full
 * viewport width (up to [StoragePaths.EMOJI_HISTORY_MAX_ENTRIES] items, fitting
 * cleanly in a single viewport in both portrait 8x5 and landscape 10x4). The
 * remaining sections follow in iOS 18 category order separated by
 * [EmojiPageMetrics.sectionGapPx].
 */
class EmojiPageLayout(
    catalogSections: List<EmojiSection>,
    val metrics: EmojiPageMetrics,
    history: List<String> = emptyList(),
) {
    val rows: Int = max(1, metrics.rows)

    /** Fixed nine category tabs drawn in the bottom bar. */
    val categories: List<EmojiCategory> = EmojiCategory.entries

    val sections: List<EmojiLayoutSection>

    val totalContentWidthPx: Float

    val maxScrollPx: Float

    val hasCatalogEmoji: Boolean

    init {
        val cellW = max(0f, metrics.cellWidthPx)
        val gap = max(0f, metrics.sectionGapPx)
        val built = ArrayList<EmojiLayoutSection>(EmojiCategory.entries.size)

        val historyItems = history.take(StoragePaths.EMOJI_HISTORY_MAX_ENTRIES)
        val historyCols = max(1, metrics.columns)
        val historyWidth = max(metrics.gridWidthPx, historyCols * cellW)
        built += EmojiLayoutSection(
            category = EmojiCategory.HISTORY,
            emoji = historyItems,
            startXPx = 0f,
            endXPx = historyWidth,
            columnCount = historyCols,
            rowMajor = true,
        )

        var cursorX = historyWidth
        var catalogCount = 0
        for (section in catalogSections) {
            if (section.category == EmojiCategory.HISTORY || section.emoji.isEmpty()) continue
            cursorX += gap
            val cols = (section.emoji.size + rows - 1) / rows
            val endX = cursorX + cols * cellW
            built += EmojiLayoutSection(
                category = section.category,
                emoji = section.emoji,
                startXPx = cursorX,
                endXPx = endX,
                columnCount = cols,
            )
            cursorX = endX
            catalogCount += section.emoji.size
        }

        sections = built
        hasCatalogEmoji = catalogCount > 0
        totalContentWidthPx = cursorX
        maxScrollPx = max(0f, totalContentWidthPx - metrics.gridWidthPx)
    }

    fun sectionFor(category: EmojiCategory): EmojiLayoutSection? =
        sections.firstOrNull { it.category == category }

    /**
     * Default entry position: the first catalog category (Smileys & People)
     * when the catalog is loaded, or History (0f) while still empty.
     */
    fun defaultScrollPx(): Float {
        val smileys = sectionFor(EmojiCategory.SMILEYS_PEOPLE)
            ?: sections.firstOrNull { it.category != EmojiCategory.HISTORY }
        return smileys?.startXPx?.coerceIn(0f, maxScrollPx) ?: 0f
    }

    /** Scroll offset placing [category]'s first column at the viewport left edge, or -1f. */
    fun scrollForCategory(category: EmojiCategory): Float {
        val section = sectionFor(category) ?: return -1f
        return section.startXPx.coerceIn(0f, maxScrollPx)
    }

    /** Scroll offset placing [itemIndex] inside [category] at the viewport left edge. */
    fun scrollForPosition(category: EmojiCategory, itemIndex: Int): Float {
        val section = sectionFor(category) ?: return defaultScrollPx()
        if (section.emoji.isEmpty() || section.rowMajor) {
            return section.startXPx.coerceIn(0f, maxScrollPx)
        }
        val clamped = itemIndex.coerceIn(0, section.emoji.lastIndex)
        val column = clamped / rows
        return (section.startXPx + column * metrics.cellWidthPx).coerceIn(0f, maxScrollPx)
    }

    /**
     * Category + first visible item index at the viewport left edge for
     * rotation preservation.
     */
    fun visibleAnchor(scrollPx: Float): Pair<EmojiCategory, Int> {
        val clamped = scrollPx.coerceIn(0f, maxScrollPx)
        val probeX = clamped + minCellProbe()
        val section = sectionAtContentX(probeX) ?: sections.first()
        if (section.emoji.isEmpty() || section.rowMajor || metrics.cellWidthPx <= 0f) {
            return section.category to 0
        }
        val relX = max(0f, clamped - section.startXPx)
        val column = floor((relX + 0.5f) / metrics.cellWidthPx).toInt()
            .coerceIn(0, max(0, section.columnCount - 1))
        val firstIndex = (column * rows).coerceIn(0, section.emoji.lastIndex)
        return section.category to firstIndex
    }

    /** Category highlighted in the bottom bar for the current [scrollPx]. */
    fun activeCategory(scrollPx: Float): EmojiCategory {
        if (sections.isEmpty()) return EmojiCategory.HISTORY
        val clamped = scrollPx.coerceIn(0f, maxScrollPx)
        val probeX = clamped + minCellProbe()
        return (sectionAtContentX(probeX) ?: sections.first()).category
    }

    /** Emoji cell under screen coordinates ([x], [y]) at [scrollPx], or null. */
    fun hitTest(scrollPx: Float, x: Float, y: Float): EmojiHit? {
        if (metrics.cellWidthPx <= 0f || metrics.cellHeightPx <= 0f) return null
        val relX = x - metrics.gridLeftPx
        val relY = y - metrics.gridTopPx
        if (relX < 0f || relY < 0f ||
            relX >= metrics.gridWidthPx || relY >= metrics.gridHeightPx
        ) {
            return null
        }
        val contentX = relX + scrollPx
        for (sectionIndex in sections.indices) {
            val section = sections[sectionIndex]
            if (contentX < section.startXPx || contentX >= section.endXPx) continue
            if (section.emoji.isEmpty()) return null
            val col = floor((contentX - section.startXPx) / metrics.cellWidthPx).toInt()
            if (col !in 0 until section.columnCount) return null
            val row = floor(relY / metrics.cellHeightPx).toInt().coerceIn(0, rows - 1)
            val itemIndex = if (section.rowMajor) {
                row * section.columnCount + col
            } else {
                col * rows + row
            }
            if (itemIndex !in section.emoji.indices) return null
            return EmojiHit(
                sectionIndex = sectionIndex,
                category = section.category,
                itemIndex = itemIndex,
                emoji = section.emoji[itemIndex],
                column = col,
                row = row,
            )
        }
        return null
    }

    fun cellCenterX(section: EmojiLayoutSection, column: Int, scrollPx: Float): Float =
        metrics.gridLeftPx + section.startXPx + (column + 0.5f) * metrics.cellWidthPx - scrollPx

    fun cellCenterY(row: Int): Float =
        metrics.gridTopPx + (row + 0.5f) * metrics.cellHeightPx

    private fun minCellProbe(): Float =
        if (metrics.cellWidthPx > 0f) {
            minOf(metrics.cellWidthPx * 0.5f, metrics.gridWidthPx * 0.25f)
        } else {
            0f
        }

    private fun sectionAtContentX(contentX: Float): EmojiLayoutSection? {
        var result = sections.firstOrNull() ?: return null
        for (section in sections) {
            if (contentX >= section.startXPx) {
                result = section
            } else {
                break
            }
        }
        return result
    }
}
