package com.copydeep.deepkey
import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import com.copydeep.deepkey.ime.UserDataManager
import com.copydeep.deepkey.ime.UserDataSummary
import com.copydeep.deepkey.ui.chrome.AppLocaleActivity
import com.copydeep.deepkey.ui.chrome.SoftUiDialogs
import com.copydeep.deepkey.ui.data.PersonalDataDetailDialog
import com.copydeep.deepkey.ui.data.PersonalDataFormatter
import io.github.wiselyleo.softui.SoftUi

/**
 * Secondary screen dedicated to inspecting and resetting on-device personal data
 * (English prediction dictionary, Chinese LevelDB userdb, emoji frequency history,
 * kaomoji frequency history, and local clipboard history).
 *
 * <p>DeepKey: 本页已切换到 SoftUi（仅 UI 层，业务逻辑不变）。
 */
class PersonalDataActivity : AppLocaleActivity() {

    private lateinit var dataEnglishValue: TextView
    private lateinit var dataChineseValue: TextView
    private lateinit var dataEmojiValue: TextView
    private lateinit var dataKaomojiValue: TextView
    private lateinit var dataClipboardValue: TextView
    private lateinit var dataClearAllRow: TextView
    private var page: View? = null
    private var backHandle: SoftUi.BackHandle? = null
    private var leaving = false
    private var dialogRequestSeq = 0
    private var inspectRequestSeq = 0
    private var lastHasAnyData = false

    private val clearListener = object : UserDataManager.ClearListener {
        override fun onClearStateChanged(inFlight: Boolean) {
            if (isDestroyed || isFinishing) return
            dataClearAllRow.isEnabled = !inFlight && lastHasAnyData
        }

        override fun onClearFinished(kind: UserDataManager.ClearKind, ok: Boolean) {
            if (isDestroyed || isFinishing) return
            refreshPersonalDataUi()
            val successRes = if (kind == UserDataManager.ClearKind.ALL) {
                R.string.data_clear_all_done
            } else {
                R.string.data_dialog_cleared
            }
            val toastRes = if (ok) successRes else R.string.data_dialog_clear_failed
            Toast.makeText(this@PersonalDataActivity, toastRes, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SoftUi.initTheme(this)
        SoftUi.setDialogLabels(
            getString(R.string.dialog_ok),
            getString(R.string.data_dialog_cancel),
            getString(R.string.data_dialog_close),
        )
        SoftUi.edgeToEdge(this)
        buildPage(animateIn = savedInstanceState == null)
    }

    override fun onStart() {
        super.onStart()
        UserDataManager.addClearListener(clearListener)
    }

    override fun onStop() {
        UserDataManager.removeClearListener(clearListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (isRecreatingForLocale) return
        dataClearAllRow.isEnabled = !UserDataManager.isClearInFlight && lastHasAnyData
        refreshPersonalDataUi()
    }

    override fun onPause() {
        // Invalidate any in-flight async dialog open triggered before leaving foreground.
        dialogRequestSeq++
        super.onPause()
    }

    override fun onDestroy() {
        backHandle?.unregister()
        backHandle = null
        super.onDestroy()
    }

    // API 33+ 的返回由 SoftUi.bindBack 注册的 OnBackInvokedDispatcher 接管；
    // 此重写仅在 API < 33 上作为系统返回兜底。
    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        if (SoftUi.dismissTopPanel()) return
        goBack()
    }

    /** 顶栏返回按钮 / 系统返回共用：向右滑出后关闭。 */
    private fun goBack() {
        val pageView = page
        if (pageView == null) {
            finish()
            return
        }
        if (leaving || isFinishing || isDestroyed) return
        leaving = true
        val width = pageView.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        if (pageView.translationX >= width - 1) {
            finish()
            return
        }
        SoftUi.slideOut(pageView) { finish() }
    }

    private fun buildPage(animateIn: Boolean) {
        val pageView = SoftUi.scrollingScreen(this, getString(R.string.personal_data_title)) {
            goBack()
        }
        page = pageView
        pageView.findViewWithTag<TextView>("softui:title")?.id = R.id.subpage_title
        val content = SoftUi.contentOf(pageView) ?: return
        content.id = R.id.personal_data_content

        val intro = TextView(this).apply {
            text = getString(R.string.data_overview_intro)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, SoftUi.SUB_SIZE)
            setTextColor(SoftUi.TEXT_SECONDARY)
            setLineSpacing(SoftUi.dp(this@PersonalDataActivity, 3f).toFloat(), 1f)
        }
        SoftUi.stack(content, SoftUi.card(this, intro))

        dataEnglishValue = valueText().apply { id = R.id.data_english_value }
        dataChineseValue = valueText().apply { id = R.id.data_chinese_value }
        dataEmojiValue = valueText().apply { id = R.id.data_emoji_value }
        dataKaomojiValue = valueText().apply { id = R.id.data_kaomoji_value }
        dataClipboardValue = valueText().apply { id = R.id.data_clipboard_value }

        val englishRow = SoftUi.actionArrow(
            this,
            getString(R.string.data_english_title),
            dataEnglishValue,
        ) {
            openDataDetail(
                showDetail = PersonalDataDetailDialog::showEnglish,
                clearTitleRes = R.string.data_english_clear,
                clearMessageRes = R.string.data_english_confirm,
                clearAction = UserDataManager::clearEnglish,
            )
        }.apply { id = R.id.data_english_row }
        val chineseRow = SoftUi.actionArrow(
            this,
            getString(R.string.data_chinese_title),
            dataChineseValue,
        ) {
            openDataDetail(
                showDetail = PersonalDataDetailDialog::showChinese,
                clearTitleRes = R.string.data_chinese_clear,
                clearMessageRes = R.string.data_chinese_confirm,
                clearAction = UserDataManager::clearChinese,
            )
        }.apply { id = R.id.data_chinese_row }
        val emojiRow = SoftUi.actionArrow(
            this,
            getString(R.string.data_emoji_title),
            dataEmojiValue,
        ) {
            openDataDetail(
                showDetail = PersonalDataDetailDialog::showEmoji,
                clearTitleRes = R.string.data_emoji_clear,
                clearMessageRes = R.string.data_emoji_confirm,
                clearAction = UserDataManager::clearEmoji,
            )
        }.apply { id = R.id.data_emoji_row }
        val kaomojiRow = SoftUi.actionArrow(
            this,
            getString(R.string.data_kaomoji_title),
            dataKaomojiValue,
        ) {
            openDataDetail(
                showDetail = PersonalDataDetailDialog::showKaomoji,
                clearTitleRes = R.string.data_kaomoji_clear,
                clearMessageRes = R.string.data_kaomoji_confirm,
                clearAction = UserDataManager::clearKaomoji,
            )
        }.apply { id = R.id.data_kaomoji_row }
        val clipboardRow = SoftUi.actionArrow(
            this,
            getString(R.string.data_clipboard_title),
            dataClipboardValue,
        ) {
            openDataDetail(
                showDetail = PersonalDataDetailDialog::showClipboard,
                clearTitleRes = R.string.data_clipboard_clear,
                clearMessageRes = R.string.data_clipboard_confirm,
                clearAction = UserDataManager::clearClipboard,
            )
        }.apply { id = R.id.data_clipboard_row }

        SoftUi.stack(
            content,
            SoftUi.card(
                this,
                englishRow,
                chineseRow,
                emojiRow,
                kaomojiRow,
                clipboardRow,
            ),
        )

        dataClearAllRow = SoftUi.button(
            this,
            getString(R.string.data_clear_all),
            SoftUi.BUTTON_DESTRUCTIVE,
        ) {
            confirmClearAll()
        }.apply {
            id = R.id.data_clear_all_row
        }
        SoftUi.stack(content, SoftUi.card(this, dataClearAllRow))

        val navHeight = SoftUi.navBarH(this)
        if (navHeight > 0) {
            content.addView(
                View(this),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    navHeight,
                ),
            )
        }
        setContentView(pageView)
        backHandle = SoftUi.bindBack(pageView) { goBack() }
        if (animateIn) SoftUi.slideIn(pageView)
    }

