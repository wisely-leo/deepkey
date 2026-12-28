package com.copydeep.deepkey.core.model

/** Unique identifier for a pluggable keyboard pack. */
@JvmInline
value class KeyboardPackId(val value: String) {
    companion object {
        val EN_QWERTY = KeyboardPackId("en_qwerty")
        val ZH_QWERTY = KeyboardPackId("zh_qwerty")
        val ZH_T9 = KeyboardPackId("zh_t9")
    }
}

/** Unique identifier for a page within a keyboard pack. */
@JvmInline
value class KeyPageId(val value: String) {
    companion object {
        val LETTERS = KeyPageId("letters")
        val NUMBERS = KeyPageId("numbers")
        val SYMBOLS = KeyPageId("symbols")
        val NUMBERS_MORE = KeyPageId("numbers_more")
        val SYMBOLS_PRIMARY = KeyPageId("symbols_primary")
        val SYMBOLS_SECONDARY = KeyPageId("symbols_secondary")
    }
}

/**
 * Capability descriptor replacing hardcoded `inputMode.isChinese` / `isT9`
 * checks across the host and IME coordinators.
 */
data class KeyboardCapabilities(
    /** True when this pack can reliably enter ASCII credentials/URLs/emails. */
    val isAsciiSafe: Boolean,
    /** True when English-style sentence/word AutoCaps applies. */
    val supportsAutoCaps: Boolean,
    /** True when the pack uses a composing/candidate engine (e.g. librime). */
    val usesComposingEngine: Boolean,
    /** Language tag for localized Return labels and shared picker chrome (`"en"` / `"zh"`). */
    val preferredLanguageTag: String,
    /** True when this pack uses a 9-key T9 grid as its primary layout. */
    val usesT9Grid: Boolean = false,
    /**
     * Legacy capability flag retained for SPI source compatibility; numeric
     * fields now unconditionally fall back to the ASCII-safe pack for all
     * non-ASCII packs.
     */
    @Deprecated("Numeric fields now unconditionally fall back to the ASCII-safe pack.")
    val supportsNumericFields: Boolean = false,
    /** True when this pack supports QWERTY pinyin typo correction and mixed-English injection. */
    val supportsPinyinCorrection: Boolean = usesComposingEngine && !usesT9Grid,
) {
    /** Composing engine schema used when [usesComposingEngine] is true. */
    val chineseSchema: ChineseSchema
        get() = if (usesT9Grid) ChineseSchema.T9 else ChineseSchema.QWERTY
}

/** Metadata registered for one keyboard pack in [KeyboardPackRegistry]. */
data class KeyboardPackDescriptor(
    val id: KeyboardPackId,
    /** Logical group used by mutually-exclusive product policies (e.g. `"english"`, `"zh_cn"`). */
    val group: String,
    val capabilities: KeyboardCapabilities,
) {
    companion object {
        const val GROUP_ENGLISH = "english"
        const val GROUP_ZH_CN = "zh_cn"
    }
}

/**
 * Multi-keyboard selection state supporting arbitrary enabled pack sets and
 * ordered Globe-key cycling.
 */
data class KeyboardSelectionConfig(
    val enabledPackIds: List<KeyboardPackId>,
    val activePackId: KeyboardPackId,
) {
    val canCycle: Boolean
        get() = enabledPackIds.size > 1

    /** Returns the next enabled pack in circular Globe-key order, or null when only one is enabled. */
    fun nextPackId(): KeyboardPackId? {
        if (enabledPackIds.size <= 1) return null
        val index = enabledPackIds.indexOf(activePackId)
        val nextIndex = if (index < 0) 0 else (index + 1) % enabledPackIds.size
        return enabledPackIds[nextIndex]
    }
}

