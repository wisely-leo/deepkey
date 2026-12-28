package com.copydeep.deepkey

import android.app.LocaleManager
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.LocaleList
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.KeyboardSettingsStore
import com.copydeep.deepkey.ime.UserDataSummary
import com.copydeep.deepkey.core.model.ClipboardEntry
import com.copydeep.deepkey.ime.prediction.EnglishHistorySnapshot
import com.copydeep.deepkey.ui.chrome.AppLanguage
import com.copydeep.deepkey.ui.chrome.AppLanguageDialog
import com.copydeep.deepkey.ui.chrome.AppLanguageManager
import com.copydeep.deepkey.ui.chrome.AuthorInfoDialog
import com.copydeep.deepkey.ui.chrome.IosScreenChrome
import com.copydeep.deepkey.ui.chrome.SoftUiDialogs
import com.copydeep.deepkey.ui.chrome.KeyboardLanguagesDialog
import com.copydeep.deepkey.ui.chrome.Wallpapers
import com.copydeep.deepkey.ui.data.PersonalDataDetailDialog
import com.copydeep.deepkey.ui.data.PersonalDataFormatter
import io.github.wiselyleo.softui.Card
import io.github.wiselyleo.softui.Slider
import io.github.wiselyleo.softui.StaticGlass
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies [SetupActivity] and all secondary screens ([LicensesActivity],
 * [KeyboardSettingsActivity], [PersonalDataActivity]) plus [AuthorInfoDialog],
 * [PersonalDataDetailDialog], and license viewer cards on a real Android window.
 */
@RunWith(AndroidJUnit4::class)
class SetupUiScreensTest {

    @Test
    fun setupActivityRetainsCoreEntriesAndNavigationTargets() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val store = KeyboardSettingsStore(appContext)
        val snapshot = store.load()

