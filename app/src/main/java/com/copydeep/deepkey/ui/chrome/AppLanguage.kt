package com.copydeep.deepkey.ui.chrome

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.copydeep.deepkey.R
import io.github.wiselyleo.softui.BackActivity
import java.util.Locale

/** Supported app UI display language modes. */
enum class AppLanguage(
    val tag: String?,
    @param:StringRes val titleRes: Int,
    @param:StringRes val badgeRes: Int,
) {
    FOLLOW_SYSTEM(
        tag = null,
        titleRes = R.string.app_language_follow_system,
        badgeRes = R.string.app_language_badge_system,
    ),
    CHINESE(
        tag = "zh",
        titleRes = R.string.app_language_chinese,
        badgeRes = R.string.app_language_badge_zh,
    ),
    ENGLISH(
        tag = "en",
        titleRes = R.string.app_language_english,
        badgeRes = R.string.app_language_badge_en,
    ),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage {
            val normalized = tag?.trim().orEmpty().lowercase(Locale.ROOT)
            return when {
                normalized.startsWith("zh") -> CHINESE
                normalized.startsWith("en") -> ENGLISH
                else -> FOLLOW_SYSTEM
            }
        }
    }
}

/**
 * Manages the DeepKey app UI language without altering keyboard layouts.
 * Uses platform [LocaleManager] on Android 13+ (API 33+) and local SharedPreferences
 * plus [Configuration] wrapping on Android 9–12 (API 28–32).
 */
internal object AppLanguageManager {

    private const val PREFS_NAME = com.copydeep.deepkey.ime.StoragePaths.APP_UI_PREFS
    private const val KEY_APP_LANGUAGE = "app_language"

    fun getSelected(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            if (localeManager != null) {
                val migrated = migrateLegacyPreferenceIfNeeded(context, localeManager)
                if (migrated != null) return migrated
                val locales = localeManager.applicationLocales
                return if (locales.isEmpty) {
                    AppLanguage.FOLLOW_SYSTEM
                } else {
                    AppLanguage.fromTag(locales[0]?.toLanguageTag())
                }
            }
        }
        return readPreference(context)
    }

    fun setSelected(
        activity: Activity,
        language: AppLanguage,
        onApplied: (() -> Unit)? = null,
    ) {
        if (getSelected(activity) == language) {
            onApplied?.invoke()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = activity.getSystemService(LocaleManager::class.java)
            if (localeManager != null) {
                clearLegacyPreference(activity)
                localeManager.applicationLocales = toLocaleList(language)
                onApplied?.invoke()
                return
            }
        }
        writePreference(activity, language)
        onApplied?.invoke()
        activity.recreate()
    }

    fun wrapBaseContext(newBase: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return newBase
        val selected = readPreference(newBase)
        val tag = selected.tag ?: return newBase
        return createLocalizedContext(newBase, tag)
    }

    private fun createLocalizedContext(base: Context, tag: String): Context {
        val locale = Locale.forLanguageTag(tag)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    internal fun toLocaleList(language: AppLanguage): LocaleList = when (language) {
        AppLanguage.FOLLOW_SYSTEM -> LocaleList.getEmptyLocaleList()
        AppLanguage.CHINESE -> LocaleList.forLanguageTags("zh")
        AppLanguage.ENGLISH -> LocaleList.forLanguageTags("en")
    }

    internal fun readPreference(context: Context): AppLanguage {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppLanguage.fromTag(prefs.getString(KEY_APP_LANGUAGE, null))
    }

    internal fun writePreference(context: Context, language: AppLanguage) {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            val tag = language.tag
            if (tag == null) remove(KEY_APP_LANGUAGE) else putString(KEY_APP_LANGUAGE, tag)
        }
    }

    private fun migrateLegacyPreferenceIfNeeded(
        context: Context,
        localeManager: LocaleManager,
    ): AppLanguage? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_APP_LANGUAGE)) return null
        val legacy = AppLanguage.fromTag(prefs.getString(KEY_APP_LANGUAGE, null))
        prefs.edit { remove(KEY_APP_LANGUAGE) }
        if (legacy == AppLanguage.FOLLOW_SYSTEM || !localeManager.applicationLocales.isEmpty) {
            return null
        }
        localeManager.applicationLocales = toLocaleList(legacy)
        return legacy
    }

    private fun clearLegacyPreference(context: Context) {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_APP_LANGUAGE)) {
            prefs.edit { remove(KEY_APP_LANGUAGE) }
        }
    }
}

/**
 * Base [Activity] applying [AppLanguageManager] locale configuration consistently across
 * [SetupActivity] and all secondary screens.
 *
 * <p>DeepKey: 继承 SoftUi 的 [BackActivity]（仍是普通 Activity，不改变 locale / 弹窗管理），
 * 以便 SoftUi 页面在 onPause / onDestroy 时收到 `SoftUi.onActivityPaused` 与
 * `SoftUi.onActivityDestroyed` 回调（预抓底层毛玻璃快照、清理景深与下层模糊覆盖层）。
 */
abstract class AppLocaleActivity : BackActivity() {

    private var appliedLanguage: AppLanguage? = null
    private var activePanel: SoftUiDialogs.Panel? = null
    private var isActivityResumed = false

    /** True on API < 33 when [onResume] has already scheduled [recreate] for a locale change. */
    protected var isRecreatingForLocale: Boolean = false
        private set

    protected val canShowDialog: Boolean
        get() = !isDestroyed && !isFinishing && isActivityResumed && !isRecreatingForLocale

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageManager.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        appliedLanguage = AppLanguageManager.getSelected(this)
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
            appliedLanguage != null &&
            appliedLanguage != AppLanguageManager.getSelected(this)
        ) {
            isRecreatingForLocale = true
            recreate()
        }
    }

    override fun onPause() {
        isActivityResumed = false
        super.onPause()
    }

    override fun onDestroy() {
        dismissManagedDialog()
        super.onDestroy()
    }

    /**
     * Dismisses any currently shown SoftUi panel before displaying a new one,
     * preventing double-tap stacking and panels left behind on activity teardown.
     */
    protected fun showManagedDialog(createAndShow: () -> SoftUiDialogs.Panel) {
        if (!canShowDialog) return
        dismissManagedDialog()
        val panel = createAndShow()
        if (!panel.isShowing) return
        activePanel = panel
        panel.setOnDismissListener {
            if (activePanel === panel) activePanel = null
        }
    }

    protected fun dismissManagedDialog() {
        val current = activePanel ?: return
        activePanel = null
        runCatching {
            if (current.isShowing) current.dismiss()
        }
    }
}
