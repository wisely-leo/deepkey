package com.copydeep.deepkey.keyboard

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Golden snapshot of every metric field and every key rectangle for the
 * portrait and landscape layouts. The orientation style split must be
 * behaviour-preserving, so this test must keep passing without changing the
 * baseline file. Update the baseline only for an intentional visual change.
 */
class KeyboardGeometrySnapshotTest {

    private data class Scenario(
        val name: String,
        val widthPx: Int,
        val density: Float,
        val barVisible: Boolean,
        val landscape: Boolean,
        val screenWidthPx: Int = widthPx,
        val viewLeftPx: Float = 0f,
    )

    private val scenarios = listOf(
        Scenario("portrait-1272x3.5-bar-off", 1272, 3.5f, false, false),
        Scenario("portrait-1272x3.5-bar-on", 1272, 3.5f, true, false),
        Scenario("portrait-1080x3.0-bar-on", 1080, 3.0f, true, false),
        Scenario("portrait-1440x3.5-bar-on", 1440, 3.5f, true, false),
        Scenario("landscape-2800x3.5-bar-off", 2800, 3.5f, false, true),
        Scenario("landscape-2800x3.5-bar-on", 2800, 3.5f, true, true),
        Scenario(
            "landscape-2659x3.5-cutout-bar-on",
            2659,
            3.5f,
            true,
            true,
            screenWidthPx = 2800,
            viewLeftPx = 141f,
        ),
        Scenario("landscape-2400x3.0-bar-on", 2400, 3.0f, true, true),
    )

    @Test
    fun keyboardGeometryMatchesBaseline() {
        val actual = snapshot()
        if (System.getenv("UPDATE_KEYBOARD_BASELINE") == "1") {
            java.io.File("src/test/resources/keyboard-baseline.txt").writeText(actual)
            return
        }
        val expected = readBaseline()
        assertEquals(
            "Keyboard geometry changed. If this is intentional, regenerate " +
                "app/src/test/resources/keyboard-baseline.txt with " +
                "UPDATE_KEYBOARD_BASELINE=1.",
            expected,
            actual,
        )
    }

    private fun readBaseline(): String {
        val stream = javaClass.getResourceAsStream("/keyboard-baseline.txt")
        assertNotNull("missing /keyboard-baseline.txt", stream)
        return stream!!.bufferedReader().use { it.readText() }
    }

    private fun snapshot(): String = buildString {
        for (scenario in scenarios) {
            val metrics = KeyboardMetrics.compute(
                widthPx = scenario.widthPx,
                density = scenario.density,
                suggestionBarVisible = scenario.barVisible,
                landscape = scenario.landscape,
                viewLeftPx = scenario.viewLeftPx,
                screenWidthPx = scenario.screenWidthPx,
            )
            appendLine("[metrics ${scenario.name}]")
            appendMetrics(metrics)
            for (plane in Plane.entries) {
                for (mode in InputMode.entries) {
                    appendLine("[keys ${scenario.name} ${plane.name} ${mode.name}]")
                    appendKeys(metrics, plane, mode, scenario.landscape)
                }
            }
        }
    }