        try {
            ActivityScenario.launch(SetupActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val wordmark = activity.findViewById<View>(R.id.brand_wordmark)
                    assertEquals(activity.getString(R.string.app_name), wordmark.contentDescription.toString())
                    assertNotNull(activity.findViewById<View>(R.id.brand_d_mark))
                    assertEquals(
                        "eepKey",
                        activity.findViewById<TextView>(R.id.brand_wordmark_tail).text.toString(),
                    )
                    val aboutVersion = activity.findViewById<TextView>(R.id.about_version_value)
                    assertEquals(
                        "v${IosScreenChrome.appVersionName(activity)}",
                        aboutVersion.text.toString(),
                    )

                    assertNotNull(activity.findViewById<View>(R.id.author_info))
                    assertNotNull(activity.findViewById<View>(R.id.open_source_credits))
                    assertNotNull(activity.findViewById<View>(R.id.enable_keyboard))
                    assertNotNull(activity.findViewById<View>(R.id.open_wallpaper))
                    val wallpaperSummary = activity.findViewById<TextView>(R.id.wallpaper_summary)
                    assertNotNull(wallpaperSummary)
                    assertTrue(
                        wallpaperSummary.text.toString() in setOf(
                            activity.getString(R.string.wallpaper_badge_default),
                            activity.getString(R.string.wallpaper_badge_custom),
                        ),
                    )
                    val keyboardsRow = activity.findViewById<View>(R.id.open_keyboards)
                    val keyboardRow = activity.findViewById<View>(R.id.open_keyboard_settings)
                    val languageRow = activity.findViewById<View>(R.id.open_app_language)
                    val dataRow = activity.findViewById<View>(R.id.open_personal_data)
                    assertNotNull(keyboardsRow)
                    assertNotNull(keyboardRow)
                    assertNotNull(languageRow)
                    assertNotNull(dataRow)
                    assertNotNull(activity.findViewById<TextView>(R.id.keyboards_summary))
                    assertNotNull(activity.findViewById<TextView>(R.id.keyboard_settings_summary))
                    assertNotNull(activity.findViewById<TextView>(R.id.personal_data_summary))
                    assertNotNull(activity.findViewById<TextView>(R.id.app_language_value))

                    val settingsCard = languageRow.parent as ViewGroup
                    assertEquals(settingsCard, keyboardsRow.parent)
                    assertEquals(settingsCard, keyboardRow.parent)
                    assertEquals(settingsCard, dataRow.parent)
                    assertTrue(settingsCard.indexOfChild(languageRow) < settingsCard.indexOfChild(keyboardsRow))
                    assertTrue(settingsCard.indexOfChild(keyboardsRow) < settingsCard.indexOfChild(keyboardRow))
                    assertTrue(settingsCard.indexOfChild(keyboardRow) < settingsCard.indexOfChild(dataRow))

                    val authorRow = activity.findViewById<View>(R.id.author_info)
                    val creditsRow = activity.findViewById<View>(R.id.open_source_credits)
                    val aboutCard = authorRow.parent as ViewGroup
                    assertEquals(aboutCard, creditsRow.parent)
                    assertTrue(aboutCard.indexOfChild(authorRow) < aboutCard.indexOfChild(creditsRow))
                    assertNotEquals(settingsCard, aboutCard)

                    val keyboardsDialog = KeyboardLanguagesDialog.show(activity, store) {}
                    try {
                        val options = keyboardsDialog.findViewById<ViewGroup>(R.id.option_sheet_options_container)
                        // 2 section headers + 3 option rows (English QWERTY, Chinese QWERTY, Chinese T9).
                        assertEquals(5, options.childCount)
                    } finally {
                        keyboardsDialog.dismiss()
                    }

                    val languageDialog = AppLanguageDialog.show(activity)
                    try {
                        val options = languageDialog.findViewById<ViewGroup>(R.id.option_sheet_options_container)
                        assertEquals(3, options.childCount)
                    } finally {
                        languageDialog.dismiss()
                    }

                    store.saveKeyFontScale(1.10f)
                }
                scenario.moveToState(Lifecycle.State.STARTED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                scenario.onActivity { activity ->
                    val summary = activity.findViewById<TextView>(R.id.keyboard_settings_summary)
                    assertEquals(
                        activity.getString(R.string.keyboard_settings_custom_badge),
                        summary.text.toString(),
                    )
                }
            }
        } finally {
            restoreKeyboardSettings(store, snapshot)
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    @Test
    fun authorInfoDialogDisplaysDetailsAndCopiesOnLongPress() {
        ActivityScenario.launch(SetupActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val dialog = AuthorInfoDialog.show(activity)
                try {
                    assertEquals(
                        activity.getString(R.string.author_info_title),
                        dialog.findViewById<TextView>(R.id.sheet_dialog_title).text.toString(),
                    )
                    assertEquals(
                        activity.getString(R.string.author_info_name_value),
                        dialog.findViewById<TextView>(R.id.author_value_name).text.toString(),
                    )
                    assertEquals(
                        activity.getString(R.string.author_info_email_value),
                        dialog.findViewById<TextView>(R.id.author_value_email).text.toString(),
                    )
                    assertEquals(
                        activity.getString(R.string.author_info_github_value),
                        dialog.findViewById<TextView>(R.id.author_value_github).text.toString(),
                    )
                    assertEquals(
                        activity.getString(R.string.author_info_bilibili_value),
                        dialog.findViewById<TextView>(R.id.author_value_bilibili).text.toString(),
                    )
                    assertEquals(
                        activity.getString(R.string.author_info_note_value),
                        dialog.findViewById<TextView>(R.id.author_value_note).text.toString(),
                    )

                    val githubRow = dialog.findViewById<View>(R.id.author_row_github)
                    assertFalse("display-only row should not be clickable", githubRow.isClickable)
                    assertTrue("row should support long-press copy", githubRow.isLongClickable)
                    assertTrue(githubRow.performLongClick())

                    val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    assertEquals(
                        activity.getString(R.string.author_info_github_value),
                        clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
                    )

                    val emailRow = dialog.findViewById<View>(R.id.author_row_email)
                    assertFalse("display-only row should not be clickable", emailRow.isClickable)
                    assertTrue("row should support long-press copy", emailRow.isLongClickable)
                    assertTrue(emailRow.performLongClick())

                    assertEquals(
                        activity.getString(R.string.author_info_email_value),
                        clipboard.primaryClip?.getItemAt(0)?.text?.toString(),
                    )
                } finally {
                    dialog.dismiss()
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    @Test
    fun licensesActivityListsAllBundledLicensesAndOpensTextViewer() {
        val expectedAssets = listOf(
            "apache-2.0.txt",
            "boost-BSL-1.0.txt",
            "deepkey-GPL-3.0.txt",
            "english-ngram-CC-BY-3.0.txt",
            "leveldb-BSD-3-Clause.txt",
            "librime-BSD-3-Clause.txt",
            "marisa-trie-BSD-2-Clause.txt",
            "opencc-Apache-2.0.txt",
            "rime-ice-GPL-3.0.txt",
            "rime-predict-zh-GPL-3.0.txt",
            "softui-GPL-3.0.txt",
            "tatoeba-CC-BY-2.0.txt",
            "unicode-data-license.txt",
            "wmkeyboard-MIT.txt",
            "yaml-cpp-MIT.txt",
        )

        ActivityScenario.launch(LicensesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val title = activity.findViewById<TextView>(R.id.subpage_title)
                assertEquals(activity.getString(R.string.licenses_title), title.text.toString())

                val sections = activity.findViewById<ViewGroup>(R.id.subpage_sections)
                assertTrue("expected grouped license cards", sections.childCount >= 6)

                for (fileName in expectedAssets) {
                    val content = activity.assets.open("licenses/$fileName")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                    assertTrue("empty license asset $fileName", content.trim().length > 50)
                }

                val dialog = SoftUiDialogs.textViewer(
                    context = activity,
                    title = activity.getString(R.string.license_item_librime_title),
                    subtitle = "BSD-3-Clause · assets/licenses/librime-BSD-3-Clause.txt",
                    body = activity.assets.open("licenses/librime-BSD-3-Clause.txt")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() },
                )
                try {
                    val viewerBody = dialog.findViewById<TextView>(R.id.viewer_body)
                    assertTrue(viewerBody.text.isNotBlank())
                } finally {
                    dialog.dismiss()
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    @Test
    fun keyboardSettingsActivityBindsLivePreviewAndSlidersSafely() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val store = KeyboardSettingsStore(appContext)
        val snapshot = store.load()
        try {
            store.resetKeyboardSettings()
            ActivityScenario.launch(KeyboardSettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val title = activity.window.decorView.findViewWithTag<TextView>("softui:title")
                    assertNotNull(title)
                    assertEquals(
                        activity.getString(R.string.keyboard_settings_title),
                        title.text.toString(),
                    )
                    assertNotNull(activity.findViewById<Slider>(R.id.portrait_key_height_seekbar))
                    assertNotNull(activity.findViewById<Slider>(R.id.bottom_spacing_seekbar))
                    assertNotNull(activity.findViewById<Slider>(R.id.landscape_bottom_spacing_seekbar))
                    val keyScaleReset = activity.findViewById<View>(R.id.key_font_scale_reset)
                    assertFalse(keyScaleReset.isEnabled)
                    val soundRow = activity.findViewById<View>(R.id.setting_key_sound_row)
                    val hapticRow = activity.findViewById<View>(R.id.setting_haptic_feedback_row)
                    val fuzzyPinyinRow = activity.findViewById<View>(R.id.setting_fuzzy_pinyin_row)
                    val pinyinCorrectionRow = activity.findViewById<View>(R.id.setting_pinyin_correction_row)
                    val mixedEnglishRow = activity.findViewById<View>(R.id.setting_mixed_english_row)
                    val resetAllRow = activity.findViewById<View>(R.id.settings_reset_all_row)
                    soundRow.performClick()
                    assertTrue(store.load().keySoundEnabled)
                    assertTrue(resetAllRow.isEnabled)
                    hapticRow.performClick()
                    assertFalse(store.load().hapticFeedbackEnabled)
                    fuzzyPinyinRow.performClick()
                    assertFalse(store.load().fuzzyPinyinEnabled)
                    pinyinCorrectionRow.performClick()
                    assertFalse(store.load().pinyinCorrectionEnabled)
                    mixedEnglishRow.performClick()
                    assertFalse(store.load().mixedEnglishEnabled)
                    // Restore feedback/feature toggles back to default before verifying slider reset clears resetAllRow.
                    soundRow.performClick()
                    hapticRow.performClick()
                    fuzzyPinyinRow.performClick()
                    pinyinCorrectionRow.performClick()
                    mixedEnglishRow.performClick()
                    assertFalse(resetAllRow.isEnabled)
                    store.savePortraitKeyHeightScale(1.10f)
                    store.saveKeyFontScale(1.15f)
                }
                scenario.recreate()
                scenario.onActivity { activity ->
                    val keyHeightBar = activity.findViewById<Slider>(R.id.portrait_key_height_seekbar)
                    val keyHeightReset = activity.findViewById<View>(R.id.portrait_key_height_reset)
                    val keyScaleBar = activity.findViewById<Slider>(R.id.key_font_scale_seekbar)
                    val keyScaleReset = activity.findViewById<View>(R.id.key_font_scale_reset)
                    val resetAllRow = activity.findViewById<View>(R.id.settings_reset_all_row)
                    assertTrue(keyHeightReset.isEnabled)
                    assertEquals(4, keyHeightBar.value.roundToInt())
                    assertTrue(keyScaleReset.isEnabled)
                    assertTrue(resetAllRow.isEnabled)
                    assertEquals(7, keyScaleBar.value.roundToInt())
                    keyHeightReset.performClick()
                    assertFalse(keyHeightReset.isEnabled)
                    assertTrue(resetAllRow.isEnabled)
                    keyScaleReset.performClick()
                    assertFalse(keyScaleReset.isEnabled)
                    assertFalse(resetAllRow.isEnabled)
                }
            }
        } finally {
            restoreKeyboardSettings(store, snapshot)
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }
    @Test
    fun personalDataActivityAndDetailCardsRenderEmptyAndPopulatedStates() {
        val emptySummary = UserDataSummary(
            english = EnglishHistorySnapshot(words = emptyList(), bigrams = emptyList()),
            chineseUserDbBytes = 0L,
            emoji = emptyList(),
            kaomoji = emptyList(),
            clipboard = emptyList(),
        )
        val populatedSummary = UserDataSummary(
            english = EnglishHistorySnapshot(
                words = (1..12).map { idx -> "word$idx" to (20 - idx) },
                bigrams = listOf(
                    Triple("good", "morning", 7),
                    Triple("thank", "you", 5),
                ),
            ),
            chineseUserDbBytes = 98_304L,
            emoji = listOf("😀" to 12, "👍" to 8, "🎉" to 6, "🔥" to 4, "✨" to 3, "❤️" to 2),
            kaomoji = listOf("^_^" to 9, "ʕ •ᴥ•ʔ" to 5, "(=^x^=)" to 2),
            clipboard = listOf(
                ClipboardEntry("Favorite snippet line 1\nline 2", System.currentTimeMillis() - 120_000L, favorite = true),
                ClipboardEntry("Recent copied note", System.currentTimeMillis() - 10_000L, favorite = false),
            ),
        )

        ActivityScenario.launch(PersonalDataActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(
                    activity.getString(R.string.personal_data_title),
                    activity.findViewById<TextView>(R.id.subpage_title).text.toString(),
                )
                assertNotNull(activity.findViewById<View>(R.id.data_english_row))
                assertNotNull(activity.findViewById<View>(R.id.data_chinese_row))
                assertNotNull(activity.findViewById<View>(R.id.data_emoji_row))
                assertNotNull(activity.findViewById<View>(R.id.data_kaomoji_row))
                assertNotNull(activity.findViewById<View>(R.id.data_clipboard_row))

                val dialogs = listOf(
                    PersonalDataDetailDialog.showEnglish(activity, emptySummary) {},
                    PersonalDataDetailDialog.showChinese(activity, emptySummary) {},
                    PersonalDataDetailDialog.showEmoji(activity, emptySummary) {},
                    PersonalDataDetailDialog.showKaomoji(activity, emptySummary) {},
                    PersonalDataDetailDialog.showClipboard(activity, emptySummary) {},
                    PersonalDataDetailDialog.showEnglish(activity, populatedSummary) {},
                    PersonalDataDetailDialog.showChinese(activity, populatedSummary) {},
                    PersonalDataDetailDialog.showEmoji(activity, populatedSummary) {},
                    PersonalDataDetailDialog.showKaomoji(activity, populatedSummary) {},
                    PersonalDataDetailDialog.showClipboard(activity, populatedSummary) {},
                )
                try {
                    val populatedDialogs = dialogs.drop(5)
                    for ((index, dialog) in populatedDialogs.withIndex()) {
                        val clearButton = dialog.findViewById<View>(R.id.detail_clear_button)
                        val body = dialog.findViewById<ViewGroup>(R.id.detail_body)
                        assertNotNull("clear action present for card #$index", clearButton)
                        assertTrue("body children present for card #$index", body.childCount > 0)

                        val root = dialog.overlayView
                        assertNotNull(root)
                        root!!.measure(
                            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.AT_MOST),
                            View.MeasureSpec.makeMeasureSpec(1800, View.MeasureSpec.AT_MOST),
                        )
                        assertTrue("measured width > 0 for card #$index", root.measuredWidth > 0)
                        assertTrue("measured height > 0 for card #$index", root.measuredHeight > 0)
                    }
                    for (emptyDialog in dialogs.take(5)) {
                        assertNull(
                            "no clear action for empty card",
                            emptyDialog.findViewById<View>(R.id.detail_clear_button),
                        )
                    }

                    var confirmed = false
                    val confirmDialog = SoftUiDialogs.confirm(
                        context = activity,
                        titleRes = R.string.data_clear_all_title,
                        messageRes = R.string.data_clear_all_confirm,
                    ) {
                        confirmed = true
                    }
                    try {
                        confirmDialog.findViewById<View>(R.id.confirm_positive).performClick()
                        assertTrue("confirm callback fired", confirmed)
                    } finally {
                        if (confirmDialog.isShowing) confirmDialog.dismiss()
                    }
                } finally {
                    dialogs.forEach { it.dismiss() }
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    @Test
    fun appPagesProvideDistinctEnglishAndChineseTranslations() {
        val baseContext = InstrumentationRegistry.getInstrumentation().targetContext
        val enContext = baseContext.createConfigurationContext(
            Configuration(baseContext.resources.configuration).apply {
                setLocales(LocaleList(Locale.ENGLISH))
            },
        )
        val zhContext = baseContext.createConfigurationContext(
            Configuration(baseContext.resources.configuration).apply {
                setLocales(LocaleList(Locale.SIMPLIFIED_CHINESE))
            },
        )

        val translatedIds = listOf(
            R.string.app_intro,
            R.string.about_version_label,
            R.string.keyboards_setting_title,
            R.string.author_info_title,
            R.string.author_info_note_value,
            R.string.licenses_title,
            R.string.keyboard_settings_title,
            R.string.personal_data_title,
            R.string.app_language_title,
            R.string.license_item_deepkey_desc,
            R.string.data_chinese_safe_note,
            R.string.wallpaper_title,
            R.string.wallpaper_dialog_subtitle,
        )
        for (resId in translatedIds) {
            val enText = enContext.getString(resId)
            val zhText = zhContext.getString(resId)
            assertTrue("blank EN string for $resId", enText.isNotBlank())
            assertTrue("blank ZH string for $resId", zhText.isNotBlank())
            assertNotEquals("expected distinct EN and ZH translations for $resId", zhText, enText)
        }

        // Verify pluralization grammar in English for count == 1 vs count == 2
        assertEquals("1 clip", enContext.resources.getQuantityString(R.plurals.data_clipboard_summary, 1, 1))
        assertEquals("2 clips", enContext.resources.getQuantityString(R.plurals.data_clipboard_summary, 2, 2))
        assertEquals("1 char", enContext.resources.getQuantityString(R.plurals.data_clipboard_char_count, 1, 1))
        assertEquals("5 chars", enContext.resources.getQuantityString(R.plurals.data_clipboard_char_count, 5, 5))

        // Verify independent clip/favorite pluralization (e.g. "5 clips (1 favorite)", not "1 favorites")
        val fiveClipsOneFav = listOf(
            ClipboardEntry("fav", 1L, favorite = true),
            ClipboardEntry("r1", 2L, favorite = false),
            ClipboardEntry("r2", 3L, favorite = false),
            ClipboardEntry("r3", 4L, favorite = false),
            ClipboardEntry("r4", 5L, favorite = false),
        )
        assertEquals("5 clips (1 favorite)", PersonalDataFormatter.clipboardSummary(enContext, fiveClipsOneFav))
        assertEquals("5 clips (1 favorite)", PersonalDataFormatter.clipboardDetailSubtitle(enContext, fiveClipsOneFav))
        assertEquals("5 条（1 收藏）", PersonalDataFormatter.clipboardSummary(zhContext, fiveClipsOneFav))
        assertEquals("5 条记录（1 收藏）", PersonalDataFormatter.clipboardDetailSubtitle(zhContext, fiveClipsOneFav))

        val twoClipsTwoFavs = listOf(
            ClipboardEntry("f1", 1L, favorite = true),
            ClipboardEntry("f2", 2L, favorite = true),
        )
        assertEquals("2 clips (2 favorites)", PersonalDataFormatter.clipboardSummary(enContext, twoClipsTwoFavs))
        val oneClipOneFav = listOf(ClipboardEntry("f1", 1L, favorite = true))
        assertEquals("1 clip (1 favorite)", PersonalDataFormatter.clipboardSummary(enContext, oneClipOneFav))
    }

    @Test
    fun appLanguageSwitchUpdatesSetupActivityStringsAndRestores() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val original = AppLanguageManager.getSelected(appContext)
        try {
            applyAppLanguageForTest(appContext, AppLanguage.ENGLISH)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            ActivityScenario.launch(SetupActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(
                        "Enable Keyboard",
                        activity.findViewById<TextView>(R.id.enable_keyboard).text.toString(),
                    )
                    assertEquals(
                        "English",
                        activity.findViewById<TextView>(R.id.app_language_value).text.toString(),
                    )
                }
            }

            applyAppLanguageForTest(appContext, AppLanguage.CHINESE)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            ActivityScenario.launch(SetupActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(
                        "启用键盘",
                        activity.findViewById<TextView>(R.id.enable_keyboard).text.toString(),
                    )
                    assertEquals(
                        "简体中文",
                        activity.findViewById<TextView>(R.id.app_language_value).text.toString(),
                    )
                }
            }
        } finally {
            applyAppLanguageForTest(appContext, original)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        }
    }

    /**
     * 首页卡片样式：未设置壁纸时保持不透明的圆角底色；设置壁纸后所有 Card
     * 换成 SoftUi 毛玻璃（去掉底色，底层插入 StaticGlass）。
     */
    @Test
    fun homeCardsSwitchToSoftUiGlassWhenWallpaperIsSet() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = awaitStoredWallpaper(appContext)
        try {
            Wallpapers.clear(appContext)
            ActivityScenario.launch(SetupActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val cards = collectCards(activity.window.decorView)
                    assertTrue("expected home cards to exist", cards.size >= 4)
                    for (card in cards) {
                        assertNotNull("plain card keeps its solid fill", card.background)
                        assertNull("plain card has no glass layer", card.glassLayer())
                    }
                }
            }

            Wallpapers.set(
                appContext,
                Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888),
            )
            ActivityScenario.launch(SetupActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val cards = collectCards(activity.window.decorView)
                    assertTrue("expected home cards to exist", cards.size >= 4)
                    for (card in cards) {
                        assertNull("glass card drops its solid fill", card.background)
                        assertNotNull("glass card has a StaticGlass layer", card.glassLayer())
                    }
                }
            }
        } finally {
            if (previous != null) {
                Wallpapers.set(appContext, previous)
            } else {
                Wallpapers.clear(appContext)
            }
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    /**
     * 等待 [Wallpapers] 在后台线程解码已保存的壁纸，返回一份副本供测试结束后还原；
     * 没有壁纸时返回 null。只能在非主线程调用（测试方法本身跑在 instrumentation 线程）。
     */
    private fun awaitStoredWallpaper(appContext: Context): Bitmap? {
        val latch = CountDownLatch(1)
        var hasWallpaper = false
        Wallpapers.preload(appContext) { has ->
            hasWallpaper = has
            latch.countDown()
        }
        if (!latch.await(5, TimeUnit.SECONDS)) return null
        if (!hasWallpaper) return null
        return Wallpapers.current(appContext)?.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun collectCards(root: View): List<Card> {
        val out = ArrayList<Card>()
        fun walk(v: View) {
            if (v is Card) {
                out.add(v)
                return
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        return out
    }

    private fun Card.glassLayer(): StaticGlass? {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child is StaticGlass) return child
        }
        return null
    }

    private fun applyAppLanguageForTest(context: android.content.Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            if (localeManager != null) {
                localeManager.applicationLocales = AppLanguageManager.toLocaleList(language)
                return
            }
        }
        AppLanguageManager.writePreference(context, language)
    }

    private fun restoreKeyboardSettings(
        store: KeyboardSettingsStore,
        snapshot: com.copydeep.deepkey.keyboard.style.KeyboardSettings,
    ) {
        store.saveChineseLayouts(snapshot.chineseLayouts)
        snapshot.portraitKeyHeightScale?.let(store::savePortraitKeyHeightScale)
            ?: store.resetPortraitKeyHeightScale()
        snapshot.portraitBottomAreaPt?.let(store::savePortraitBottomAreaPt)
            ?: store.resetPortraitBottomAreaPt()
        snapshot.landscapeBottomAreaPt?.let(store::saveLandscapeBottomAreaPt)
            ?: store.resetLandscapeBottomAreaPt()
        snapshot.keyFontScale?.let(store::saveKeyFontScale) ?: store.resetKeyFontScale()
        snapshot.englishCandidateFontScale?.let(store::saveEnglishCandidateFontScale)
            ?: store.resetEnglishCandidateFontScale()
        snapshot.chineseCandidateFontScale?.let(store::saveChineseCandidateFontScale)
            ?: store.resetChineseCandidateFontScale()
        store.saveKeySoundEnabled(snapshot.keySoundEnabled)
        store.saveHapticFeedbackEnabled(snapshot.hapticFeedbackEnabled)
        store.saveFuzzyPinyinEnabled(snapshot.fuzzyPinyinEnabled)
        store.savePinyinCorrectionEnabled(snapshot.pinyinCorrectionEnabled)
    }
}
