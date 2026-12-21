package com.copydeep.deepkey.ui.chrome

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.copydeep.deepkey.R
import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import kotlin.math.max
import kotlin.math.min

/**
 * Shared iOS 18 grouped-card UI helpers, window-inset setup, and modal dialogs
 * used across [SetupActivity] and its secondary pages.
 */
internal object IosScreenChrome {

    internal val MEDIUM_TYPEFACE: Typeface =
        Typeface.create("sans-serif-medium", Typeface.NORMAL)

    internal val MEDIUM_BOLD_TYPEFACE: Typeface =
        Typeface.create("sans-serif-medium", Typeface.BOLD)

    fun bindSubpageTopBar(activity: Activity, titleRes: Int) {
        val titleView = activity.findViewById<TextView>(R.id.subpage_title)
        val backView = activity.findViewById<View>(R.id.subpage_back)
        titleView.setText(titleRes)
        backView.contentDescription = activity.getString(R.string.subpage_back_a11y)
        backView.setOnClickListener { activity.finish() }

        // Keep the title geometrically centered on normal screens while reserving
        // symmetric horizontal margins matching the Back button so large fonts or
        // long English titles ellipsize cleanly instead of overlapping Back.
        val dp = activity.resources.displayMetrics.density
        val minMarginPx = (80 * dp).toInt()
        val gapPx = (8 * dp).toInt()
        fun syncTitleMargin() {
            val sideMargin = max(minMarginPx, backView.width + gapPx)
            val lp = titleView.layoutParams as? FrameLayout.LayoutParams ?: return
            if (lp.marginStart != sideMargin || lp.marginEnd != sideMargin) {
                lp.marginStart = sideMargin
                lp.marginEnd = sideMargin
                titleView.layoutParams = lp
            }
        }
        syncTitleMargin()
        backView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            titleView.post { syncTitleMargin() }
        }
    }

    /**
     * Applies display-cutout and system-bar padding cleanly to a screen whose
     * outer container ([root]) receives left/top/right insets and whose inner
     * scrollable body ([content]) receives bottom inset padding.
     */
    fun applySubpageWindowInsets(
        root: View,
        content: View,
    ) {
        val rootBaseLeft = root.paddingLeft
        val rootBaseTop = root.paddingTop
        val rootBaseRight = root.paddingRight
        val rootBaseBottom = root.paddingBottom
        val baseStart = content.paddingStart
        val baseTop = content.paddingTop
        val baseEnd = content.paddingEnd
        val baseBottom = content.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            root.setPadding(
                rootBaseLeft + bars.left,
                rootBaseTop + bars.top,
                rootBaseRight + bars.right,
                rootBaseBottom,
            )
            content.setPaddingRelative(
                baseStart,
                baseTop,
                baseEnd,
                baseBottom + bars.bottom,
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    /** Convenience wrapper for scrollable root screens such as [SetupActivity]. */
    fun applyScrollRootWindowInsets(
        scrollView: View,
        content: View,
    ) = applySubpageWindowInsets(root = scrollView, content = content)

    fun createSectionHeader(
        context: Context,
        text: CharSequence,
        topMarginDp: Int = 22,
        bottomMarginDp: Int = 8,
    ): TextView {
        val dp = context.resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            setTextColor(context.getColor(R.color.ios_text_secondary))
            textSize = 13f
            typeface = MEDIUM_TYPEFACE
            setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (topMarginDp * dp).toInt()
                bottomMargin = (bottomMarginDp * dp).toInt()
            }
        }
    }

    fun createSectionFooter(
        context: Context,
        text: CharSequence,
        topMarginDp: Int = 8,
    ): TextView {
        val dp = context.resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            setTextColor(context.getColor(R.color.ios_text_secondary))
            textSize = 12f
            setLineSpacing(3f * dp, 1f)
            setPadding((16 * dp).toInt(), 0, (16 * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (topMarginDp * dp).toInt()
            }
        }
    }

    fun createCardGroup(context: Context): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_ios_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

    fun createIntroCard(context: Context, text: CharSequence): LinearLayout {
        val dp = context.resources.displayMetrics.density
        return createCardGroup(context).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = (16 * dp).toInt()
            addView(
                TextView(context).apply {
                    this.text = text
                    setTextColor(context.getColor(R.color.ios_text_secondary))
                    textSize = 14f
                    setLineSpacing(4f * dp, 1f)
                    setPadding(
                        (16 * dp).toInt(),
                        (14 * dp).toInt(),
                        (16 * dp).toInt(),
                        (14 * dp).toInt(),
                    )
                },
            )
        }
    }

    fun createCardDivider(context: Context, startMarginDp: Int = 16): View {
        val dp = context.resources.displayMetrics.density
        return View(context).apply {
            setBackgroundColor(context.getColor(R.color.ios_divider))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                1,
            ).apply {
                marginStart = (startMarginDp * dp).toInt()
            }
        }
    }

    fun rowRippleRes(index: Int, total: Int): Int = when {
        total <= 1 -> R.drawable.bg_ios_card_single_ripple
        index == 0 -> R.drawable.bg_ios_card_top_ripple
        index == total - 1 -> R.drawable.bg_ios_card_bottom_ripple
        else -> R.drawable.bg_ios_card_middle_ripple
    }

    fun createIosCardDialog(
        context: Context,
        contentView: View,
        maxWidthDp: Int = 420,
        horizontalMarginDp: Int = 20,
    ): Dialog {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(contentView)
        dialog.setCanceledOnTouchOutside(true)

        val window = dialog.window
        if (window != null) {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0.42f)
            val dp = context.resources.displayMetrics.density
            val windowWidth = usableWindowSizePx(context).first
            val maxW = (maxWidthDp * dp).toInt()
            val availableW = windowWidth - (horizontalMarginDp * 2 * dp).toInt()
            val width = when {
                availableW > 0 -> min(maxW, availableW)
                windowWidth > 0 -> min(maxW, windowWidth)
                else -> ViewGroup.LayoutParams.MATCH_PARENT
            }
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            window.setGravity(Gravity.CENTER)
        }
        return dialog
    }

    /** Binds the shared [R.layout.view_ios_dialog_header] title, optional subtitle, and close button. */
    fun bindSheetHeader(
        root: View,
        dialog: Dialog,
        title: CharSequence,
        subtitle: CharSequence? = null,
    ) {
        root.findViewById<TextView>(R.id.sheet_dialog_title).text = title
        val subtitleView = root.findViewById<TextView>(R.id.sheet_dialog_subtitle)
        if (subtitle.isNullOrBlank()) {
            subtitleView.visibility = View.GONE
        } else {
            subtitleView.text = subtitle
            subtitleView.visibility = View.VISIBLE
        }
        root.findViewById<View>(R.id.sheet_dialog_close).setOnClickListener { dialog.dismiss() }
    }

    /** Returns usable `(widthPx, heightPx)` excluding system bars and display cutouts. */
    fun usableWindowSizePx(context: Context): Pair<Int, Int> {
        val fallback = context.resources.displayMetrics
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = context.getSystemService(WindowManager::class.java)
            val metrics = runCatching { wm?.currentWindowMetrics }.getOrNull()
            if (metrics != null) {
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                val usableW = metrics.bounds.width() - insets.left - insets.right
                val usableH = metrics.bounds.height() - insets.top - insets.bottom
                if (usableW > 0 && usableH > 0) return usableW to usableH
            }
        }
        return fallback.widthPixels to fallback.heightPixels
    }

    fun showIosConfirmDialog(
        context: Context,
        titleRes: Int,
        messageRes: Int,
        positiveRes: Int = R.string.data_dialog_clear_confirm,
        negativeRes: Int = R.string.data_dialog_cancel,
        onConfirm: () -> Unit,
    ): Dialog = showIosConfirmDialog(
        context = context,
        title = context.getString(titleRes),
        message = context.getString(messageRes),
        positiveRes = positiveRes,
        negativeRes = negativeRes,
        onConfirm = onConfirm,
    )

    @SuppressLint("InflateParams")
    fun showIosConfirmDialog(
        context: Context,
        title: CharSequence,
        message: CharSequence,
        positiveRes: Int = R.string.data_dialog_clear_confirm,
        negativeRes: Int = R.string.data_dialog_cancel,
        positiveAccent: Boolean = false,
        onConfirm: () -> Unit,
    ): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_ios_confirm, null)
        view.findViewById<TextView>(R.id.confirm_title).text = title
        view.findViewById<TextView>(R.id.confirm_message).text = message

        val cancelBtn = view.findViewById<TextView>(R.id.confirm_cancel)
        cancelBtn.setText(negativeRes)

        val positiveBtn = view.findViewById<TextView>(R.id.confirm_positive)
        positiveBtn.setText(positiveRes)
        if (positiveAccent) {
            positiveBtn.setBackgroundResource(R.drawable.bg_ios_chip_accent)
            positiveBtn.setTextColor(context.getColor(R.color.ios_accent))
        }

        val dialog = createIosCardDialog(context, view, maxWidthDp = 360, horizontalMarginDp = 28)
        cancelBtn.setOnClickListener { dialog.dismiss() }
        var confirmed = false
        positiveBtn.setOnClickListener {
            if (confirmed) return@setOnClickListener
            confirmed = true
            positiveBtn.isEnabled = false
            dialog.dismiss()
            onConfirm()
        }
        dialog.show()
        return dialog
    }

    @SuppressLint("InflateParams")
    fun showIosTextViewerDialog(
        context: Context,
        title: String,
        subtitle: String?,
        body: String,
        actionRes: Int? = null,
        onAction: (() -> Unit)? = null,
    ): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_ios_text_viewer, null)
        view.findViewById<TextView>(R.id.viewer_body).text = body
        val dialog = createIosCardDialog(context, view, maxWidthDp = 500, horizontalMarginDp = 16)
        bindSheetHeader(root = view, dialog = dialog, title = title, subtitle = subtitle)
        val actionBtn = view.findViewById<TextView>(R.id.viewer_action)
        if (actionRes != null && onAction != null) {
            actionBtn.setText(actionRes)
            actionBtn.setOnClickListener {
                dialog.dismiss()
                onAction()
            }
            actionBtn.visibility = View.VISIBLE
        }
        dialog.show()
        return dialog
    }

    fun hasCustomizedKeyboardSettings(
        context: Context,
        settings: KeyboardSettings,
        isButtonNavigation: Boolean = KeyboardEnvironment.isButtonNavigation(context),
    ): Boolean = settings.hasCustomizedSettings(isButtonNavigation = isButtonNavigation)

    fun appVersionName(context: Context): String =
        StoragePaths.appVersionName(context, fallback = "1.0.0")
}