/**
 * Product-level policy governing which keyboard packs may be enabled together.
 * The core registry supports arbitrary multi-selection; DeepKey uses
 * [MultiSelectLayoutPolicy] (English QWERTY + any subset of Simplified Chinese
 * packs cycled in order) while keeping [StandardDualLayoutPolicy] available
 * for dual-layout forks.
 */
interface KeyboardSelectionPolicy {
    fun normalize(
        config: KeyboardSelectionConfig,
        registry: KeyboardPackRegistry,
    ): KeyboardSelectionConfig
}

/**
 * Dual-layout policy: English QWERTY is always enabled, and at most one pack
 * from [KeyboardPackDescriptor.GROUP_ZH_CN] is enabled alongside it.
 */
object StandardDualLayoutPolicy : KeyboardSelectionPolicy {
    override fun normalize(
        config: KeyboardSelectionConfig,
        registry: KeyboardPackRegistry,
    ): KeyboardSelectionConfig {
        val registeredIds = registry.descriptors.map { it.id }.toSet()
        val deduped = config.enabledPackIds.filter { it in registeredIds }.distinct()
        val fallbackSafe = registry.fallbackSafePackId()
        val kept = ArrayList<KeyboardPackId>(2)
        if (fallbackSafe in registeredIds) kept += fallbackSafe
        val firstChinese = deduped.firstOrNull { id ->
            registry.descriptorOf(id)?.group == KeyboardPackDescriptor.GROUP_ZH_CN
        }
        if (firstChinese != null && firstChinese !in kept) kept += firstChinese
        val active = if (config.activePackId in kept) config.activePackId else kept.first()
        return KeyboardSelectionConfig(enabledPackIds = kept, activePackId = active)
    }
}

/**
 * General multi-keyboard policy: preserves any subset of registered packs in
 * user order while guaranteeing at least one ASCII-safe fallback pack exists.
 */
object MultiSelectLayoutPolicy : KeyboardSelectionPolicy {
    override fun normalize(
        config: KeyboardSelectionConfig,
        registry: KeyboardPackRegistry,
    ): KeyboardSelectionConfig {
        val registeredIds = registry.descriptors.map { it.id }.toSet()
        val kept = config.enabledPackIds.filter { it in registeredIds }.distinct().toMutableList()
        val fallbackSafe = registry.fallbackSafePackId()
        if (kept.isEmpty()) {
            kept += fallbackSafe
        } else if (kept.none { registry.descriptorOf(it)?.capabilities?.isAsciiSafe == true }) {
            kept.add(0, fallbackSafe)
        }
        val active = if (config.activePackId in kept) config.activePackId else kept.first()
        return KeyboardSelectionConfig(enabledPackIds = kept, activePackId = active)
    }
}

/**
 * Pure registry of available keyboard packs and selection normalization.
 */
class KeyboardPackRegistry(
    descriptors: List<KeyboardPackDescriptor>,
) {
    val descriptors: List<KeyboardPackDescriptor> = descriptors.distinctBy { it.id }
    private val byId: Map<KeyboardPackId, KeyboardPackDescriptor> =
        this.descriptors.associateBy { it.id }

    init {
        require(this.descriptors.isNotEmpty()) { "KeyboardPackRegistry requires at least one pack" }
        require(this.descriptors.any { it.capabilities.isAsciiSafe }) {
            "KeyboardPackRegistry requires at least one ASCII-safe fallback pack"
        }
    }

    fun descriptorOf(id: KeyboardPackId): KeyboardPackDescriptor? = byId[id]

    fun contains(id: KeyboardPackId): Boolean = id in byId

    /** Default ASCII-safe pack used for password/URL/email temporary fallback. */
    fun fallbackSafePackId(): KeyboardPackId =
        descriptors.first { it.capabilities.isAsciiSafe }.id

    fun normalize(
        config: KeyboardSelectionConfig,
        policy: KeyboardSelectionPolicy = StandardDualLayoutPolicy,
    ): KeyboardSelectionConfig = policy.normalize(config, this)
}
