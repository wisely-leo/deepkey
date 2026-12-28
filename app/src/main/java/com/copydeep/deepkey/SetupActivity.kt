package com.copydeep.deepkey

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.ime.UserDataManager
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.keyboard.style.ChineseLayout
import com.copydeep.deepkey.ui.chrome.AppLanguageDialog
import com.copydeep.deepkey.ui.chrome.AppLanguageManager
import com.copydeep.deepkey.ui.chrome.AppLocaleActivity
import com.copydeep.deepkey.ui.chrome.AuthorInfoDialog
import com.copydeep.deepkey.ui.chrome.IosScreenChrome
import com.copydeep.deepkey.ui.chrome.KeyboardLanguagesDialog
import com.copydeep.deepkey.ui.chrome.SoftUiDialogs
import com.copydeep.deepkey.ui.chrome.WallpaperDialog
import com.copydeep.deepkey.ui.chrome.Wallpapers
import com.copydeep.deepkey.update.UpdateChecker
import io.github.wiselyleo.softui.BackdropView
import io.github.wiselyleo.softui.Card
import io.github.wiselyleo.softui.Row
import io.github.wiselyleo.softui.SoftUi
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Primary DeepKey launch and setup screen: displays app info, enablement entry,
 * General group (App Language, Keyboards, Keyboard Settings, Local Data), and
 * About group (Author Info, Update Check, Open Source Licenses).
 *
 * <p>DeepKey: 本页 UI 已切换到 vendored SoftUi（仅 UI 层，不含 SoftUi 的 settings 业务层）。
 * 业务行为与旧版保持一致：摘要徽标在 onResume / 回到前台时刷新，更新检查仍走
 * [UpdateChecker]，各入口仍跳转到原有页面 / 弹层。
 */
class SetupActivity : AppLocaleActivity() {

    private lateinit var settingsStore: KeyboardSettingsStore
    private lateinit var keyboardsSummary: TextView
    private lateinit var keyboardSettingsSummary: TextView
    private lateinit var personalDataSummary: TextView
    private lateinit var appLanguageSummary: TextView
    private lateinit var wallpaperSummary: TextView
    private lateinit var updateCheckValue: TextView
    private lateinit var releaseNotesValue: TextView
    private lateinit var page: View
    private var wallpaper: Bitmap? = null
    /** 就地重建时的旧页面截图：盖在新页面上淡出，避免直接换页闪烁。 */
    private var fadeSnapshot: Bitmap? = null
    /** 就地重建后要恢复的滚动位置。 */
    private var restoreScrollY = -1
    @Volatile
    private var updateCheckInFlight = false
    @Volatile
    private var releaseNotesInFlight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        settingsStore = KeyboardSettingsStore(this)
        // Extract the prebuilt Chinese data while the user is enabling the
        // keyboard (when Chinese is enabled), so the first Chinese switch is immediate.
        if (settingsStore.load().chineseEnabled) {
            RimeAssets.ensure(
                applicationContext,
                onReady = {},
                onError = { error -> Log.w(TAG, "prebuilt rime unavailable: $error") },
            )
        }

        // SoftUi 是进程级静态 token：每次进入页面都要重新初始化（深浅色跟随系统）。
        SoftUi.initTheme(this)
        SoftUi.setDialogLabels(
            getString(R.string.dialog_ok),
            getString(R.string.data_dialog_cancel),
            getString(R.string.data_dialog_close),
        )
        window?.setBackgroundDrawable(ColorDrawable(SoftUi.CANVAS))
        SoftUi.edgeToEdge(this)

