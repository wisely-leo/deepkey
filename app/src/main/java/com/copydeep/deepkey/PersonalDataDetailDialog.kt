package com.copydeep.deepkey

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.copydeep.deepkey.ime.UserDataSummary
import com.copydeep.deepkey.ime.clipboard.ClipboardEntry
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Renders structured iOS 18 detail cards for each personal data store
 * (metric cards, wrapping frequency chips, LevelDB spec rows, emoji grid tiles,
 * and clipboard entry cards).
 */
internal object PersonalDataDetailDialog {

    private const val MAX_PREVIEW_WORDS = 40
    private const val MAX_PREVIEW_BIGRAMS = 24
    private const val MAX_PREVIEW_EMOJI = 60
    private const val MAX_PREVIEW_KAOMOJI = 40
    private const val EMOJI_GRID_COLUMNS = 5

    fun showEnglish(
        context: Context,
        summary: UserDataSummary,
        onClear: () -> Unit,
    ): Dialog {
        val snapshot = summary.english
        val subtitle = if (snapshot.isEmpty) {
            context.getString(R.string.data_detail_empty_badge)
        } else {
            context.getString(
                R.string.data_detail_english_subtitle,
                context.resources.getQuantityString(
                    R.plurals.data_count_words,
                    snapshot.words.size,
                    snapshot.words.size,
                ),
                context.resources.getQuantityString(
                    R.plurals.data_count_pairs,
                    snapshot.bigrams.size,
                    snapshot.bigrams.size,
                ),
            )
        }
        return showDetailCard(
            context = context,
            titleRes = R.string.data_english_title,
            subtitle = subtitle,
            clearLabelRes = if (snapshot.isEmpty) null else R.string.data_english_clear,
            onClearClicked = onClear,
        ) { body ->
            if (snapshot.isEmpty) {
                addEmptyStateCard(
                    container = body,
                    glyph = "Aa",
                    headline = context.getString(R.string.data_empty_headline),
                    description = context.getString(R.string.data_english_empty),
                )
                return@showDetailCard
            }

            addStatPairRow(
                container = body,
                leftValue = snapshot.words.size.toString(),
                leftLabel = context.getString(R.string.data_stat_en_words),
                rightValue = snapshot.bigrams.size.toString(),
                rightLabel = context.getString(R.string.data_stat_en_bigrams),
            )

            if (snapshot.words.isNotEmpty()) {
                addBlockTitle(body, context.getString(R.string.data_detail_en_words_header))
                val chipGroup = FlowChipLayout(context)
                for ((word, count) in snapshot.words.take(MAX_PREVIEW_WORDS)) {
                    chipGroup.addView(
                        createCountChip(
                            context = context,
                            primary = word,
                            count = count,
                            accent = false,
                        ),
                    )
                }
                body.addView(chipGroup)
                if (snapshot.words.size > MAX_PREVIEW_WORDS) {
                    addBlockFootnote(
                        body,
                        context.resources.getQuantityString(
                            R.plurals.data_detail_truncated_words,
                            snapshot.words.size,
                            MAX_PREVIEW_WORDS,
                            snapshot.words.size,
                        ),
                    )
                }
            }

            if (snapshot.bigrams.isNotEmpty()) {
                addBlockTitle(body, context.getString(R.string.data_detail_en_bigrams_header))
                val chipGroup = FlowChipLayout(context)
                for ((prev, next, count) in snapshot.bigrams.take(MAX_PREVIEW_BIGRAMS)) {
                    chipGroup.addView(
                        createCountChip(
                            context = context,
                            primary = "$prev $next",
                            count = count,
                            accent = true,
                        ),
                    )
                }
                body.addView(chipGroup)
                if (snapshot.bigrams.size > MAX_PREVIEW_BIGRAMS) {
                    addBlockFootnote(
                        body,
                        context.resources.getQuantityString(
                            R.plurals.data_detail_truncated_bigrams,
                            snapshot.bigrams.size,
                            MAX_PREVIEW_BIGRAMS,
                            snapshot.bigrams.size,
                        ),
                    )
                }
            }
        }
    }

