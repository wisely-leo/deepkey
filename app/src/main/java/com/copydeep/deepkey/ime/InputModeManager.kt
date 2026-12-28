package com.copydeep.deepkey.ime

import android.content.SharedPreferences
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.KeyboardPackRegistry
import com.copydeep.deepkey.core.model.KeyboardSelectionConfig
import com.copydeep.deepkey.core.model.KeyboardSelectionPolicy
import com.copydeep.deepkey.core.model.MultiSelectLayoutPolicy
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.keyboard.style.KeyboardSettings

/**
 * Owns the active [KeyboardSettings], generalized [KeyboardSelectionConfig]
 * backed by [KeyboardPackRegistry] + [KeyboardSelectionPolicy], SharedPreferences
 * observation, Globe-key cycling, and capability-driven temporary ASCII-safe
 * fallback resolved from [EditorFieldProfile].
 */
internal class InputModeManager internal constructor(
    private val loadSettings: () -> KeyboardSettings,
    private val registerSettingsListener: (SharedPreferences.OnSharedPreferenceChangeListener) -> Unit,
    private val unregisterSettingsListener: (SharedPreferences.OnSharedPreferenceChangeListener) -> Unit,
    private val loadActivePackId: () -> KeyboardPackId,
    private val saveActivePackId: (KeyboardPackId) -> Unit,
    private val host: Host,
    private val registry: KeyboardPackRegistry = DefaultKeyboardPacks.coreRegistry,
    private val policy: KeyboardSelectionPolicy = MultiSelectLayoutPolicy,
    private val enabledPacksProvider: ((KeyboardSettings) -> List<KeyboardPackId>)? = null,
    private val settingsScheduler: MainScheduler? = null,
) {
    constructor(
        settingsStore: KeyboardSettingsStore,
        inputModeStore: InputModeStore,
        host: Host,
        registry: KeyboardPackRegistry = DefaultKeyboardPacks.coreRegistry,
        policy: KeyboardSelectionPolicy = MultiSelectLayoutPolicy,
        settingsScheduler: MainScheduler? = null,
    ) : this(
        loadSettings = settingsStore::load,
        registerSettingsListener = settingsStore::registerListener,
        unregisterSettingsListener = settingsStore::unregisterListener,
        loadActivePackId = inputModeStore::load,
        saveActivePackId = inputModeStore::save,
        host = host,
        registry = registry,
        policy = policy,
        settingsScheduler = settingsScheduler,
    )

    interface Host {
        fun currentEditorContext(): EditorContext?
        fun applySettingsToView(settings: KeyboardSettings, commitTransient: Boolean = true)
        fun onChineseEnabledTurnedOn()
        fun onPackResolvedSilently(packId: KeyboardPackId)
        fun onBeforePackSwitch(commitTransient: Boolean = true)
        fun onAfterPackSwitch(
            packId: KeyboardPackId,
            refreshSuggestions: Boolean = true,
            showSpaceHint: Boolean = false,
        )
    }

    var currentSettings: KeyboardSettings = KeyboardSettings.Default
        private set

    var selection: KeyboardSelectionConfig = registry.normalize(
        KeyboardSelectionConfig(
            enabledPackIds = listOf(registry.fallbackSafePackId()),
            activePackId = registry.fallbackSafePackId(),
        ),
        policy,
    )
        private set

    val activePackId: KeyboardPackId
        get() = selection.activePackId

    val activeCapabilities: KeyboardCapabilities
        get() = capabilitiesOf(activePackId)

    /** Saved pack while temporarily showing an ASCII-safe fallback pack for the current field. */
    private var packBeforeFallback: KeyboardPackId? = null

    /** Field where the user explicitly tapped Globe to override an [EditorFieldProfile.EnglishFallback.SOFT] fallback. */
    private var softOverrideFieldKey: EditorFieldKey? = null

    private var initializedFromStore = false
    private var settingsSyncPending = false

    private val applyPendingSettings = Runnable {
        settingsSyncPending = false
        applySettings(loadSettings())
    }

    private val settingsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (!KeyboardSettingsStore.isSettingsKey(key)) return@OnSharedPreferenceChangeListener
            val scheduler = settingsScheduler
            if (scheduler != null) {
                if (!settingsSyncPending) {
                    settingsSyncPending = true
                    scheduler.post(applyPendingSettings)
                }
            } else {
                applySettings(loadSettings())
            }
        }

    fun register() {
        registerSettingsListener(settingsListener)
    }

    fun unregister() {
        cancelPendingSettingsSync()
        unregisterSettingsListener(settingsListener)
    }

    fun syncFromStore(persistResolved: Boolean, refreshView: Boolean) {
        cancelPendingSettingsSync()
        syncSettingsAndMode(
            newSettings = loadSettings(),
            persistResolved = persistResolved,
            refreshView = refreshView,
        )
    }

    private fun cancelPendingSettingsSync() {
        if (settingsSyncPending) {
            settingsScheduler?.removeCallbacks(applyPendingSettings)
            settingsSyncPending = false
        }
    }

    /**
     * Syncs settings and active pack when (re)creating the input view
     * (including across orientation changes). Preserves an active fallback or
     * already-resolved in-memory pack instead of overwriting it with stale
     * persisted storage, and applies field fallback upfront when
     * [Host.currentEditorContext] is already known.
     */
    fun syncForViewCreation() {
        cancelPendingSettingsSync()
        val fallbackSafeId = registry.fallbackSafePackId()
        if (!initializedFromStore) {
            syncFromStore(persistResolved = true, refreshView = false)
        } else {
            val newSettings = loadSettings()
            currentSettings = newSettings
            val enabled = normalizedEnabledPacks(newSettings)
            if (reconcileFallbackPack(enabled, persist = true)) {
                selection = KeyboardSelectionConfig(enabled, fallbackSafeId)
                host.onPackResolvedSilently(activePackId)
                return
            }
            val resolved = resolvePackForEnabled(activePackId, enabled)
            if (resolved != activePackId) {
                persistPack(resolved)
            }
            selection = KeyboardSelectionConfig(enabled, resolved)
        }
        val context = host.currentEditorContext()
        if (context != null && packBeforeFallback == null) {
            val fallback = fallbackForPack(context.profile, activePackId)
            val shouldFallback = fallback == EditorFieldProfile.EnglishFallback.HARD ||
                (fallback == EditorFieldProfile.EnglishFallback.SOFT && softOverrideFieldKey != context.fieldKey)
            if (shouldFallback) {
                packBeforeFallback = activePackId
                selection = selection.copy(activePackId = fallbackSafeId)
            }
        }
        host.onPackResolvedSilently(activePackId)
    }

    fun onLanguageSwitch() {
        val context = host.currentEditorContext()
        onLanguageSwitch(
            profile = context?.profile,
            fieldKey = context?.fieldKey,
        )
    }

    internal fun onLanguageSwitch(
        inputType: Int?,
        imeOptions: Int = 0,
        fieldKey: EditorFieldKey? = null,
    ) {
        onLanguageSwitch(
            profile = inputType?.let { EditorFieldProfile.from(it, imeOptions) },
            fieldKey = fieldKey,
        )
    }

    private fun onLanguageSwitch(
        profile: EditorFieldProfile?,
        fieldKey: EditorFieldKey?,
    ) {
        if (!selection.canCycle) return
        var candidateConfig = selection
        var chosenPack: KeyboardPackId? = null
        var chosenFallback = EditorFieldProfile.EnglishFallback.NONE
        for (i in 0 until selection.enabledPackIds.size - 1) {
            val next = candidateConfig.nextPackId() ?: break
            val fallback = if (profile != null) {
                fallbackForPack(profile, next)
            } else {
                EditorFieldProfile.EnglishFallback.NONE
            }
            if (fallback != EditorFieldProfile.EnglishFallback.HARD) {
                chosenPack = next
                chosenFallback = fallback
                break
            }
            candidateConfig = candidateConfig.copy(activePackId = next)
        }
        val nextPack = chosenPack ?: return
        softOverrideFieldKey = if (chosenFallback == EditorFieldProfile.EnglishFallback.SOFT && fieldKey != null) {
            fieldKey
        } else {
            null
        }
        packBeforeFallback = null
        switchActivePack(
            nextPack,
            persist = true,
            refreshSuggestions = true,
            showSpaceHint = true,
        )
    }

    /**
     * Synchronizes settings from storage and resolves any temporary ASCII-safe
     * fallback (or restores the saved non-ASCII pack) for the newly focused
     * editor in one pass, without firing an intermediate suggestion refresh
     * before the view applies the new [EditorContext].
     */
    fun syncForEditor(context: EditorContext) {
        syncForEditor(context.profile, context.fieldKey)
    }

    internal fun syncForEditor(
        inputType: Int,
        imeOptions: Int,
        fieldKey: EditorFieldKey,
    ) {
        syncForEditor(EditorFieldProfile.from(inputType, imeOptions), fieldKey)
    }

    private fun syncForEditor(
        profile: EditorFieldProfile,
        fieldKey: EditorFieldKey,
    ) {
        cancelPendingSettingsSync()
        val previousPack = activePackId
        val newSettings = loadSettings()
        currentSettings = newSettings
        host.applySettingsToView(newSettings, commitTransient = false)

        val enabled = normalizedEnabledPacks(newSettings)
        val fallbackSafeId = registry.fallbackSafePackId()
        var targetPack = resolvePackForEnabled(activePackId, enabled)
        if (targetPack != activePackId) {
            persistPack(targetPack)
        }
        selection = KeyboardSelectionConfig(enabled, activePackId)

        if (softOverrideFieldKey != null && softOverrideFieldKey != fieldKey) {
            softOverrideFieldKey = null
        }

        val restore = packBeforeFallback
        if (restore != null) {
            val resolvedRestore = resolvePackForEnabled(restore, enabled)
            val fallbackForRestore = fallbackForPack(profile, resolvedRestore)
            if (fallbackForRestore != EditorFieldProfile.EnglishFallback.NONE) {
                packBeforeFallback = resolvedRestore
                targetPack = fallbackSafeId
            } else {
                packBeforeFallback = null
                targetPack = resolvedRestore
            }
        } else {
            val fallback = fallbackForPack(profile, targetPack)
            val shouldFallback = fallback == EditorFieldProfile.EnglishFallback.HARD ||
                (fallback == EditorFieldProfile.EnglishFallback.SOFT && softOverrideFieldKey != fieldKey)
            if (shouldFallback) {
                packBeforeFallback = targetPack
                targetPack = fallbackSafeId
            }
        }

        if (targetPack != previousPack) {
            switchActivePack(
                targetPack,
                persist = false,
                refreshSuggestions = false,
                commitTransient = false,
            )
        } else {
            selection = KeyboardSelectionConfig(enabled, targetPack)
            if (capabilitiesOf(targetPack).usesComposingEngine) {
                host.onPackResolvedSilently(activePackId)
            }
        }
    }

    private fun applySettings(newSettings: KeyboardSettings) {
        if (newSettings == currentSettings) return
        val chineseTurnedOn = !currentSettings.chineseEnabled && newSettings.chineseEnabled
        syncSettingsAndMode(newSettings, persistResolved = true, refreshView = true)
        if (chineseTurnedOn) {
            host.onChineseEnabledTurnedOn()
        }
    }

    private fun syncSettingsAndMode(
        newSettings: KeyboardSettings,
        persistResolved: Boolean,
        refreshView: Boolean,
    ) {
        currentSettings = newSettings
        if (refreshView) {
            host.applySettingsToView(newSettings)
        }
        val enabled = normalizedEnabledPacks(newSettings)
        val basePack = if (refreshView) activePackId else loadActivePackId()
        if (!refreshView) initializedFromStore = true
        val resolved = resolvePackForEnabled(basePack, enabled)
        if (refreshView) {
            val fallbackSafeId = registry.fallbackSafePackId()
            val context = host.currentEditorContext()
            val hadFallback = reconcileFallbackPack(enabled, persist = persistResolved)
            var targetPack = resolved
            var persistTarget = persistResolved
            if (hadFallback) {
                val restore = packBeforeFallback
                if (restore != null && context != null) {
                    val fallback = fallbackForPack(context.profile, restore)
                    val stillNeedsFallback = fallback == EditorFieldProfile.EnglishFallback.HARD ||
                        (fallback == EditorFieldProfile.EnglishFallback.SOFT &&
                            softOverrideFieldKey != context.fieldKey)
                    if (!stillNeedsFallback) {
                        packBeforeFallback = null
                        targetPack = restore
                        persistTarget = false
                    }
                }
            } else if (context != null) {
                val fallback = fallbackForPack(context.profile, resolved)
                val shouldFallback = fallback == EditorFieldProfile.EnglishFallback.HARD ||
                    (fallback == EditorFieldProfile.EnglishFallback.SOFT &&
                        softOverrideFieldKey != context.fieldKey)
                if (shouldFallback) {
                    if (fallback == EditorFieldProfile.EnglishFallback.HARD &&
                        softOverrideFieldKey == context.fieldKey
                    ) {
                        softOverrideFieldKey = null
                    }
                    if (persistResolved && resolved != basePack) {
                        persistPack(resolved)
                    }
                    packBeforeFallback = resolved
                    targetPack = fallbackSafeId
                    persistTarget = false
                }
            }
            selection = KeyboardSelectionConfig(enabled, activePackId)
            if (targetPack != activePackId) {
                switchActivePack(targetPack, persist = persistTarget, refreshSuggestions = true)
            }
        } else {
            selection = KeyboardSelectionConfig(enabled, resolved)
            host.onPackResolvedSilently(activePackId)
            if (persistResolved && resolved != basePack) {
                persistPack(resolved)
            }
        }
    }

    /** Updates or clears [packBeforeFallback] against [enabled]; returns true if fallback was active. */
    private fun reconcileFallbackPack(enabled: List<KeyboardPackId>, persist: Boolean): Boolean {
        val restore = packBeforeFallback ?: return false
        val resolvedRestore = resolvePackForEnabled(restore, enabled)
        if (capabilitiesOf(resolvedRestore).isAsciiSafe) {
            packBeforeFallback = null
            if (persist) persistPack(resolvedRestore)
        } else if (resolvedRestore != restore) {
            packBeforeFallback = resolvedRestore
            if (persist) persistPack(resolvedRestore)
        }
        return true
    }

    private fun normalizedEnabledPacks(settings: KeyboardSettings): List<KeyboardPackId> {
        val provider = enabledPacksProvider
            ?: return PackSelectionMigration.fromChineseLayouts(
                chineseLayouts = settings.chineseLayouts,
                activePackId = registry.fallbackSafePackId(),
                registry = registry,
                policy = policy,
            ).enabledPackIds
        val requested = provider(settings)
        return registry.normalize(
            KeyboardSelectionConfig(
                enabledPackIds = requested,
                activePackId = requested.firstOrNull() ?: registry.fallbackSafePackId(),
            ),
            policy,
        ).enabledPackIds
    }

    /**
     * Resolves [candidate] against [enabled]: keeps [candidate] when still enabled,
     * swaps to another enabled pack in the same logical group when the user switched
     * layouts within a mutually exclusive group (e.g. ZH_QWERTY <-> ZH_T9), or falls
     * back to the first enabled pack.
     */
    private fun resolvePackForEnabled(
        candidate: KeyboardPackId,
        enabled: List<KeyboardPackId>,
    ): KeyboardPackId {
        if (candidate in enabled) return candidate
        val group = registry.descriptorOf(candidate)?.group
        if (group != null) {
            enabled.firstOrNull { registry.descriptorOf(it)?.group == group }?.let { return it }
        }
        return enabled.firstOrNull() ?: registry.fallbackSafePackId()
    }

    fun capabilitiesOf(packId: KeyboardPackId): KeyboardCapabilities =
        registry.descriptorOf(packId)?.capabilities
            ?: registry.descriptorOf(registry.fallbackSafePackId())!!.capabilities

    private fun fallbackForPack(
        profile: EditorFieldProfile,
        packId: KeyboardPackId,
    ): EditorFieldProfile.EnglishFallback = profile.fallbackFor(capabilitiesOf(packId))

    private fun persistPack(packId: KeyboardPackId) {
        saveActivePackId(packId)
    }

    private fun switchActivePack(
        next: KeyboardPackId,
        persist: Boolean = true,
        refreshSuggestions: Boolean = true,
        commitTransient: Boolean = true,
        showSpaceHint: Boolean = false,
    ) {
        host.onBeforePackSwitch(commitTransient = commitTransient)
        selection = selection.copy(activePackId = next)
        if (persist) {
            persistPack(next)
        }
        host.onAfterPackSwitch(
            packId = activePackId,
            refreshSuggestions = refreshSuggestions,
            showSpaceHint = showSpaceHint,
        )
    }
}
