package com.copydeep.deepkey

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Displays an iOS-styled modal selection sheet allowing the user to keep the
 * app UI aligned with the system language or override it explicitly.
 */
internal object AppLanguageDialog {

    @SuppressLint("InflateParams")
    fun show(
        activity: Activity,
        onLanguageApplied: (() -> Unit)? = null,
    ): Dialog {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_app_language, null)
        val container = view.findViewById<LinearLayout>(R.id.language_options_container)
        val current = AppLanguageManager.getSelected(activity)
        val dp = activity.resources.displayMetrics.density

        val dialog = IosScreenChrome.createIosCardDialog(
            context = activity,
            contentView = view,
            maxWidthDp = 420,
            horizontalMarginDp = 20,
        )
        view.findViewById<View>(R.id.language_dialog_close).setOnClickListener { dialog.dismiss() }

        val options = listOf(
            AppLanguage.FOLLOW_SYSTEM,
            AppLanguage.CHINESE,
            AppLanguage.ENGLISH,
        )
        options.forEachIndexed { index, option ->
            val selected = option == current
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                isSelected = selected
                minimumHeight = (48 * dp).toInt()
                setBackgroundResource(
                    if (selected) R.drawable.bg_ios_detail_surface_accent else R.drawable.bg_ios_detail_surface,
                )
                setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (index > 0) topMargin = (8 * dp).toInt()
                }
            }

            row.addView(
                TextView(activity).apply {
                    setText(option.titleRes)
                    textSize = 15f
                    typeface = if (selected) IosScreenChrome.MEDIUM_TYPEFACE else Typeface.DEFAULT
                    setTextColor(
                        activity.getColor(if (selected) R.color.ios_accent else R.color.ios_text_primary),
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f,
                    ).apply { marginEnd = (10 * dp).toInt() }
                },
            )

            if (selected) {
                row.addView(
                    TextView(activity).apply {
                        text = "✓"
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        textSize = 16f
                        typeface = IosScreenChrome.MEDIUM_TYPEFACE
                        setTextColor(activity.getColor(R.color.ios_accent))
                    },
                )
            }

            row.setOnClickListener {
                dialog.dismiss()
                AppLanguageManager.setSelected(activity, option, onLanguageApplied)
            }
            container.addView(row)
        }

        dialog.show()
        return dialog
    }
}