    fun showChinese(
        context: Context,
        summary: UserDataSummary,
        onClear: () -> Unit,
    ): Dialog {
        val bytes = summary.chineseUserDbBytes
        val hasData = bytes > 0L
        val formattedSize = formatBytes(bytes)
        val subtitle = if (!hasData) {
            context.getString(R.string.data_detail_empty_badge)
        } else {
            context.getString(R.string.data_detail_chinese_subtitle, formattedSize)
        }
        return showDetailCard(
            context = context,
            titleRes = R.string.data_chinese_title,
            subtitle = subtitle,
            clearLabelRes = if (!hasData) null else R.string.data_chinese_clear,
            onClearClicked = onClear,
        ) { body ->
            if (!hasData) {
                addEmptyStateCard(
                    container = body,
                    glyph = "拼",
                    headline = context.getString(R.string.data_empty_headline),
                    description = context.getString(R.string.data_chinese_empty),
                )
                return@showDetailCard
            }

            addStatPairRow(
                container = body,
                leftValue = formattedSize,
                leftLabel = context.getString(R.string.data_stat_zh_size),
                rightValue = "LevelDB",
                rightLabel = context.getString(R.string.data_stat_zh_format),
            )

            addBlockFootnote(body, context.getString(R.string.data_chinese_safe_note))
        }
    }

    fun showEmoji(
        context: Context,
        summary: UserDataSummary,
        onClear: () -> Unit,
    ): Dialog {
        val items = summary.emoji
        val totalTaps = items.sumOf { it.second }
        val subtitle = if (items.isEmpty()) {
            context.getString(R.string.data_detail_empty_badge)
        } else {
            context.getString(R.string.data_detail_emoji_subtitle, items.size)
        }
        return showDetailCard(
            context = context,
            titleRes = R.string.data_emoji_title,
            subtitle = subtitle,
            clearLabelRes = if (items.isEmpty()) null else R.string.data_emoji_clear,
            onClearClicked = onClear,
        ) { body ->
            if (items.isEmpty()) {
                addEmptyStateCard(
                    container = body,
                    glyph = "☺",
                    headline = context.getString(R.string.data_empty_headline),
                    description = context.getString(R.string.data_emoji_empty),
                )
                return@showDetailCard
            }

            addStatPairRow(
                container = body,
                leftValue = items.size.toString(),
                leftLabel = context.getString(R.string.data_stat_emoji_unique),
                rightValue = totalTaps.toString(),
                rightLabel = context.getString(R.string.data_stat_emoji_total),
            )

            addBlockTitle(body, context.getString(R.string.data_detail_emoji_grid_header))
            val preview = items.take(MAX_PREVIEW_EMOJI)
            addEmojiGrid(body, preview)
            if (items.size > MAX_PREVIEW_EMOJI) {
                addBlockFootnote(
                    body,
                    context.getString(
                        R.string.data_detail_truncated_emoji,
                        MAX_PREVIEW_EMOJI,
                        items.size,
                    ),
                )
            }
        }
    }

