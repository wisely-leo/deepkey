package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.annotation.StringRes
import com.copydeep.deepkey.R
import io.github.wiselyleo.softui.SoftUi

/**
 * DeepKey: SoftUi 弹层入口。
 *
 * 面板直接挂在 Activity 窗口的 decorView 上（与 SoftUi demo 的官方弹窗同源），
 * 不再创建额外的 Dialog 窗口：
 *  - 信息类长文本（许可证全文 / 更新说明）→ [SoftUi.infoDialog]；
 *  - 确认框 → [SoftUi.confirm]；
 *  - 自定义内容面板（数据详情 / 选项表 / 作者信息）→ [SoftUi.showPanel] +
 *    [SoftUi.PanelBuilder]，按钮使用 [SoftUi.button]。
 * 遮罩、圆角、毛玻璃、入场 / 退场动画、系统返回都由 SoftUi 负责，
 * 弹窗不会接管状态栏（修复弹出后状态栏变黑的问题）。
 */
object SoftUiDialogs {
    /** SoftUi 面板弹层句柄（面板本体挂在 Activity 窗口上，[dismiss] 关闭面板）。 */
    class Panel internal constructor(handle: SoftUi.PanelHandle? = null) {
        internal var handle: SoftUi.PanelHandle? = handle
        /** 面板所在的遮罩容器视图（全屏 FrameLayout）。 */
        val overlayView: View? get() = handle?.overlayView
        val isShowing: Boolean get() = handle?.isShowing == true
        fun dismiss() {
            runCatching { handle?.dismiss() }
        }
        @Suppress("UNCHECKED_CAST")
        fun <T : View> findViewById(id: Int): T = overlayView!!.findViewById<View>(id) as T
        fun setOnDismissListener(listener: () -> Unit) {
            handle?.setOnDismissListener { listener() }
        }
    }

    /**
     * 创建一个 SoftUi 面板弹层（底部上滑、28dp 圆角、遮罩压暗、毛玻璃）。
     *
     * @param dismissOnScrim true 时点击空白遮罩关闭（无关闭按钮的弹窗必须为 true）。
     * @param content 构建面板内容：`body` 为可滚动内容容器，`footer` 为滚动区以下的操作区。
     */
    fun sheet(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence? = null,
        titleId: Int = View.NO_ID,
        scrollable: Boolean = true,
        maxHeightFraction: Float = 0.62f,
        dismissOnScrim: Boolean = true,
        content: (body: LinearLayout, footer: LinearLayout, panel: Panel) -> Unit,
    ): Panel {
        SoftUi.initTheme(context)
        val anchor = resolveAnchor(context) ?: return Panel()
        val panel = Panel()
        val showTitle = if (title.isNotEmpty()) title.toString() else null
        val titleGap = when {
            showTitle == null -> 0f
            subtitle.isNullOrEmpty() -> 12f
            else -> 6f
        }
        val handle = SoftUi.showPanel(
            anchor,
            showTitle,
            titleGap,
            object : SoftUi.PanelBuilder {
                override fun build(
                    host: ViewGroup,
                    ctx: Context,
                    inner: LinearLayout,
                    panelView: FrameLayout,
                    dismiss: Runnable,
                ) {
                    buildPanelContent(context, subtitle, scrollable, maxHeightFraction, inner, panel, content)
                }
            },
        ) ?: return Panel()
        panel.handle = handle
        if (!dismissOnScrim) handle.setDismissOnScrim(false)
        if (titleId != View.NO_ID) {
            handle.overlayView.findViewWithTag<View>(SoftUi.TAG_DIALOG_TITLE)?.id = titleId
        }
        return panel
    }