    private fun StringBuilder.appendMetrics(metrics: KeyboardMetrics) {
        val values = linkedMapOf<String, Float>(
            "widthPx" to metrics.widthPx.toFloat(),
            "density" to metrics.density,
            "screenWidthPx" to metrics.screenWidthPx.toFloat(),
            "viewLeftPx" to metrics.viewLeftPx,
            "contentLeftPx" to metrics.contentLeftPx,
            "contentWidthPx" to metrics.contentWidthPx,
            "scaleX" to metrics.scaleX,
            "scaleY" to metrics.scaleY,
            "totalHeightPx" to metrics.totalHeightPx.toFloat(),
            "topPaddingPx" to metrics.topPaddingPx,
            "suggestionBarHeightPx" to metrics.suggestionBarHeightPx,
            "suggestionFontSizePx" to metrics.suggestionFontSizePx,
            "chineseCandidateFontSizePx" to metrics.chineseCandidateFontSizePx,
            "keyAreaTopPx" to metrics.keyAreaTopPx,
            "keyAreaHeightPx" to metrics.keyAreaHeightPx,
            "bottomAreaTopPx" to metrics.bottomAreaTopPx,
            "bottomAreaHeightPx" to metrics.bottomAreaHeightPx,
            "keyHeightPx" to metrics.keyHeightPx,
            "rowPitchPx" to metrics.rowPitchPx,
            "fontSizePx" to metrics.fontSizePx,
            "specialFontSizePx" to metrics.specialFontSizePx,
            "calloutFontSizePx" to metrics.calloutFontSizePx,
            "appearance.visualPtPx" to metrics.appearance.visualPtPx,
            "appearance.cap.cornerExtentPx" to metrics.appearance.cap.cornerExtentPx,
            "appearance.cap.shadowOffsetPx" to metrics.appearance.cap.shadowOffsetPx,
            "appearance.cap.labelInsetPx" to metrics.appearance.cap.labelInsetPx,
            "appearance.callout.overhangPx" to metrics.appearance.callout.overhangPx,
            "appearance.callout.aboveKeyPx" to metrics.appearance.callout.aboveKeyPx,
            "appearance.callout.topCornerExtentPx" to metrics.appearance.callout.topCornerExtentPx,
            "appearance.callout.centerNeckHeightPx" to metrics.appearance.callout.centerNeckHeightPx,
            "appearance.elevation.ambientShadowRadiusPx" to
                metrics.appearance.elevation.ambientShadowRadiusPx,
            "appearance.elevation.contactShadowRadiusPx" to
                metrics.appearance.elevation.contactShadowRadiusPx,
            "appearance.elevation.shadowPaddingPx" to metrics.appearance.elevation.shadowPaddingPx,
            "appearance.accentBar.bodyHeightPx" to metrics.appearance.accentBar.bodyHeightPx,
            "appearance.accentBar.taperHeightPx" to metrics.appearance.accentBar.taperHeightPx,
            "appearance.accentBar.aboveKeyPx" to metrics.appearance.accentBar.aboveKeyPx,
            "appearance.accentBar.overhangPx" to metrics.appearance.accentBar.overhangPx,
            "appearance.accentBar.cornerExtentPx" to metrics.appearance.accentBar.cornerExtentPx,
            "appearance.accentBar.highlightHeightPx" to
                metrics.appearance.accentBar.highlightHeightPx,
            "appearance.accentBar.highlightTopInsetPx" to
                metrics.appearance.accentBar.highlightTopInsetPx,
            "appearance.accentBar.highlightCornerExtentPx" to
                metrics.appearance.accentBar.highlightCornerExtentPx,
            "appearance.accentBar.normalCellGapPx" to metrics.appearance.accentBar.normalCellGapPx,
            "appearance.accentBar.compactPillWidthPx" to
                metrics.appearance.accentBar.compactPillWidthPx,
            "appearance.accentBar.compactCellPitchPx" to
                metrics.appearance.accentBar.compactCellPitchPx,
            "appearance.accentBar.fontSizePx" to metrics.appearance.accentBar.fontSizePx,
            "appearance.candidateHighlight.cornerExtentPx" to
                metrics.appearance.candidateHighlight.cornerExtentPx,
            "appearance.languageMenu.widthPx" to metrics.appearance.languageMenu.widthPx,
            "appearance.languageMenu.rowHeightPx" to metrics.appearance.languageMenu.rowHeightPx,
            "appearance.languageMenu.gapPx" to metrics.appearance.languageMenu.gapPx,
            "appearance.languageMenu.cardCornerExtentPx" to
                metrics.appearance.languageMenu.cardCornerExtentPx,
            "appearance.languageMenu.selectionCornerExtentPx" to
                metrics.appearance.languageMenu.selectionCornerExtentPx,
            "appearance.icons.shiftWidthPx" to metrics.appearance.icons.shiftWidthPx,
            "appearance.icons.shiftHeightPx" to metrics.appearance.icons.shiftHeightPx,
            "appearance.icons.shiftStrokePx" to metrics.appearance.icons.shiftStrokePx,
            "appearance.icons.deleteWidthPx" to metrics.appearance.icons.deleteWidthPx,
            "appearance.icons.deleteHeightPx" to metrics.appearance.icons.deleteHeightPx,
            "appearance.icons.deleteStrokePx" to metrics.appearance.icons.deleteStrokePx,
            "appearance.icons.globeDiameterPx" to metrics.appearance.icons.globeDiameterPx,
            "appearance.icons.globeStrokePx" to metrics.appearance.icons.globeStrokePx,
            "strip.leftInsetPx" to metrics.strip.leftInsetPx,
            "strip.cellPaddingPx" to metrics.strip.cellPaddingPx,
            "strip.gapPx" to metrics.strip.gapPx,
            "strip.selectedInsetPx" to metrics.strip.selectedInsetPx,
            "strip.expandWidthPx" to metrics.strip.expandWidthPx,
            "strip.chevronHalfSizePx" to metrics.strip.chevronHalfSizePx,
            "strip.chevronStrokePx" to metrics.strip.chevronStrokePx,
            "strip.quickTypeTextInsetPx" to metrics.strip.quickTypeTextInsetPx,
            "strip.quickTypeDividerWidthPx" to metrics.strip.quickTypeDividerWidthPx,
            "strip.quickTypeDividerHeightRatio" to metrics.strip.quickTypeDividerHeightRatio,
            "panel.rowHeightPx" to metrics.panel.rowHeightPx,
            "panel.columns" to metrics.panel.columns.toFloat(),
            "panel.leftInsetPx" to metrics.panel.leftInsetPx,
            "panel.contentInsetPx" to metrics.panel.contentInsetPx,
            "panel.itemGapPx" to metrics.panel.itemGapPx,
            "panel.cellPaddingPx" to metrics.panel.cellPaddingPx,
            "panel.textInsetPx" to metrics.panel.textInsetPx,
            "panel.selectionTextMarginPx" to metrics.panel.selectionTextMarginPx,
            "panel.dividerWidthPx" to metrics.panel.dividerWidthPx,
            "panel.selectedInsetPx" to metrics.panel.selectedInsetPx,
            "panel.selectedGapYPx" to metrics.panel.selectedGapYPx,
            "panel.selectedGapYMaxFactor" to metrics.panel.selectedGapYMaxFactor,
            "panel.chevronPressedSizePx" to metrics.panel.chevronPressedSizePx,
        )
        appendLine("isLandscape=${metrics.isLandscape}")
        appendLine("suggestionBarVisible=${metrics.suggestionBarVisible}")
        appendLine("appearance.callout.constrainToContent=${metrics.appearance.callout.constrainToContent}")
        appendLine("appearance.callout.flatEdge=${metrics.appearance.callout.flatEdge}")
        for ((name, value) in values) {
            appendLine("$name=${String.format(Locale.US, "%.3f", value)}")
        }
    }

    private fun StringBuilder.appendKeys(
        metrics: KeyboardMetrics,
        plane: Plane,
        mode: InputMode,
        landscape: Boolean,
    ) {
        for (row in KeyboardLayout.rows(plane, mode, landscape)) {
            for (key in row) {
                val left = metrics.contentLeftPx + key.xRef * metrics.scaleX
                val right = metrics.contentLeftPx +
                    (key.xRef + key.widthRef) * metrics.scaleX
                val top = metrics.keyAreaTopPx + key.row * metrics.rowPitchPx
                val bottom = top + metrics.keyHeightPx
                appendLine(
                    "${key.id}=${String.format(Locale.US, "%.3f", left)}," +
                        "${String.format(Locale.US, "%.3f", top)}," +
                        "${String.format(Locale.US, "%.3f", right)}," +
                        "${String.format(Locale.US, "%.3f", bottom)}",
                )
            }
        }
    }
}