    fun showKaomoji(
        context: Context,
        summary: UserDataSummary,
        onClear: () -> Unit,
    ): Dialog {
        val items = summary.kaomoji
        val totalTaps = items.sumOf { it.second }
        val subtitle = if (items.isEmpty()) {
            context.getString(R.string.data_detail_empty_badge)
        } else {
            context.getString(R.string.data_detail_kaomoji_subtitle, items.size)
        }
        return showDetailCard(
            context = context,
            titleRes = R.string.data_kaomoji_title,
            subtitle = subtitle,
            clearLabelRes = if (items.isEmpty()) null else R.string.data_kaomoji_clear,
            onClearClicked = onClear,
        ) { body ->
            if (items.isEmpty()) {
                addEmptyStateCard(
                    container = body,
                    glyph = "^_^",
                    headline = context.getString(R.string.data_empty_headline),
                    description = context.getString(R.string.data_kaomoji_empty),
                )
                return@showDetailCard
            }

            addStatPairRow(
                container = body,
                leftValue = items.size.toString(),
                leftLabel = context.getString(R.string.data_stat_kaomoji_unique),
                rightValue = totalTaps.toString(),
                rightLabel = context.getString(R.string.data_stat_kaomoji_total),
            )

            addBlockTitle(body, context.getString(R.string.data_detail_kaomoji_header))
            val chipGroup = FlowChipLayout(context)
            for ((kaomoji, count) in items.take(MAX_PREVIEW_KAOMOJI)) {
                chipGroup.addView(
                    createCountChip(
                        context = context,
                        primary = kaomoji,
                        count = count,
                        accent = false,
                    ),
                )
            }
            body.addView(chipGroup)
            if (items.size > MAX_PREVIEW_KAOMOJI) {
                addBlockFootnote(
                    body,
                    context.getString(
                        R.string.data_detail_truncated_kaomoji,
                        MAX_PREVIEW_KAOMOJI,
                        items.size,
                    ),
                )
            }
        }
    }

    fun showClipboard(
        context: Context,
        summary: UserDataSummary,
        onClear: () -> Unit,
    ): Dialog {
        val items = summary.clipboard
        val favoriteCount = items.count { it.favorite }
        val subtitle = if (items.isEmpty()) {
            context.getString(R.string.data_detail_empty_badge)
        } else if (favoriteCount > 0) {
            context.resources.getQuantityString(
                R.plurals.data_detail_clipboard_subtitle_fixed,
                items.size,
                items.size,
                favoriteCount,
            )
        } else {
            context.resources.getQuantityString(
                R.plurals.data_detail_clipboard_subtitle,
                items.size,
                items.size,
            )
        }
        return showDetailCard(
            context = context,
            titleRes = R.string.data_clipboard_title,
            subtitle = subtitle,
            clearLabelRes = if (items.isEmpty()) null else R.string.data_clipboard_clear,
            onClearClicked = onClear,
        ) { body ->
            if (items.isEmpty()) {
                addEmptyStateCard(
                    container = body,
                    glyph = "⎘",
                    headline = context.getString(R.string.data_empty_headline),
                    description = context.getString(R.string.data_clipboard_empty),
                )
                return@showDetailCard
            }

            items.forEachIndexed { index, entry ->
                addClipboardEntryCard(
                    container = body,
                    index = index,
                    entry = entry,
                )
            }
        }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }

