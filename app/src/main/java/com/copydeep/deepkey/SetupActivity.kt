package com.copydeep.deepkey

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageView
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
import com.copydeep.deepkey.update.UpdateChecker
import kotlin.math.roundToInt

/**
 * Primary DeepKey launch and setup screen: displays app info, enablement entry,
 * General group (App Language, Keyboards, Keyboard Settings, Local Data), and
 * About group (Author Info, Open Source Licenses).
 */
class SetupActivity : AppLocaleActivity() {

    private lateinit var settingsStore: KeyboardSettingsStore
    private lateinit var keyboardsSummary: TextView
    private lateinit var keyboardSettingsSummary: TextView
    private lateinit var personalDataSummary: TextView
    private lateinit var appLanguageSummary: TextView
    private lateinit var updateCheckValue: TextView
    @Volatile
    private var updateCheckInFlight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)

        IosScreenChrome.applyScrollRootWindowInsets(
            scrollView = findViewById(R.id.setup_scroll),
            content = findViewById(R.id.setup_content),
        )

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

        alignBrandWordmark()

        findViewById<TextView>(R.id.about_version_value).text = getString(
            R.string.app_version_badge,
            IosScreenChrome.appVersionName(this),
        )

        updateCheckValue = findViewById(R.id.update_check_value)
        findViewById<View>(R.id.check_update_row).setOnClickListener {
            checkForUpdates()
        }
        findViewById<View>(R.id.author_info).setOnClickListener {
            showManagedDialog {
                AuthorInfoDialog.show(this)
            }
        }
        findViewById<View>(R.id.open_source_credits).setOnClickListener {
            startActivity(Intent(this, LicensesActivity::class.java))
        }

        findViewById<Button>(R.id.enable_keyboard).setOnClickListener {
            openSystemSettingsSafely()
        }

        keyboardsSummary = findViewById(R.id.keyboards_summary)
        keyboardSettingsSummary = findViewById(R.id.keyboard_settings_summary)
        personalDataSummary = findViewById(R.id.personal_data_summary)
        appLanguageSummary = findViewById(R.id.app_language_value)

        findViewById<View>(R.id.open_keyboards).setOnClickListener {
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
        }

        findViewById<View>(R.id.open_keyboard_settings).setOnClickListener {
            startActivity(Intent(this, KeyboardSettingsActivity::class.java))
        }

        findViewById<View>(R.id.open_personal_data).setOnClickListener {
            startActivity(Intent(this, PersonalDataActivity::class.java))
        }

        findViewById<View>(R.id.open_app_language).setOnClickListener {
            showManagedDialog {
                AppLanguageDialog.show(this) {
                    if (!isDestroyed && !isFinishing) {
                        refreshSettingsAndLanguageBadges()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isRecreatingForLocale) return
        refreshManageSummaries()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isRecreatingForLocale && ::personalDataSummary.isInitialized) {
            refreshSettingsAndLanguageBadges()
        }
    }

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
        keyboardsSummary.setText(
            when (settings.chineseLayout) {
                ChineseLayout.QWERTY -> R.string.keyboards_badge_qwerty
                ChineseLayout.T9 -> R.string.keyboards_badge_t9
                null -> R.string.keyboards_badge_en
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
    }

    private fun checkForUpdates() {
        if (updateCheckInFlight) return
        updateCheckInFlight = true
        updateCheckValue.setText(R.string.update_check_checking)
        Thread {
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
        }.start()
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
            IosScreenChrome.showIosTextViewerDialog(
                context = this,
                title = getString(R.string.update_check_available_title, release.versionLabel),
                subtitle = getString(R.string.update_check_current_version, currentLabel),
                body = notes,
                actionRes = R.string.update_check_download,
                onAction = { openReleasePage(release.htmlUrl) },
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
        val tail = findViewById<TextView>(R.id.brand_wordmark_tail)
        val mark = findViewById<ImageView>(R.id.brand_d_mark)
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

    private companion object {
        const val TAG = "SetupActivity"
        const val BRAND_D_VIEWPORT_W = 27f
        const val BRAND_D_VIEWPORT_H = 28f
        const val BRAND_D_ARC_H = 26.6f
        const val BRAND_D_ARC_BOTTOM = 27.3f
        const val BRAND_D_OPTICAL_SCALE = 1.04f
    }
}