    private fun valueText(): TextView =
        SoftUi.text(this, "", SoftUi.SUB_SIZE, SoftUi.TEXT_SECONDARY)

    private fun confirmClearAll() {
        if (UserDataManager.isClearInFlight) return
        val requestId = ++dialogRequestSeq
        refreshPersonalDataUi { summary ->
            if (UserDataManager.isClearInFlight || requestId != dialogRequestSeq || !canShowDialog) {
                return@refreshPersonalDataUi
            }
            if (!summary.hasAnyData) return@refreshPersonalDataUi
            showManagedDialog {
                SoftUiDialogs.confirm(
                    context = this,
                    titleRes = R.string.data_clear_all_title,
                    messageRes = R.string.data_clear_all_confirm,
                ) {
                    if (UserDataManager.isClearInFlight) return@confirm
                    UserDataManager.clearAll(applicationContext) {}
                }
            }
        }
    }

    private fun openDataDetail(
        showDetail: (PersonalDataActivity, UserDataSummary, () -> Unit) -> SoftUiDialogs.Panel,
        @StringRes clearTitleRes: Int,
        @StringRes clearMessageRes: Int,
        clearAction: (Context, (Boolean) -> Unit) -> Unit,
    ) {
        if (UserDataManager.isClearInFlight) return
        val requestId = ++dialogRequestSeq
        refreshPersonalDataUi { summary ->
            if (UserDataManager.isClearInFlight || requestId != dialogRequestSeq || !canShowDialog) {
                return@refreshPersonalDataUi
            }
            showManagedDialog {
                showDetail(this, summary) {
                    showManagedDialog {
                        SoftUiDialogs.confirm(
                            context = this,
                            titleRes = clearTitleRes,
                            messageRes = clearMessageRes,
                        ) {
                            if (UserDataManager.isClearInFlight) return@confirm
                            clearAction(applicationContext) {}
                        }
                    }
                }
            }
        }
    }

    private fun refreshPersonalDataUi(onReady: ((UserDataSummary) -> Unit)? = null) {
        val seq = ++inspectRequestSeq
        UserDataManager.inspectAsync(this) { summary ->
            if (isDestroyed || isFinishing || seq != inspectRequestSeq) return@inspectAsync
            renderPersonalDataSummary(summary)
            onReady?.invoke(summary)
        }
    }

    private fun renderPersonalDataSummary(summary: UserDataSummary) {
        lastHasAnyData = summary.hasAnyData
        dataEnglishValue.text = PersonalDataFormatter.englishSummary(this, summary.english)
        dataChineseValue.text = PersonalDataFormatter.chineseSummary(this, summary)
        dataEmojiValue.text = PersonalDataFormatter.emojiSummary(this, summary.emoji.size)
        dataKaomojiValue.text = PersonalDataFormatter.kaomojiSummary(this, summary.kaomoji.size)
        dataClipboardValue.text = PersonalDataFormatter.clipboardSummary(this, summary.clipboard)
        dataClearAllRow.isEnabled = !UserDataManager.isClearInFlight && summary.hasAnyData
    }
}
