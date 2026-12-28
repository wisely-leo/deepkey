package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.KeyboardPackRegistry
import com.copydeep.deepkey.core.model.KeyboardSelectionConfig
import com.copydeep.deepkey.core.model.KeyboardSelectionPolicy
import com.copydeep.deepkey.core.model.MultiSelectLayoutPolicy
import com.copydeep.deepkey.core.model.StandardDualLayoutPolicy
import com.copydeep.deepkey.keyboard.style.ChineseLayout

/**
 * Pure-JVM bridge converting enabled [ChineseLayout] settings (and legacy
 * single-layout snapshots) into a normalized [KeyboardSelectionConfig].
 */
object PackSelectionMigration {

    /**
     * Builds a normalized [KeyboardSelectionConfig] from enabled [chineseLayouts]
     * in canonical Globe-key order (`fallbackSafe -> ZH_QWERTY -> ZH_T9`).
     */
    fun fromChineseLayouts(
        chineseLayouts: Set<ChineseLayout>,
        activePackId: KeyboardPackId,
        registry: KeyboardPackRegistry = DefaultKeyboardPacks.coreRegistry,
        policy: KeyboardSelectionPolicy = MultiSelectLayoutPolicy,
    ): KeyboardSelectionConfig {
        val enabled = buildList(1 + chineseLayouts.size) {
            add(registry.fallbackSafePackId())
            for (layout in ChineseLayout.entries) {
                if (layout in chineseLayouts) add(layout.packId)
            }
        }
        return registry.normalize(
            KeyboardSelectionConfig(
                enabledPackIds = enabled,
                activePackId = activePackId,
            ),
            policy,
        )
    }

    /** Builds a normalized [KeyboardSelectionConfig] from legacy single-layout settings. */
    fun fromLegacy(
        chineseLayout: ChineseLayout?,
        activePackId: KeyboardPackId,
        registry: KeyboardPackRegistry = DefaultKeyboardPacks.coreRegistry,
        policy: KeyboardSelectionPolicy = StandardDualLayoutPolicy,
    ): KeyboardSelectionConfig = fromChineseLayouts(
        chineseLayouts = chineseLayout?.let(::setOf).orEmpty(),
        activePackId = activePackId,
        registry = registry,
        policy = policy,
    )
}