    private fun buildPanelContent(
        context: Context,
        subtitle: CharSequence?,
        scrollable: Boolean,
        maxHeightFraction: Float,
        inner: LinearLayout,
        panel: Panel,
        content: (LinearLayout, LinearLayout, Panel) -> Unit,
    ) {
        val ctx = context
        if (!subtitle.isNullOrEmpty()) {
            val subtitleView = SoftUi.text(ctx, subtitle.toString(), SoftUi.SUB_SIZE, SoftUi.TEXT_SECONDARY)
            subtitleView.gravity = Gravity.CENTER
            subtitleView.setLineSpacing(SoftUi.dp(ctx, 3f).toFloat(), 1f)
            inner.addView(
                subtitleView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = SoftUi.dp(ctx, 12f) },
            )
        }
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val footer = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (scrollable) {
            val scroll = MaxHeightScrollView(ctx).apply {
                this.maxHeightFraction = maxHeightFraction
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                clipToPadding = false
            }
            scroll.addView(
                body,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            // SoftUi 面板的 inner 为了按压反馈关闭了 clipChildren，
            // 滚动内容会画到标题 / 底部按钮上；这里用默认裁剪的容器把滚动视口重新裁掉
            // （与官方 addDialogMessage 的做法一致）。
            val scrollClip = FrameLayout(ctx).apply {
                setClipChildren(true)
                setClipToPadding(true)
            }
            scrollClip.addView(
                scroll,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            inner.addView(
                scrollClip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        } else {
            inner.addView(
                body,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        inner.addView(
            footer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        content(body, footer, panel)
    }

    /** 确认弹层：走 SoftUi 官方 confirm（消息区、取消 / 确定按钮、遮罩行为都由官方渲染）。 */
    fun confirm(
        context: Context,
        @StringRes titleRes: Int,
        @StringRes messageRes: Int,
        @StringRes positiveRes: Int = R.string.data_dialog_clear_confirm,
        @StringRes negativeRes: Int = R.string.data_dialog_cancel,
        onConfirm: () -> Unit,
    ): Panel = confirm(
        context = context,
        title = context.getString(titleRes),
        message = context.getString(messageRes),
        positiveRes = positiveRes,
        negativeRes = negativeRes,
        onConfirm = onConfirm,
    )

    fun confirm(
        context: Context,
        title: CharSequence,
        message: CharSequence,
        @StringRes positiveRes: Int = R.string.data_dialog_clear_confirm,
        @StringRes negativeRes: Int = R.string.data_dialog_cancel,
        onConfirm: () -> Unit,
    ): Panel {
        SoftUi.initTheme(context)
        val anchor = resolveAnchor(context) ?: return Panel()
        val handle = SoftUi.confirm(
            anchor,
            title.toString(),
            message.toString(),
            context.getString(positiveRes),
            context.getString(negativeRes),
            SoftUi.ConfirmCb { onConfirm() },
        ) ?: return Panel()
        val overlay = handle.overlayView
        overlay.findViewWithTag<View>(SoftUi.TAG_DIALOG_TITLE)?.id = R.id.confirm_title
        overlay.findViewWithTag<View>(SoftUi.TAG_DIALOG_MESSAGE)?.id = R.id.confirm_message
        overlay.findViewWithTag<View>(SoftUi.TAG_DIALOG_CANCEL)?.id = R.id.confirm_cancel
        overlay.findViewWithTag<View>(SoftUi.TAG_DIALOG_OK)?.id = R.id.confirm_positive
        return Panel(handle)
    }

    /** 长文本查看弹层（许可证全文 / 更新说明），走 SoftUi 官方信息对话框。 */
    fun textViewer(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence?,
        body: CharSequence,
        @StringRes actionRes: Int? = null,
        onAction: (() -> Unit)? = null,
    ): Panel {
        SoftUi.initTheme(context)
        val anchor = resolveAnchor(context) ?: return Panel()
        val handle = SoftUi.infoDialog(
            anchor,
            title.toString(),
            subtitle?.toString(),
            body.toString(),
            context.getString(R.string.data_dialog_close),
            actionRes?.let { context.getString(it) },
            onAction?.let { callback -> Runnable { callback() } },
        ) ?: return Panel()
        handle.overlayView
            .findViewWithTag<View>(SoftUi.TAG_DIALOG_MESSAGE)
            ?.let { it.id = R.id.viewer_body }
        return Panel(handle)
    }

    /**
     * Markdown 查看弹层（更新日志 / GitHub Release 说明）：渲染与面板滚动区
     * 都由 SoftUi 官方 Markdown 能力负责（[SoftUi.markdownDialog]）。
     */
    fun markdownViewer(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence?,
        markdown: CharSequence,
        @StringRes actionRes: Int? = null,
        onAction: (() -> Unit)? = null,
    ): Panel {
        SoftUi.initTheme(context)
        val anchor = resolveAnchor(context) ?: return Panel()
        val handle = SoftUi.markdownDialog(
            anchor,
            title.toString(),
            subtitle?.toString(),
            markdown.toString(),
            context.getString(R.string.data_dialog_close),
            actionRes?.let { context.getString(it) },
            onAction?.let { callback -> Runnable { callback() } },
        ) ?: return Panel()
        handle.overlayView
            .findViewWithTag<View>(SoftUi.TAG_DIALOG_MESSAGE)
            ?.let { it.id = R.id.viewer_body }
        return Panel(handle)
    }

    /**
     * 数据详情弹层：走 SoftUi 官方 infoDialog 外壳（标题 + 副标题 + 官方滚动内容区 +
     * 关闭 / 主操作按钮），正文由 [content] 填充到 `LinearLayout` 中。
     *
     * 主操作按钮（如「重置中文词库」）用危险色样式；点击后先关闭弹层再回调 [onAction]。
     */
    fun detail(
        context: Context,
        title: CharSequence,
        subtitle: CharSequence?,
        @StringRes actionRes: Int? = null,
        onAction: (() -> Unit)? = null,
        content: (LinearLayout) -> Unit,
    ): Panel {
        SoftUi.initTheme(context)
        val anchor = resolveAnchor(context) ?: return Panel()
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            id = R.id.detail_body
        }
        content(body)
        val actionLabel = actionRes?.let { context.getString(it) }
        val handle = SoftUi.infoDialog(
            anchor,
            title.toString(),
            subtitle?.toString(),
            body,
            context.getString(R.string.data_dialog_close),
            actionLabel,
            SoftUi.DESTRUCTIVE,
            Runnable { onAction?.invoke() },
        ) ?: return Panel()
        if (actionLabel != null) {
            handle.overlayView
                .findViewWithTag<View>(SoftUi.TAG_DIALOG_OK)
                ?.id = R.id.detail_clear_button
        }
        return Panel(handle)
    }

    private fun resolveAnchor(context: Context): View? =
        findActivity(context)?.window?.decorView

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}