    @SuppressLint("InflateParams")
    private fun showDetailCard(
        context: Context,
        titleRes: Int,
        subtitle: String,
        clearLabelRes: Int?,
        onClearClicked: () -> Unit,
        populateBody: (LinearLayout) -> Unit,
    ): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_personal_data_detail, null)
        view.findViewById<TextView>(R.id.detail_title).setText(titleRes)
        view.findViewById<TextView>(R.id.detail_subtitle).text = subtitle

        val body = view.findViewById<LinearLayout>(R.id.detail_body)
        val footer = view.findViewById<View>(R.id.detail_footer)
        val clearButton = view.findViewById<TextView>(R.id.detail_clear_button)

        val dialog = IosScreenChrome.createIosCardDialog(
            context = context,
            contentView = view,
            maxWidthDp = 460,
            horizontalMarginDp = 16,
        )
        view.findViewById<View>(R.id.detail_close).setOnClickListener { dialog.dismiss() }

        populateBody(body)

        if (clearLabelRes != null) {
            footer.visibility = View.VISIBLE
            clearButton.setText(clearLabelRes)
            clearButton.setOnClickListener {
                dialog.dismiss()
                onClearClicked()
            }
        } else {
            footer.visibility = View.GONE
        }

        dialog.show()
        return dialog
    }

    private fun addEmptyStateCard(
        container: LinearLayout,
        glyph: String,
        headline: String,
        description: String,
    ) {
        val context = container.context
        val dp = context.resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.bg_ios_detail_surface)
            setPadding((20 * dp).toInt(), (24 * dp).toInt(), (20 * dp).toInt(), (22 * dp).toInt())
        }

        val badge = TextView(context).apply {
            text = glyph
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setBackgroundResource(R.drawable.bg_ios_chip_accent)
            setTextColor(context.getColor(R.color.ios_accent))
            textSize = 20f
            typeface = IosScreenChrome.MEDIUM_TYPEFACE
            gravity = Gravity.CENTER
            val size = (48 * dp).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size)
        }
        card.addView(badge)

        val titleView = TextView(context).apply {
            text = headline
            setTextColor(context.getColor(R.color.ios_text_primary))
            textSize = 15f
            typeface = IosScreenChrome.MEDIUM_TYPEFACE
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (12 * dp).toInt()
            }
        }
        card.addView(titleView)

        val descView = TextView(context).apply {
            text = description
            setTextColor(context.getColor(R.color.ios_text_secondary))
            textSize = 13f
            gravity = Gravity.CENTER
            setLineSpacing(4f * dp, 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (8 * dp).toInt()
            }
        }
        card.addView(descView)

        container.addView(card)
    }

    private fun addStatPairRow(
        container: LinearLayout,
        leftValue: String,
        leftLabel: String,
        rightValue: String,
        rightLabel: String,
    ) {
        val context = container.context
        val dp = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(
            createStatTile(context, leftValue, leftLabel).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = (5 * dp).toInt() }
            },
        )
        row.addView(
            createStatTile(context, rightValue, rightLabel).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = (5 * dp).toInt() }
            },
        )
        container.addView(row)
    }

    private fun createStatTile(
        context: Context,
        value: String,
        label: String,
    ): LinearLayout {
        val dp = context.resources.displayMetrics.density
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_ios_detail_surface)
            setPadding((14 * dp).toInt(), (11 * dp).toInt(), (14 * dp).toInt(), (11 * dp).toInt())

            addView(
                TextView(context).apply {
                    text = value
                    setTextColor(context.getColor(R.color.ios_text_primary))
                    textSize = 20f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            addView(
                TextView(context).apply {
                    text = label
                    setTextColor(context.getColor(R.color.ios_text_secondary))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        topMargin = (2 * dp).toInt()
                    }
                },
            )
        }
    }

    private fun addBlockTitle(container: LinearLayout, title: String) {
        val context = container.context
        val dp = context.resources.displayMetrics.density
        container.addView(
            TextView(context).apply {
                text = title
                setTextColor(context.getColor(R.color.ios_text_secondary))
                textSize = 12f
                typeface = IosScreenChrome.MEDIUM_TYPEFACE
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = (14 * dp).toInt()
                    bottomMargin = (8 * dp).toInt()
                }
            },
        )
    }

    private fun addBlockFootnote(container: LinearLayout, note: String) {
        val context = container.context
        val dp = context.resources.displayMetrics.density
        container.addView(
            TextView(context).apply {
                text = note
                setTextColor(context.getColor(R.color.ios_text_tertiary))
                textSize = 12f
                setLineSpacing(3f * dp, 1f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = (8 * dp).toInt()
                }
            },
        )
    }

    private fun createCountChip(
        context: Context,
        primary: String,
        count: Int,
        accent: Boolean,
    ): TextView {
        val dp = context.resources.displayMetrics.density
        val countText = " ×$count"
        val span = SpannableStringBuilder(primary).apply {
            append(countText)
            setSpan(
                ForegroundColorSpan(
                    context.getColor(if (accent) R.color.ios_accent else R.color.ios_text_primary),
                ),
                0,
                primary.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            setSpan(
                ForegroundColorSpan(context.getColor(R.color.ios_text_secondary)),
                primary.length,
                length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            setSpan(
                RelativeSizeSpan(0.86f),
                primary.length,
                length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        return TextView(context).apply {
            text = span
            setBackgroundResource(if (accent) R.drawable.bg_ios_chip_accent else R.drawable.bg_ios_chip)
            typeface = IosScreenChrome.MEDIUM_TYPEFACE
            textSize = 13f
            setPadding((10 * dp).toInt(), (5 * dp).toInt(), (10 * dp).toInt(), (5 * dp).toInt())
        }
    }

    private fun addEmojiGrid(
        container: LinearLayout,
        items: List<Pair<String, Int>>,
    ) {
        val context = container.context
        val dp = context.resources.displayMetrics.density
        val gap = (6 * dp).toInt()

        for (start in items.indices step EMOJI_GRID_COLUMNS) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (start > 0) topMargin = gap
                }
            }
            for (col in 0 until EMOJI_GRID_COLUMNS) {
                val idx = start + col
                val cellParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f,
                ).apply {
                    if (col < EMOJI_GRID_COLUMNS - 1) marginEnd = gap
                }
                if (idx < items.size) {
                    val (emoji, count) = items[idx]
                    val tile = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setBackgroundResource(R.drawable.bg_ios_detail_surface)
                        setPadding((4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt(), (7 * dp).toInt())
                        addView(
                            TextView(context).apply {
                                text = emoji
                                textSize = 23f
                                gravity = Gravity.CENTER
                                maxLines = 1
                            },
                        )
                        addView(
                            TextView(context).apply {
                                text = context.getString(R.string.data_emoji_count_badge, count)
                                setTextColor(context.getColor(R.color.ios_text_secondary))
                                textSize = 11f
                                typeface = IosScreenChrome.MEDIUM_TYPEFACE
                                gravity = Gravity.CENTER
                                maxLines = 1
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                ).apply {
                                    topMargin = (2 * dp).toInt()
                                }
                            },
                        )
                    }
                    row.addView(tile, cellParams)
                } else {
                    row.addView(View(context).apply { visibility = View.INVISIBLE }, cellParams)
                }
            }
            container.addView(row)
        }
    }

    private fun addClipboardEntryCard(
        container: LinearLayout,
        index: Int,
        entry: ClipboardEntry,
    ) {
        val context = container.context
        val dp = context.resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_ios_detail_surface)
            setPadding((14 * dp).toInt(), (11 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (index > 0) topMargin = (8 * dp).toInt()
            }
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        headerRow.addView(
            TextView(context).apply {
                text = context.getString(R.string.data_clipboard_rank, index + 1)
                setBackgroundResource(R.drawable.bg_ios_chip)
                setTextColor(context.getColor(R.color.ios_text_secondary))
                textSize = 11f
                typeface = IosScreenChrome.MEDIUM_TYPEFACE
                setPadding((7 * dp).toInt(), (2 * dp).toInt(), (7 * dp).toInt(), (2 * dp).toInt())
            },
        )

        if (entry.favorite) {
            headerRow.addView(
                TextView(context).apply {
                    text = context.getString(R.string.data_clipboard_fixed_pill)
                    setBackgroundResource(R.drawable.bg_ios_chip_accent)
                    setTextColor(context.getColor(R.color.ios_accent))
                    textSize = 11f
                    typeface = IosScreenChrome.MEDIUM_TYPEFACE
                    setPadding((8 * dp).toInt(), (2 * dp).toInt(), (8 * dp).toInt(), (2 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        marginStart = (6 * dp).toInt()
                    }
                },
            )
        }

        headerRow.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

        val charCountText = context.resources.getQuantityString(
            R.plurals.data_clipboard_char_count,
            entry.text.length,
            entry.text.length,
        )
        val timeText = formatTimestamp(context, entry.timestamp)
        val metaText = if (timeText.isEmpty()) {
            charCountText
        } else {
            context.getString(R.string.data_clipboard_meta_format, timeText, charCountText)
        }
        headerRow.addView(
            TextView(context).apply {
                text = metaText
                setTextColor(context.getColor(R.color.ios_text_tertiary))
                textSize = 11f
            },
        )

        card.addView(headerRow)

        val bodyText = entry.text.trim().ifEmpty { entry.text }
        card.addView(
            TextView(context).apply {
                text = bodyText
                setTextColor(context.getColor(R.color.ios_text_primary))
                textSize = 14f
                setLineSpacing(3f * dp, 1f)
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = (7 * dp).toInt()
                }
            },
        )

        container.addView(card)
    }

    private fun formatTimestamp(context: Context, timestampMs: Long): String {
        if (timestampMs <= 0L) return ""
        val now = System.currentTimeMillis()
        val diff = now - timestampMs
        if (diff < 60_000L && diff >= 0L) {
            return context.getString(R.string.data_clipboard_time_just_now)
        }
        if (diff < 3_600_000L && diff > 0L) {
            return context.getString(R.string.data_clipboard_time_minutes_ago, (diff / 60_000L).toInt())
        }
        val today = Calendar.getInstance()
        val itemCal = Calendar.getInstance().apply { timeInMillis = timestampMs }
        val sameDay = today.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR) &&
            today.get(Calendar.DAY_OF_YEAR) == itemCal.get(Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "HH:mm" else "MM-dd HH:mm"
        val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
        return SimpleDateFormat(pattern, locale).format(Date(timestampMs))
    }

    /**
     * Lightweight horizontal wrapping layout for variable-width frequency chips.
     */
    private class FlowChipLayout(context: Context) : ViewGroup(context) {
        private val horizontalGapPx = (7 * context.resources.displayMetrics.density).toInt()
        private val verticalGapPx = (7 * context.resources.displayMetrics.density).toInt()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxWidth = MeasureSpec.getSize(widthMeasureSpec)
            val widthMode = MeasureSpec.getMode(widthMeasureSpec)
            val limit = if (widthMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else maxWidth

            val startPad = paddingStart
            val endPad = paddingEnd
            var x = startPad
            var y = paddingTop
            var lineHeight = 0
            var usedWidth = startPad + endPad

            val childWidthSpec = MeasureSpec.makeMeasureSpec(
                (limit - startPad - endPad).coerceAtLeast(0),
                if (widthMode == MeasureSpec.UNSPECIFIED) MeasureSpec.UNSPECIFIED else MeasureSpec.AT_MOST,
            )
            val childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == GONE) continue
                child.measure(childWidthSpec, childHeightSpec)
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (x > startPad && x + cw > limit - endPad) {
                    x = startPad
                    y += lineHeight + verticalGapPx
                    lineHeight = 0
                }
                usedWidth = max(usedWidth, x + cw + endPad)
                x += cw + horizontalGapPx
                lineHeight = max(lineHeight, ch)
            }

            val totalHeight = y + lineHeight + paddingBottom
            val resolvedWidth = when (widthMode) {
                MeasureSpec.EXACTLY -> maxWidth
                MeasureSpec.AT_MOST -> minOf(maxWidth, usedWidth)
                else -> usedWidth
            }
            setMeasuredDimension(resolvedWidth, resolveSize(totalHeight, heightMeasureSpec))
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val width = r - l
            val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val startPad = paddingStart
            val endPad = paddingEnd
            val limit = width - endPad
            var x = startPad
            var y = paddingTop
            var lineHeight = 0

            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility == GONE) continue
                val cw = child.measuredWidth
                val ch = child.measuredHeight
                if (x > startPad && x + cw > limit) {
                    x = startPad
                    y += lineHeight + verticalGapPx
                    lineHeight = 0
                }
                val childLeft = if (isRtl) width - x - cw else x
                child.layout(childLeft, y, childLeft + cw, y + ch)
                x += cw + horizontalGapPx
                lineHeight = max(lineHeight, ch)
            }
        }
    }
}
