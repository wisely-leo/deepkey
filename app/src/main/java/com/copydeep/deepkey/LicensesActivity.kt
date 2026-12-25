package com.copydeep.deepkey

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.copydeep.deepkey.ime.HistorySaveScheduler
import com.copydeep.deepkey.ui.chrome.AppLocaleActivity
import com.copydeep.deepkey.ui.chrome.SoftUiDialogs
import io.github.wiselyleo.softui.Row
import io.github.wiselyleo.softui.SoftUi

/**
 * Secondary screen presenting DeepKey's open-source license, JNI bridge attribution,
 * statically linked C++ libraries, and bundled language/emoji/kaomoji datasets,
 * with offline full-text license viewing.
 *
 * <p>DeepKey: 本页已切换到 SoftUi（仅 UI 层，业务逻辑不变）。
 */
class LicensesActivity : AppLocaleActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val licenseCache = HashMap<String, String>()
    private var loadRequestSeq = 0L
    private var page: View? = null
    private var backHandle: SoftUi.BackHandle? = null
    private var leaving = false

    private data class LicenseItem(
        val titleRes: Int,
        val badge: String,
        val descRes: Int,
        val assetFileName: String,
    )

    private data class LicenseSection(
        val headerRes: Int,
        val items: List<LicenseItem>,
        val footerRes: Int? = null,
    )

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

    override fun onDestroy() {
        loadRequestSeq++
        mainHandler.removeCallbacksAndMessages(null)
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
        val pageView = SoftUi.scrollingScreen(this, getString(R.string.licenses_title)) {
            goBack()
        }
        page = pageView
        pageView.findViewWithTag<TextView>("softui:title")?.id = R.id.subpage_title
        val content = SoftUi.contentOf(pageView) ?: return
        content.id = R.id.subpage_sections
        populateSections(content)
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

    private fun populateSections(container: LinearLayout) {
        val intro = TextView(this).apply {
            text = getString(R.string.licenses_intro)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, SoftUi.SUB_SIZE)
            setTextColor(SoftUi.TEXT_SECONDARY)
            setLineSpacing(SoftUi.dp(this@LicensesActivity, 3f).toFloat(), 1f)
        }
        SoftUi.stack(container, SoftUi.card(this, intro))

        for (section in SECTIONS) {
            container.addView(SoftUi.group(this, getString(section.headerRes)))
            val rows = section.items.map { item -> createLicenseRow(item) }
            SoftUi.stack(container, SoftUi.card(this, *rows.toTypedArray()))
            section.footerRes?.let { footerRes ->
                val footer = TextView(this).apply {
                    text = getString(footerRes)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, SoftUi.SUB_SIZE)
                    setTextColor(SoftUi.TEXT_SECONDARY)
                    setLineSpacing(SoftUi.dp(this@LicensesActivity, 3f).toFloat(), 1f)
                    val pad = SoftUi.dp(this@LicensesActivity, 4f)
                    setPadding(pad, 0, pad, 0)
                }
                container.addView(
                    footer,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = SoftUi.dp(this@LicensesActivity, 10f) },
                )
            }
        }
    }

    private fun createLicenseRow(item: LicenseItem): Row {
        val badge = TextView(this).apply {
            text = item.badge
            setTextSize(TypedValue.COMPLEX_UNIT_SP, SoftUi.SUB_SIZE - 1f)
            setTextColor(SoftUi.TEXT_SECONDARY)
            background = SoftUi.roundRect(SoftUi.INPUT_FILL, 11f, this@LicensesActivity)
            val hPad = SoftUi.dp(this@LicensesActivity, 8f)
            val vPad = SoftUi.dp(this@LicensesActivity, 3f)
            setPadding(hPad, vPad, hPad, vPad)
        }
        val row = Row(this, getString(item.titleRes), badge, false)
        row.subtitle(getString(item.descRes))
        SoftUi.markPressable(row)
        row.setOnClickListener { openLicenseDialog(item) }
        return row
    }

    private fun openLicenseDialog(item: LicenseItem) {
        val cached = licenseCache[item.assetFileName]
        if (cached != null) {
            showLicenseTextDialog(item, cached)
            return
        }
        val requestSeq = ++loadRequestSeq
        val appAssets = applicationContext.assets
        val fileName = item.assetFileName
        HistorySaveScheduler.execute {
            val text = readBundledLicense(appAssets, fileName)
            mainHandler.post {
                if (requestSeq != loadRequestSeq || !canShowDialog) return@post
                if (text == null) {
                    Toast.makeText(this, R.string.licenses_read_failed, Toast.LENGTH_SHORT).show()
                    return@post
                }
                licenseCache[fileName] = text
                showLicenseTextDialog(item, text)
            }
        }
    }

    private fun showLicenseTextDialog(item: LicenseItem, body: String) {
        showManagedDialog {
            SoftUiDialogs.textViewer(
                context = this,
                title = getString(item.titleRes),
                subtitle = item.badge,
                body = body,
            )
        }
    }

    private fun readBundledLicense(
        assetManager: AssetManager,
        fileName: String,
    ): String? =
        runCatching {
            assetManager.open("licenses/$fileName").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()

    private companion object {
        val SECTIONS = listOf(
            LicenseSection(
                headerRes = R.string.licenses_section_project,
                items = listOf(
                    LicenseItem(
                        titleRes = R.string.license_item_deepkey_title,
                        badge = "GPL-3.0",
                        descRes = R.string.license_item_deepkey_desc,
                        assetFileName = "deepkey-GPL-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_softui_title,
                        badge = "GPL-3.0",
                        descRes = R.string.license_item_softui_desc,
                        assetFileName = "softui-GPL-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_wmkeyboard_title,
                        badge = "MIT",
                        descRes = R.string.license_item_wmkeyboard_desc,
                        assetFileName = "wmkeyboard-MIT.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_androidx_kotlin_title,
                        badge = "Apache-2.0",
                        descRes = R.string.license_item_androidx_kotlin_desc,
                        assetFileName = "apache-2.0.txt",
                    ),
                ),
            ),
            LicenseSection(
                headerRes = R.string.licenses_section_chinese,
                items = listOf(
                    LicenseItem(
                        titleRes = R.string.license_item_rime_ice_title,
                        badge = "GPL-3.0",
                        descRes = R.string.license_item_rime_ice_desc,
                        assetFileName = "rime-ice-GPL-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_librime_title,
                        badge = "BSD-3-Clause",
                        descRes = R.string.license_item_librime_desc,
                        assetFileName = "librime-BSD-3-Clause.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_leveldb_title,
                        badge = "BSD-3-Clause",
                        descRes = R.string.license_item_leveldb_desc,
                        assetFileName = "leveldb-BSD-3-Clause.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_marisa_title,
                        badge = "BSD-2-Clause",
                        descRes = R.string.license_item_marisa_desc,
                        assetFileName = "marisa-trie-BSD-2-Clause.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_opencc_title,
                        badge = "Apache-2.0",
                        descRes = R.string.license_item_opencc_desc,
                        assetFileName = "opencc-Apache-2.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_yaml_title,
                        badge = "MIT",
                        descRes = R.string.license_item_yaml_desc,
                        assetFileName = "yaml-cpp-MIT.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_boost_title,
                        badge = "BSL-1.0",
                        descRes = R.string.license_item_boost_desc,
                        assetFileName = "boost-BSL-1.0.txt",
                    ),
                ),
            ),
            LicenseSection(
                headerRes = R.string.licenses_section_datasets,
                items = listOf(
                    LicenseItem(
                        titleRes = R.string.license_item_zh_predict_title,
                        badge = "GPL-3.0",
                        descRes = R.string.license_item_zh_predict_desc,
                        assetFileName = "rime-predict-zh-GPL-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_tatoeba_title,
                        badge = "CC BY 2.0",
                        descRes = R.string.license_item_tatoeba_desc,
                        assetFileName = "tatoeba-CC-BY-2.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_aosp_latinime_title,
                        badge = "Apache-2.0",
                        descRes = R.string.license_item_aosp_latinime_desc,
                        assetFileName = "apache-2.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_ngram_title,
                        badge = "CC BY 3.0",
                        descRes = R.string.license_item_ngram_desc,
                        assetFileName = "english-ngram-CC-BY-3.0.txt",
                    ),
                    LicenseItem(
                        titleRes = R.string.license_item_unicode_title,
                        badge = "Unicode",
                        descRes = R.string.license_item_unicode_desc,
                        assetFileName = "unicode-data-license.txt",
                    ),
                ),
                footerRes = R.string.licenses_footer_assets,
            ),
        )
    }
}