        // 壁纸在后台线程解码：首帧先用无壁纸页面呈现，解码完成后再就地带交叉淡出重建。
        Wallpapers.preload(this) { hasWallpaper -> onWallpaperLoaded(hasWallpaper) }
        buildPage()
    }

    override fun onDestroy() {
        super.onDestroy()
        // 首页真正退出（非配置变更 / 换语言重建）后释放壁纸：静态 Backdrop 源与缓存大图
        // 指向同一张位图，不清理就会一直跟着输入法同进程常驻。
        if (isFinishing) {
            SoftUi.clearBackdrop()
            Wallpapers.release()
        }
    }

    /** 壁纸后台解码完成：与当前页面是否已经有壁纸比较，不一致才重建。 */
    private fun onWallpaperLoaded(hasWallpaper: Boolean) {
        if (isDestroyed || isFinishing) return
        if (!::page.isInitialized) return
        if (hasWallpaper == (wallpaper != null)) return
        rebuildPage()
    }

    override fun onResume() {
        super.onResume()
        if (isRecreatingForLocale) return
        refreshManageSummaries()
        // 登记首页为底层页面：二级页面滑入/滑出/预测返回时作为毛玻璃采样源并压暗（同时复位）。
        SoftUi.setUnderlay(page)
        anchorBackdrop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isRecreatingForLocale && ::personalDataSummary.isInitialized) {
            refreshSettingsAndLanguageBadges()
        }
    }

    // ------------------------------------------------------------------
    // 页面构建（SoftUi）
    // ------------------------------------------------------------------
    private fun buildPage() {
        // 壁纸仅作用于主页（SetupActivity）的页面壳；未设置壁纸时保持无底图的纯色画布。
        val wall = Wallpapers.current(this)
        wallpaper = wall
        page = if (wall != null) {
            SoftUi.scrollingScreen(this, getString(R.string.app_name), wall)
        } else {
            // 未设置壁纸：清掉可能残留的全局壁纸源，保持原纯色画布。
            SoftUi.clearBackdrop()
            SoftUi.scrollingScreen(this, getString(R.string.app_name))
        }
        val content = SoftUi.contentOf(page) ?: return

        // 顶栏标题替换为品牌字标（D 图标 + "eepKey"），保留 DeepKey 的首页标识。
        installBrandWordmark()

        // ---------- 介绍 / 版本 / 许可 ----------
        val intro = softText(
            getString(R.string.app_intro),
            SoftUi.SUB_SIZE,
            SoftUi.TEXT_SECONDARY,
        )
        intro.setLineSpacing(SoftUi.dp(this, 3f).toFloat(), 1f)
        SoftUi.stack(
            content,
            SoftUi.card(
                this,
                intro,
                Row(
                    this,
                    getString(R.string.about_version_label),
                    valueText(
                        getString(
                            R.string.app_version_badge,
                            IosScreenChrome.appVersionName(this),
                        ),
                    ).apply { id = R.id.about_version_value },
                    false,
                ),
                Row(
                    this,
                    getString(R.string.about_license_label),
                    valueText(getString(R.string.about_license_value)),
                    false,
                ),
            ),
        )

        // ---------- 主操作：启用键盘 ----------
        val enableKeyboard = SoftUi.button(this, getString(R.string.enable_keyboard)) {
            openSystemSettingsSafely()
        }
        enableKeyboard.id = R.id.enable_keyboard
        val enableLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        enableLp.topMargin = SoftUi.dp(this, 12f)
        content.addView(enableKeyboard, enableLp)

        // ---------- 管理 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_manage)))

        appLanguageSummary = valueText().apply { id = R.id.app_language_value }
        val languageRow = SoftUi.actionArrow(
            this,
            getString(R.string.app_language_title),
            appLanguageSummary,
        ) {
            showManagedDialog {
                AppLanguageDialog.show(this) {
                    if (!isDestroyed && !isFinishing) {
                        refreshSettingsAndLanguageBadges()
                    }
                }
            }
        }.apply { id = R.id.open_app_language }

        keyboardsSummary = valueText().apply { id = R.id.keyboards_summary }
        val keyboardsRow = SoftUi.actionArrow(
            this,
            getString(R.string.keyboards_setting_title),
            keyboardsSummary,
        ) {
            showManagedDialog {
                KeyboardLanguagesDialog.show(this, settingsStore) {
                    if (settingsStore.load().chineseEnabled) {
                        RimeAssets.ensure(
                            applicationContext,
                            onReady = {},
                            onError = { error -> Log.w(TAG, "prebuilt rime unavailable: $error") },
                        )
                    }
                    if (!isDestroyed && !isFinishing) {
                        refreshSettingsAndLanguageBadges()
                    }
                }
            }
        }.apply { id = R.id.open_keyboards }

        keyboardSettingsSummary = valueText().apply { id = R.id.keyboard_settings_summary }
        val keyboardSettingsRow = SoftUi.actionArrow(
            this,
            getString(R.string.keyboard_settings_title),
            keyboardSettingsSummary,
        ) {
            startActivity(Intent(this, KeyboardSettingsActivity::class.java))
        }.apply { id = R.id.open_keyboard_settings }

        personalDataSummary = valueText().apply { id = R.id.personal_data_summary }
        val personalDataRow = SoftUi.actionArrow(
            this,
            getString(R.string.personal_data_title),
            personalDataSummary,
        ) {
            startActivity(Intent(this, PersonalDataActivity::class.java))
        }.apply { id = R.id.open_personal_data }

        SoftUi.stack(
            content,
            SoftUi.card(
                this,
                languageRow,
                keyboardsRow,
                keyboardSettingsRow,
                personalDataRow,
            ),
        )

        // ---------- 外观 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_appearance)))

        wallpaperSummary = valueText().apply { id = R.id.wallpaper_summary }
        val wallpaperRow = SoftUi.actionArrow(
            this,
            getString(R.string.wallpaper_title),
            wallpaperSummary,
        ) {
            showManagedDialog {
                WallpaperDialog.show(
                    activity = this,
                    onPick = { pickWallpaper() },
                    onRemove = { removeWallpaper() },
                )
            }
        }.apply { id = R.id.open_wallpaper }

        SoftUi.stack(content, SoftUi.card(this, wallpaperRow))

        // ---------- 关于 ----------
        content.addView(SoftUi.group(this, getString(R.string.settings_section_about)))

        val authorRow = SoftUi.actionArrow(
            this,
            getString(R.string.author_info_title),
            null,
        ) {
            showManagedDialog {
                AuthorInfoDialog.show(this)
            }
        }.apply { id = R.id.author_info }

        releaseNotesValue = valueText().apply { id = R.id.current_release_notes_value }
        val releaseNotesRow = SoftUi.actionArrow(
            this,
            getString(R.string.update_notes_current_title),
            releaseNotesValue,
        ) {
            showCurrentVersionNotes()
        }.apply { id = R.id.current_release_notes_row }

        updateCheckValue = valueText().apply { id = R.id.update_check_value }
        val updateRow = SoftUi.actionArrow(
            this,
            getString(R.string.update_check_title),
            updateCheckValue,
        ) {
            checkForUpdates()
        }.apply { id = R.id.check_update_row }

        val creditsRow = SoftUi.actionArrow(
            this,
            getString(R.string.licenses_title),
            null,
        ) {
            startActivity(Intent(this, LicensesActivity::class.java))
        }.apply { id = R.id.open_source_credits }

        SoftUi.stack(
            content,
            SoftUi.card(this, authorRow, releaseNotesRow, updateRow, creditsRow),
        )

        // 三键导航底部占位（SoftUi 页面壳只处理状态栏 / IME）。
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

        // 启用壁纸后，卡片改用 SoftUi 毛玻璃样式（与 SoftUi demo 设置页做法一致）。
        if (wall != null) {
            applyCardGlass(content)
        }

        setContentView(page)
        SoftUi.setUnderlay(page)
        alignBrandWordmark()
        refreshManageSummaries()
        anchorBackdrop()
        if (wall != null) {
            // 毛玻璃要读壁纸锚点，等布局完成后再触发一次重绘。
            page.post { SoftUi.refreshGlass() }
        }
        val scrollTarget = restoreScrollY
        restoreScrollY = -1
        if (scrollTarget > 0) {
            page.post { SoftUi.scrollToY(page, scrollTarget) }
        }
        fadeSnapshot?.let { snapshot ->
            fadeSnapshot = null
            crossFade(snapshot)
        }
    }

    /**
     * 有壁纸时把首页卡片切换为 SoftUi 毛玻璃：移除卡片原有的不透明底色，
     * 在背景层插入 StaticGlass（模糊半径 / 染色复用 SoftUi 全局参数，
     * 与 SoftUi demo 设置页的做法一致）。需在 setContentView 之后调用
     * SoftUi.refreshGlass() 触发一次绘制。
     */
    private fun applyCardGlass(content: ViewGroup) {
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            if (child is Card) {
                child.enableGlass(SoftUi.HEADER_BLUR, SoftUi.GLASS_TINT)
            }
        }
    }

    /**
     * 就地重建首页（不改壁纸 / 清除壁纸后调用）：先截旧页面截图，
     * 重建后盖在新页面上淡出（380ms），不销毁窗口、不闪烁。
     */
    private fun rebuildPage() {
        fadeSnapshot = snapshotView(page)
        restoreScrollY = SoftUi.scrollY(page)
        buildPage()
    }

    /** 把页面画到 Bitmap（就地重建交叉淡出用）；失败返回 null。 */
    private fun snapshotView(view: View): Bitmap? {
        try {
            if (view.width <= 0 || view.height <= 0) return null
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
            return bmp
        } catch (_: Throwable) {
            return null
        }
    }

    /** 旧页面截图盖在新页面上淡出（SoftUi demo 同款就地重建交叉淡入）。 */
    private fun crossFade(snapshot: Bitmap) {
        if (snapshot.isRecycled) return
        val shell = page as? ViewGroup ?: return
        val mask = ImageView(this).apply {
            setImageBitmap(snapshot)
            scaleType = ImageView.ScaleType.FIT_XY
            alpha = 1f
        }
        shell.addView(
            mask,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        mask.animate()
            .alpha(0f)
            .setDuration(380L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                shell.removeView(mask)
                mask.setImageBitmap(null)
                // 整屏截图为 ARGB_8888（1080×2400 约 10MB）：淡出结束后立刻回收，
                // 不要等 GC 才释放这次就地重建的临时大图。
                if (!snapshot.isRecycled) snapshot.recycle()
            }
            .start()
    }

    /** 把壁纸重新锚定到首页的 BackdropView（避免锚点指向已经脱离窗口的旧页面）。 */
    private fun anchorBackdrop() {
        val wall = wallpaper ?: return
        val shell = page as? ViewGroup ?: return
        for (i in 0 until shell.childCount) {
            val child = shell.getChildAt(i)
            if (child is BackdropView) {
                child.setBitmap(wall)
                return
            }
        }
    }

    private fun pickWallpaper() {
        try {
            startActivityForResult(Wallpapers.pickIntent(), REQ_PICK_WALLPAPER)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no gallery app available for wallpaper picker", e)
            Toast.makeText(this, R.string.wallpaper_no_gallery, Toast.LENGTH_SHORT).show()
        }
    }

    private fun removeWallpaper() {
        if (!Wallpapers.has(this)) {
            Toast.makeText(this, R.string.wallpaper_already_default, Toast.LENGTH_SHORT).show()
            return
        }
        Wallpapers.clear(this)
        Toast.makeText(this, R.string.wallpaper_reset_applied, Toast.LENGTH_SHORT).show()
        rebuildPage()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK_WALLPAPER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        // 解码 / 压缩在 Wallpapers 的后台线程完成，结果回调回主线程再更新界面。
        Wallpapers.importUri(this, uri) { result ->
            if (isDestroyed || isFinishing) return@importUri
            when (result) {
                Wallpapers.ImportResult.OK -> {
                    Toast.makeText(this, R.string.wallpaper_import_applied, Toast.LENGTH_SHORT)
                        .show()
                    rebuildPage()
                }
                Wallpapers.ImportResult.TOO_LARGE ->
                    Toast.makeText(this, R.string.wallpaper_too_large, Toast.LENGTH_SHORT).show()
                Wallpapers.ImportResult.DECODE_FAILED ->
                    Toast.makeText(this, R.string.wallpaper_decode_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * 把品牌字标（D 图标 + "eepKey"）放进 SoftUi 顶栏标题位，替换默认的纯文字标题，
     * 视觉上仍是一行「DeepKey」标识，只是保留原来的光学校准。
     */
    private fun installBrandWordmark() {
        val headerTitle = page.findViewWithTag<TextView>("softui:title") ?: return
        val headerInner = headerTitle.parent as? FrameLayout ?: return
        headerTitle.visibility = View.GONE

        val wordmark = LinearLayout(this).apply {
            id = R.id.brand_wordmark
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = true
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            contentDescription = getString(R.string.app_name)
            val padH = SoftUi.dp(this@SetupActivity, 4f)
            setPadding(padH, 0, padH, 0)
        }

        val mark = ImageView(this).apply {
            id = R.id.brand_d_mark
            setImageResource(R.drawable.ic_brand_d)
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(
                SoftUi.dp(this@SetupActivity, 23f),
                SoftUi.dp(this@SetupActivity, 24f),
            ).apply {
                rightMargin = SoftUi.dp(this@SetupActivity, 1.5f)
            }
        }

        val tail = TextView(this).apply {
            id = R.id.brand_wordmark_tail
            text = BRAND_WORDMARK_TAIL
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            setTextColor(SoftUi.TEXT_PRIMARY)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = -0.02f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }

        wordmark.addView(mark)
        wordmark.addView(tail)

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START,
        )
        lp.leftMargin = SoftUi.dp(this, SoftUi.SIDE + 4f)
        lp.bottomMargin = SoftUi.dp(this, 10f)
        headerInner.addView(wordmark, lp)
    }

    // ------------------------------------------------------------------
    // 摘要刷新
    // ------------------------------------------------------------------
    private fun refreshManageSummaries() {
        refreshSettingsAndLanguageBadges()
        UserDataManager.inspectAsync(this) { summary ->
            if (isDestroyed || isFinishing) return@inspectAsync
            personalDataSummary.setText(
                if (summary.hasAnyData) {
                    R.string.personal_data_recorded_badge
                } else {
                    R.string.data_empty_badge
                },
            )
        }
    }

    private fun refreshSettingsAndLanguageBadges() {
        val settings = settingsStore.load()
        val layouts = settings.chineseLayouts
        val hasQwerty = ChineseLayout.QWERTY in layouts
        val hasT9 = ChineseLayout.T9 in layouts
        keyboardsSummary.setText(
            when {
                hasQwerty && hasT9 -> R.string.keyboards_badge_all
                hasQwerty -> R.string.keyboards_badge_qwerty
                hasT9 -> R.string.keyboards_badge_t9
                else -> R.string.keyboards_badge_en
            },
        )

        keyboardSettingsSummary.setText(
            if (IosScreenChrome.hasCustomizedKeyboardSettings(this, settings)) {
                R.string.keyboard_settings_custom_badge
            } else {
                R.string.keyboard_settings_default_badge
            },
        )

        val selectedLanguage = AppLanguageManager.getSelected(this)
        appLanguageSummary.setText(selectedLanguage.badgeRes)

        wallpaperSummary.setText(
            if (Wallpapers.has(this)) {
                R.string.wallpaper_badge_custom
            } else {
                R.string.wallpaper_badge_default
            },
        )
    }

    private fun checkForUpdates() {
        if (updateCheckInFlight) return
        updateCheckInFlight = true
        updateCheckValue.setText(R.string.update_check_checking)
        // 复用一条常驻守护线程：检查是网络请求，没必要每次新建裸线程（默认 1MB 栈）。
        updateCheckExecutor.execute {
            val release = try {
                UpdateChecker.fetchLatestRelease()
            } catch (_: Throwable) {
                null
            } finally {
                // Released on the worker so a failed or killed UI callback can
                // never leave the check permanently locked out.
                updateCheckInFlight = false
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                updateCheckValue.text = ""
                showUpdateResult(release)
            }
        }
    }

    private fun showUpdateResult(release: UpdateChecker.Release?) {
        if (release == null) {
            Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val currentLabel = IosScreenChrome.appVersionName(this)
        val currentParts = UpdateChecker.parseVersion(currentLabel)
        if (currentParts == null) {
            // An unparseable local version must not be reported as outdated.
            Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_SHORT).show()
            return
        }
        if (!UpdateChecker.isNewer(release.versionParts, currentParts)) {
            Toast.makeText(this, getString(R.string.update_check_latest, currentLabel), Toast.LENGTH_SHORT).show()
            return
        }
        val notes = release.notes.ifBlank { getString(R.string.update_check_no_notes) }
        showManagedDialog {
            SoftUiDialogs.markdownViewer(
                context = this,
                title = getString(R.string.update_check_available_title, release.versionLabel),
                subtitle = getString(R.string.update_check_current_version, currentLabel),
                markdown = notes,
                actionRes = R.string.update_check_download,
                onAction = { openReleasePage(release.htmlUrl) },
            )
        }
    }

    /** 查看当前版本更新内容：与检查更新同源，从 GitHub Releases 实时获取当前版本发布说明。 */
    private fun showCurrentVersionNotes() {
        if (releaseNotesInFlight) return
        releaseNotesInFlight = true
        releaseNotesValue.setText(R.string.update_notes_loading)
        val currentLabel = IosScreenChrome.appVersionName(this)
        // 与检查更新共用常驻守护线程，网络请求不阻塞主线程。
        updateCheckExecutor.execute {
            val markdown = try {
                UpdateChecker.fetchReleaseNotes(currentLabel)
            } catch (_: Throwable) {
                null
            } finally {
                releaseNotesInFlight = false
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                releaseNotesValue.text = ""
                showCurrentVersionNotesResult(currentLabel, markdown)
            }
        }
    }

    private fun showCurrentVersionNotesResult(currentLabel: String, markdown: String?) {
        if (markdown.isNullOrBlank()) {
            Toast.makeText(this, R.string.update_notes_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        showManagedDialog {
            SoftUiDialogs.markdownViewer(
                context = this,
                title = getString(R.string.update_notes_current_title),
                subtitle = getString(R.string.update_check_current_version, currentLabel),
                markdown = markdown,
            )
        }
    }

    private fun openReleasePage(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no browser available for $url", e)
            Toast.makeText(this, R.string.update_check_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Scales the icon-derived "D" vector mark to match the optical cap height
     * of "eepKey" and aligns the D-arc bottom to the text baseline across font scales.
     */
    private fun alignBrandWordmark() {
        val tail = findViewById<TextView>(R.id.brand_wordmark_tail) ?: return
        val mark = findViewById<ImageView>(R.id.brand_d_mark) ?: return
        val bounds = Rect()
        tail.paint.getTextBounds("K", 0, 1, bounds)
        val capHeightPx = (-bounds.top).toFloat()
        if (capHeightPx <= 0f) return

        val arcHeightPx = capHeightPx * BRAND_D_OPTICAL_SCALE
        val iconHeightPx = (arcHeightPx * (BRAND_D_VIEWPORT_H / BRAND_D_ARC_H)).roundToInt()
        val iconWidthPx = (iconHeightPx * (BRAND_D_VIEWPORT_W / BRAND_D_VIEWPORT_H)).roundToInt()
        mark.layoutParams = mark.layoutParams.apply {
            width = iconWidthPx
            height = iconHeightPx
        }
        mark.baseline = (iconHeightPx * (BRAND_D_ARC_BOTTOM / BRAND_D_VIEWPORT_H)).roundToInt()
    }

    private fun openSystemSettingsSafely() {
        val actions = arrayOf(
            Settings.ACTION_INPUT_METHOD_SETTINGS,
            Settings.ACTION_SETTINGS,
        )
        for (action in actions) {
            try {
                startActivity(Intent(action))
                return
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "settings activity unavailable for $action", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "settings activity denied for $action", e)
            }
        }
    }

    // ------------------------------------------------------------------
    // 小工具
    // ------------------------------------------------------------------
    private fun softText(text: CharSequence, sizeSp: Float, color: Int): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
        }

    /** SoftUi 行右侧的值文案（与 SoftUi.info 的 value 同样式：SUB_SIZE + TEXT_SECONDARY）。 */
    private fun valueText(initial: CharSequence = ""): TextView =
        softText(initial, SoftUi.SUB_SIZE, SoftUi.TEXT_SECONDARY)

    private companion object {
        const val TAG = "SetupActivity"
        const val REQ_PICK_WALLPAPER = 42
        const val BRAND_WORDMARK_TAIL = "eepKey"
        const val BRAND_D_VIEWPORT_W = 27f
        const val BRAND_D_VIEWPORT_H = 28f
        const val BRAND_D_ARC_H = 26.6f
        const val BRAND_D_ARC_BOTTOM = 27.3f
        const val BRAND_D_OPTICAL_SCALE = 1.04f
        /** 更新检查的常驻守护线程（进程内一条，避免每次检查新建线程）。 */
        val updateCheckExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "deepkey-update-check").apply { isDaemon = true }
        }
    }
}