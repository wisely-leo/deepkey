package com.copydeep.deepkey.keyboard

import android.content.res.Configuration
import android.graphics.RectF
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.keyboard.kit.QwertyGridKit
import com.copydeep.deepkey.keyboard.pack.HostPageBuildContext
import com.copydeep.deepkey.keyboard.style.KeyboardEnvironment
import com.copydeep.deepkey.keyboard.style.KeyboardLayoutMode
import com.copydeep.deepkey.keyboard.style.KeyboardReference
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import kotlin.math.min

/**
 * Owns environment caching, [KeyboardMetrics] computation, pack-delegated
 * [KeyRect] layout construction, and hit-testing for [KeyboardView].
 */
internal class KeyboardGeometryStore(
    private val view: KeyboardView,
) {
    var settings: KeyboardSettings = KeyboardSettings.Default
        private set
    private var testEnvironmentOverride: KeyboardEnvironment? = null
    var environment: KeyboardEnvironment = KeyboardEnvironment.read(view.context)
        private set
    var environmentDirty: Boolean = false
    /**
     * Bottom system navigation bar / gesture inset reported by the IME
     * window. The window draws behind this strip; metrics add it as
     * background-only space so keys stay in their regular positions.
     */
    var navigationBarBottomInsetPx: Int = 0
        private set
    val screenLocation: IntArray = IntArray(2)

    var metrics: KeyboardMetrics = KeyboardMetrics.compute(environment)
        private set
    var keyRects: List<KeyRect> = emptyList()
        private set
    private var cachedPackId: KeyboardPackId? = null

    val usesTopSuggestionBar: Boolean
        get() = view.activePack.usesTopSuggestionBar(environment)

    val isGridActive: Boolean
        get() = !view.isFullPageActive && (view.activePackExtension?.isGridPageActive == true)

    val candidateStripTopPx: Float
        get() = view.activePackExtension?.frameOverride?.candidateStripTopPx ?: 0f

    val candidateStripHeightPx: Float
        get() = view.activePackExtension?.frameOverride?.candidateStripHeightPx
            ?: metrics.suggestionBarHeightPx

    val candidatePanelRowHeightPx: Float
        get() = view.activePackExtension?.frameOverride?.candidatePanelRowHeightPx
            ?: metrics.panel.rowHeightPx

    val candidatePanelBottomPx: Float
        get() = view.activePackExtension?.frameOverride?.candidatePanelBottomPx
            ?: metrics.bottomAreaTopPx

    val moveSlopPx: Float
        get() = metrics.appearance.visualPtPx * view.tuning.gestures.moveSlopPt

    /** Updates stored settings and returns true if appearance metrics changed. */
    fun updateSettings(newSettings: KeyboardSettings): Boolean {
        val sanitized = newSettings.sanitized()
        if (settings == sanitized) return false
        val appearanceChanged = !settings.hasSameAppearance(sanitized)
        settings = sanitized
        if (!appearanceChanged) return false
        environmentDirty = true
        applyEnvironment(
            windowWidthPx = if (view.width > 0) view.width else environment.windowWidthPx,
            windowLeftPx = environment.windowLeftPx,
        )
        return true
    }

    fun setEnvironmentOverride(override: KeyboardEnvironment?) {
        testEnvironmentOverride = override
        environmentDirty = true
        applyEnvironment(
            windowWidthPx = override?.windowWidthPx
                ?: if (view.width > 0) view.width else environment.windowWidthPx,
            windowLeftPx = override?.windowLeftPx ?: environment.windowLeftPx,
        )
    }

    /**
     * Records the bottom navigation bar inset delivered to the keyboard view
     * and refreshes metrics when it changes. Returns true when the geometry
     * should be re-measured.
     */
    fun updateNavigationBarBottomInset(insetPx: Int): Boolean {
        if (!syncNavigationBarBottomInset(insetPx)) return false
        if (testEnvironmentOverride != null) return false
        applyEnvironment(
            windowWidthPx = if (view.width > 0) view.width else environment.windowWidthPx,
            windowLeftPx = environment.windowLeftPx,
        )
        return true
    }

    /**
     * Records the latest inset without recomputing, so a measure pass that
     * reads a fresher value from `rootWindowInsets` can let the regular
     * [matchesCachedEnvironment] / [applyEnvironment] path pick it up.
     * Returns true when the stored inset changed.
     */
    fun syncNavigationBarBottomInset(insetPx: Int): Boolean {
        val sanitized = insetPx.coerceAtLeast(0)
        if (sanitized == navigationBarBottomInsetPx) return false
        navigationBarBottomInsetPx = sanitized
        return true
    }

    fun applyEnvironment(
        windowWidthPx: Int,
        windowLeftPx: Float,
    ) {
        // The iOS fullscreen 26-key layout never applies to the T9 pack: its
        // fixed grid has no bottom accessory strip, so the layout mode is
        // normalized out of the metrics environment to avoid reserving the
        // 56pt strip band for keys that are never drawn.
        val layoutSettings = if (view.activePack.capabilities.usesT9Grid) {
            settings.copy(keyboardLayoutMode = KeyboardLayoutMode.STANDARD)
        } else {
            settings
        }
        val nextEnvironment = testEnvironmentOverride?.copy(settings = layoutSettings)
            ?: KeyboardEnvironment.read(
                view.context,
                windowWidthPx = windowWidthPx,
                windowLeftPx = windowLeftPx,
                settings = layoutSettings,
                navigationBarBottomInsetPx = navigationBarBottomInsetPx,
            )
        environmentDirty = false
        val effectiveBarVisible = view.suggestionBarVisible &&
            view.activePack.usesTopSuggestionBar(nextEnvironment)
        val extensionSynced = view.activePackExtension == null ||
            view.activePackExtension?.frameOverride != null
        if (nextEnvironment == environment &&
            cachedPackId == view.activePackId &&
            (view.isFullPageActive || (metrics.suggestionBarVisible == effectiveBarVisible && extensionSynced))
        ) {
            return
        }
        val orientationChanged = environment.isLandscape != nextEnvironment.isLandscape
        environment = nextEnvironment
        if (orientationChanged) {
            view.candidates.collapsePanel()
        }
        recomputeMetrics(rebuildKeys = true, orientationChanged = orientationChanged)
    }

    fun recomputeMetrics(
        rebuildKeys: Boolean,
        orientationChanged: Boolean = false,
    ) {
        val effectiveBarVisible = view.suggestionBarVisible && usesTopSuggestionBar
        metrics = KeyboardMetrics.compute(environment, effectiveBarVisible)
        cachedPackId = view.activePackId
        view.activePackExtension?.onMetricsChanged(
            environment = environment,
            metrics = metrics,
            suggestionBarVisible = view.suggestionBarVisible,
            orientationChanged = orientationChanged,
        )
        view.candidateLayouts.invalidate()
        view.candidates.onMetricsChanged()
        view.fullPageHost.onMetricsChanged(metrics)
        if (rebuildKeys) rebuildKeys()
    }

    fun markPackSynced() {
        cachedPackId = view.activePackId
    }

    fun rebuildKeys() {
        val packKeys = view.activePack.buildKeyRects(
            pageId = view.pageId,
            context = HostPageBuildContext(
                environment = environment,
                metrics = metrics,
                composing = view.chineseComposingActive,
                chineseInputAllowed = view.chineseInputAllowed,
                suggestionBarVisible = view.suggestionBarVisible,
            ),
            extension = view.activePackExtension,
        )
        val bottomStripKeys = if (showsFullscreen26BottomStrip()) {
            fullscreenBottomStripKeys()
        } else {
            emptyList()
        }
        keyRects = if (bottomStripKeys.isEmpty()) {
            packKeys
        } else {
            packKeys + bottomStripKeys
        }
        view.activePackExtension?.syncAuxiliaryLayouts()
    }
    /**
     * The iOS fullscreen layout only applies to 26-key packs (English and
     * Chinese QWERTY); T9 keeps its own independent frame and layout.
     */
    internal fun showsFullscreen26BottomStrip(): Boolean =
        environment.settings.keyboardLayoutMode == KeyboardLayoutMode.FULLSCREEN &&
            !view.activePack.capabilities.usesT9Grid
    /**
     * Bare globe (language) and dismiss-keyboard icons drawn in the bottom
     * blank area of the iOS fullscreen 26-key layout. The dismiss icon
     * replaces iOS's dictation mic.
     */
    private fun fullscreenBottomStripKeys(): List<KeyRect> {
        val strip = FullscreenBottomStrip.geometry(metrics) ?: return emptyList()
        val size = strip.sizePx
        val top = strip.topPx
        val leftCenterX = strip.leftCenterXPx
        val rightCenterX = strip.rightCenterXPx
        val language = KeyRect(
            key = KeySpec(
                id = "fullscreen:language",
                type = KeyType.LANGUAGE,
                xRef = 0f,
                widthRef = 0f,
                row = 4,
                bareIcon = true,
            ),
            rect = RectF(
                leftCenterX - size / 2f,
                top,
                leftCenterX + size / 2f,
                top + size,
            ),
        )
        val hideKeyboard = KeyRect(
            key = KeySpec(
                id = "fullscreen:hide_keyboard",
                type = KeyType.HIDE_KEYBOARD,
                xRef = 0f,
                widthRef = 0f,
                row = 4,
                bareIcon = true,
            ),
            rect = RectF(
                rightCenterX - size / 2f,
                top,
                rightCenterX + size / 2f,
                top + size,
            ),
        )
        return listOf(language, hideKeyboard)
    }
    private fun fullscreenBottomStripKeyAt(x: Float, y: Float): KeyRect? =
        keyRects.firstOrNull { item ->
            item.key.bareIcon && item.rect.contains(x, y)
        }


    fun matchesCachedEnvironment(windowWidthPx: Int): Boolean {
        if (environmentDirty) return false
        if (windowWidthPx != environment.windowWidthPx) return false
        if (cachedPackId != view.activePackId) return false
        val effectiveBarVisible = view.suggestionBarVisible && usesTopSuggestionBar
        if (!view.isFullPageActive && metrics.suggestionBarVisible != effectiveBarVisible) return false
        if (!view.isFullPageActive && view.activePackExtension != null &&
            view.activePackExtension?.frameOverride == null
        ) {
            return false
        }
        if (testEnvironmentOverride != null) return true
        // The user can switch between gesture and 3-button navigation, or the
        // system bar inset can change, while the IME window is hidden. Never
        // trust a cached environment that disagrees with the device or with the
        // insets currently reported to the view.
        if (KeyboardEnvironment.isButtonNavigation(view.context) != environment.isButtonNavigation) {
            return false
        }
        if (view.currentBottomSystemBarInsetPx() != navigationBarBottomInsetPx) return false
        val res = view.resources
        val rawDensity = res.displayMetrics.density
        val currentDensity = if (rawDensity.isFinite() && rawDensity > 0f) rawDensity else 1f
        if (currentDensity != environment.density) return false
        return when (res.configuration.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> environment.isLandscape
            Configuration.ORIENTATION_PORTRAIT -> !environment.isLandscape
            else -> true
        }
    }

    fun measuredHeightPx(): Int = when {
        view.isFullPageActive -> metrics.fullPage.totalHeightPx
        else -> view.activePackExtension?.frameOverride?.totalHeightPx ?: metrics.totalHeightPx
    }

    /**
     * Never returns null inside the key area: a touch in the visual gap between
     * keys is assigned to the nearest key, so the whole key area is reachable.
     * The bottom accessory area and any pack-excluded auxiliary panel regions
     * never snap to surrounding keys.
     */
    fun findKey(x: Float, y: Float): KeyRect? {
        if (view.activePackExtension?.excludesKeyHitTest(x, y) == true) return null
        fullscreenBottomStripKeyAt(x, y)?.let { return it }
        val frame = view.activePackExtension?.frameOverride
        val contentLeft = frame?.keyContentLeftPx ?: metrics.contentLeftPx
        val contentRight = contentLeft + (frame?.keyContentWidthPx ?: metrics.contentWidthPx)
        val keyAreaTop = frame?.keyAreaTopPx ?: metrics.keyAreaTopPx
        val keyAreaBottom = frame?.keyAreaBottomPx ?: (metrics.keyAreaTopPx + metrics.keyAreaHeightPx)
        return QwertyGridKit.findNearestKey(
            x = x,
            y = y,
            keyRects = keyRects,
            contentLeft = contentLeft,
            contentRight = contentRight,
            keyAreaTop = keyAreaTop,
            keyAreaBottom = keyAreaBottom,
        )
    }

    /**
     * Captures the closest adjacent lowercase letter key and directional
     * off-center bias when pinyin correction is enabled and the active pack
     * supports tap hints on the current page.
     */
    fun findLetterTapHint(x: Float, y: Float, primary: KeyRect): PinyinTapHint? {
        if (!settings.pinyinCorrectionEnabled || !view.activePack.allowsTapHint(view.pageId)) {
            return null
        }
        return QwertyGridKit.findLetterTapHint(
            x = x,
            y = y,
            primary = primary,
            keyRects = keyRects,
            labelOf = view::labelOf,
        )
    }
}
