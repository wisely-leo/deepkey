package com.copydeep.deepkey.keyboard

import android.content.res.Configuration
import android.graphics.RectF
import com.copydeep.deepkey.core.model.KeySpec
import com.copydeep.deepkey.core.model.KeyType
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.keyboard.candidate.StripMode
import com.copydeep.deepkey.keyboard.kit.QwertyGridKit
import com.copydeep.deepkey.keyboard.pack.HostPageBuildContext
import com.copydeep.deepkey.keyboard.pack.PackLayoutFacet
import com.copydeep.deepkey.keyboard.pack.PackSurfaceExtension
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
    initialSettings: KeyboardSettings = KeyboardSettings.Default,
) {
    var settings: KeyboardSettings = initialSettings.sanitized()
        private set
    private var testEnvironmentOverride: KeyboardEnvironment? = null
    var environment: KeyboardEnvironment = KeyboardEnvironment.read(view.context, settings = settings)
        private set
    var environmentDirty: Boolean = false
    /**
     * Bottom system navigation bar / gesture inset reported by the IME window.
     * Consumed via `AdaptivePolicy` so 3-button navigation appends a
     * background-only strip and gesture navigation absorbs it into its bottom
     * blank area.
     */
    var navigationBarBottomInsetPx: Int = 0
        private set
    val screenLocation: IntArray = IntArray(2)

    var metrics: KeyboardMetrics = KeyboardMetrics.compute(environment)
        private set
    var keyRects: List<KeyRect> = emptyList()
        private set
    private var cachedPackId: KeyboardPackId? = null
    private var cachedExtension: PackSurfaceExtension? = null
    private var extensionSynced: Boolean = false

    private val layoutFacet: PackLayoutFacet?
        get() = view.activeLayoutFacet

    val usesTopSuggestionBar: Boolean
        get() = view.activePack.usesTopSuggestionBar(environment)

    val isGridActive: Boolean
        get() = !view.isFullPageActive && (layoutFacet?.isGridPageActive == true)

    val candidateStripTopPx: Float
        get() = layoutFacet?.frameOverride?.candidateStripTopPx ?: 0f

    val candidateStripHeightPx: Float
        get() = layoutFacet?.frameOverride?.candidateStripHeightPx
            ?: metrics.suggestionBarHeightPx

    val candidatePanelRowHeightPx: Float
        get() = layoutFacet?.frameOverride?.candidatePanelRowHeightPx
            ?: metrics.panel.rowHeightPx

    val candidatePanelBottomPx: Float
        get() = layoutFacet?.frameOverride?.candidatePanelBottomPx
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
     * and refreshes metrics whenever the cached [environment] is out of date.
     * Returns true when geometry changed and the view should re-measure and
     * notify floating overlays.
     */
    fun updateNavigationBarBottomInset(
        insetPx: Int,
        isButtonNav: Boolean = KeyboardEnvironment.isButtonNavigation(view.context),
    ): Boolean {
        val sanitized = insetPx.coerceAtLeast(0)
        navigationBarBottomInsetPx = sanitized
        if (testEnvironmentOverride != null) return false
        if (!needsInsetOrNavRefresh(
                cachedIsButtonNav = environment.isButtonNavigation,
                cachedInsetPx = environment.navigationBarBottomInsetPx,
                latestIsButtonNav = isButtonNav,
                latestInsetPx = sanitized,
            )
        ) {
            return false
        }
        environmentDirty = true
        applyEnvironment(
            windowWidthPx = if (view.width > 0) view.width else environment.windowWidthPx,
            windowLeftPx = environment.windowLeftPx,
            isButtonNav = isButtonNav,
        )
        return true
    }

    /**
     * Records the latest inset without recomputing immediately so a measure
     * pass reading a fresher `rootWindowInsets` marks [environmentDirty] and
     * lets the regular [matchesCachedEnvironment] / [applyEnvironment] path
     * recompute in the same measure pass without swallowing the change.
     */
    fun syncNavigationBarBottomInset(
        insetPx: Int,
        isButtonNav: Boolean = KeyboardEnvironment.isButtonNavigation(view.context),
    ): Boolean {
        val sanitized = insetPx.coerceAtLeast(0)
        val changed = sanitized != navigationBarBottomInsetPx
        navigationBarBottomInsetPx = sanitized
        if (testEnvironmentOverride == null &&
            (changed || needsInsetOrNavRefresh(
                cachedIsButtonNav = environment.isButtonNavigation,
                cachedInsetPx = environment.navigationBarBottomInsetPx,
                latestIsButtonNav = isButtonNav,
                latestInsetPx = sanitized,
            ))
        ) {
            environmentDirty = true
            return true
        }
        return false
    }

    fun applyEnvironment(
        windowWidthPx: Int,
        windowLeftPx: Float,
        isButtonNav: Boolean? = null,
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
                isButtonNavigation = isButtonNav ?: KeyboardEnvironment.isButtonNavigation(view.context),
            )
        environmentDirty = false
        val effectiveBarVisible = view.suggestionBarVisible &&
            view.activePack.usesTopSuggestionBar(nextEnvironment)
        val isExtensionSynced = isCurrentExtensionSynced()
        if (nextEnvironment == environment &&
            cachedPackId == view.activePackId &&
            (view.isFullPageActive || (metrics.suggestionBarVisible == effectiveBarVisible && isExtensionSynced))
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
        val extension = view.activePackExtension
        extension?.onMetricsChanged(
            environment = environment,
            metrics = metrics,
            suggestionBarVisible = view.suggestionBarVisible,
            orientationChanged = orientationChanged,
        )
        cachedExtension = extension
        extensionSynced = true
        view.candidateLayouts.invalidate()
        if (view.stripMode == StripMode.QUICKTYPE) {
            view.candidateLayouts.prepareQuickType(
                metrics = metrics,
                suggestions = view.suggestions,
                previousSuggestions = view.quickTypeFade.previousSuggestions,
            )
        }
        view.candidates.onMetricsChanged()
        view.fullPageHost.onMetricsChanged(metrics)
        if (rebuildKeys) rebuildKeys()
    }

    fun markPackSynced() {
        cachedPackId = view.activePackId
        val extension = view.activePackExtension
        cachedExtension = extension
        extensionSynced = extension == null
    }

    private fun isCurrentExtensionSynced(): Boolean {
        val extension = view.activePackExtension
        return extension == null || (extensionSynced && cachedExtension === extension)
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
        view.activeAuxiliaryFacet?.syncAuxiliaryLayouts()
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


    fun matchesCachedEnvironment(
        windowWidthPx: Int,
        isButtonNav: Boolean = KeyboardEnvironment.isButtonNavigation(view.context),
        latestInsetPx: Int = view.currentBottomSystemBarInsetPx(isButtonNav),
    ): Boolean {
        if (environmentDirty) return false
        if (windowWidthPx != environment.windowWidthPx) return false
        if (cachedPackId != view.activePackId) return false
        val effectiveBarVisible = view.suggestionBarVisible && usesTopSuggestionBar
        if (!view.isFullPageActive && metrics.suggestionBarVisible != effectiveBarVisible) return false
        if (!view.isFullPageActive && !isCurrentExtensionSynced()) {
            return false
        }
        if (testEnvironmentOverride != null) return true
        // Navigation mode or bottom system-bar inset can change while the IME
        // window is hidden; always verify against the cached environment.
        if (needsInsetOrNavRefresh(
                cachedIsButtonNav = environment.isButtonNavigation,
                cachedInsetPx = environment.navigationBarBottomInsetPx,
                latestIsButtonNav = isButtonNav,
                latestInsetPx = latestInsetPx,
                recordedInsetPx = navigationBarBottomInsetPx,
            )
        ) {
            return false
        }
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
        else -> layoutFacet?.frameOverride?.totalHeightPx ?: metrics.totalHeightPx
    }

    /**
     * Never returns null inside the key area: a touch in the visual gap between
     * keys is assigned to the nearest key, so the whole key area is reachable.
     * The bottom accessory area and any pack-excluded auxiliary panel regions
     * never snap to surrounding keys.
     */
    fun findKey(x: Float, y: Float): KeyRect? {
        val facet = layoutFacet
        if (facet?.excludesKeyHitTest(x, y) == true) return null
        fullscreenBottomStripKeyAt(x, y)?.let { return it }
        val frame = facet?.frameOverride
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

    companion object {
        /**
         * Pure-JVM decision predicate shared by measure-pass cache validation
         * and `onApplyWindowInsets` updates: compares both the latest inset and
         * recorded inset against the cached [KeyboardEnvironment] snapshot so a
         * measure pass can never swallow an unapplied inset or nav-mode change.
         */
        internal fun needsInsetOrNavRefresh(
            cachedIsButtonNav: Boolean,
            cachedInsetPx: Int,
            latestIsButtonNav: Boolean,
            latestInsetPx: Int,
            recordedInsetPx: Int = latestInsetPx,
        ): Boolean =
            latestIsButtonNav != cachedIsButtonNav ||
                latestInsetPx.coerceAtLeast(0) != cachedInsetPx ||
                recordedInsetPx.coerceAtLeast(0) != cachedInsetPx
    }
}
