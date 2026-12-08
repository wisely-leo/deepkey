package com.copydeep.deepkey

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.keyboard.style.KeyboardSettings

/**
 * Multi-select modal sheet reusing [R.layout.dialog_app_language] to toggle
 * enabled built-in keyboards (English / Chinese) while ensuring at least one
 * remains active.
 */
internal object KeyboardLanguagesDialog {

    private class OptionViews(
        val row: LinearLayout,
        val title: TextView,
        val check: TextView,
        var checked: Boolean = true,
    )

    @SuppressLint("InflateParams")
    fun show(
        activity: Activity,
        settingsStore: KeyboardSettingsStore,
        onChanged: () -> Unit,
    ): Dialog {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_app_language, null)
        view.findViewById<TextView>(R.id.language_dialog_title).setText(R.string.keyboards_dialog_title)
        view.findViewById<TextView>(R.id.language_dialog_subtitle).setText(R.string.keyboards_dialog_subtitle)
        val container = view.findViewById<LinearLayout>(R.id.language_options_container)

        val dialog = IosScreenChrome.createIosCardDialog(
            context = activity,
            contentView = view,
            maxWidthDp = 420,
            horizontalMarginDp = 20,
        )
        view.findViewById<View>(R.id.language_dialog_close).setOnClickListener { dialog.dismiss() }

        val englishOption = createOptionRow(activity, R.string.english_keyboard_title, topGap = false)
        val chineseOption = createOptionRow(activity, R.string.chinese_keyboard_title, topGap = true)
        container.addView(englishOption.row)
        container.addView(chineseOption.row)

        fun sync(settings: KeyboardSettings) {
            applyOptionState(
                activity = activity,
                option = englishOption,
                checked = settings.englishEnabled,
                enabled = settings.chineseEnabled,
            )
            applyOptionState(
                activity = activity,
                option = chineseOption,
                checked = settings.chineseEnabled,
                enabled = settings.englishEnabled,
            )
        }

        englishOption.row.setOnClickListener {
            val current = settingsStore.load()
            if (!current.chineseEnabled && current.englishEnabled) return@setOnClickListener
            settingsStore.saveEnglishEnabled(!current.englishEnabled)
            sync(settingsStore.load())
            onChanged()
        }
        chineseOption.row.setOnClickListener {
            val current = settingsStore.load()
            if (!current.englishEnabled && current.chineseEnabled) return@setOnClickListener
            settingsStore.saveChineseEnabled(!current.chineseEnabled)
            sync(settingsStore.load())
            onChanged()
        }

        sync(settingsStore.load())
        dialog.show()
        return dialog
    }

    private fun createOptionRow(
        activity: Activity,
        titleRes: Int,
        topGap: Boolean,
    ): OptionViews {
        val dp = activity.resources.displayMetrics.density
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = (48 * dp).toInt()
            setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                if (topGap) topMargin = (8 * dp).toInt()
            }
        }
        val title = TextView(activity).apply {
            setText(titleRes)
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = (10 * dp).toInt() }
        }
        val check = TextView(activity).apply {
            text = "✓"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            textSize = 16f
            typeface = IosScreenChrome.MEDIUM_TYPEFACE
            setTextColor(activity.getColor(R.color.ios_accent))
        }
        row.addView(title)
        row.addView(check)

        val option = OptionViews(row = row, title = title, check = check)
        ViewCompat.setAccessibilityDelegate(
            row,
            object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(
                    host: View,
                    info: AccessibilityNodeInfoCompat,
                ) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = CheckBox::class.java.name
                    info.isCheckable = true
                    info.checked = if (option.checked) {
                        AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE
                    } else {
                        AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
                    }
                }
            },
        )
        return option
    }

    private fun applyOptionState(
        activity: Activity,
        option: OptionViews,
        checked: Boolean,
        enabled: Boolean,
    ) {
        option.checked = checked
        option.row.isSelected = checked
        option.row.isEnabled = enabled
        option.row.alpha = if (enabled) 1f else 0.65f
        option.row.setBackgroundResource(
            if (checked) R.drawable.bg_ios_detail_surface_accent else R.drawable.bg_ios_detail_surface,
        )
        option.title.typeface = if (checked) IosScreenChrome.MEDIUM_TYPEFACE else Typeface.DEFAULT
        option.title.setTextColor(
            activity.getColor(if (checked) R.color.ios_accent else R.color.ios_text_primary),
        )
        option.check.visibility = if (checked) View.VISIBLE else View.INVISIBLE
    }
}
