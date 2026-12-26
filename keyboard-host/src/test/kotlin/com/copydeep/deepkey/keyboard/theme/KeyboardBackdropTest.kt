package com.copydeep.deepkey.keyboard.theme

import com.copydeep.deepkey.keyboard.style.BlurBackend
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import com.copydeep.deepkey.keyboard.style.QuickPasteStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardBackdropTest {

    private fun settings(
        enabled: Boolean = true,
        backend: BlurBackend = BlurBackend.AUTO,
        quickPaste: QuickPasteStyle = QuickPasteStyle.CAPSULE,
    ) = KeyboardSettings(
        backdropBlurEnabled = enabled,
        blurBackend = backend,
        quickPasteStyle = quickPaste,
    )

    @Test
    fun blurOffNeverResolvesBackend() {
        for (backend in BlurBackend.entries) {
            val off = settings(enabled = false, backend = backend)
            assertNull(
                KeyboardBackdrop.resolveBackend(off, colorOSSupported = true, nativeSupported = true),
            )
        }
    }

    @Test
    fun autoPrefersColorOSWhenBothBackendsAreAvailable() {
        assertEquals(
            KeyboardBackdrop.Backend.COLOROS,
            KeyboardBackdrop.resolveBackend(settings(), colorOSSupported = true, nativeSupported = true),
        )
    }

    @Test
    fun autoFallsBackToNativeWindowOnlyWithoutColorOS() {
        assertEquals(
            KeyboardBackdrop.Backend.NATIVE_WINDOW,
            KeyboardBackdrop.resolveBackend(settings(), colorOSSupported = false, nativeSupported = true),
        )
        assertNull(
            KeyboardBackdrop.resolveBackend(settings(), colorOSSupported = false, nativeSupported = false),
        )
    }

    @Test
    fun explicitChoiceIsHonouredWhenSupported() {
        assertEquals(
            KeyboardBackdrop.Backend.NATIVE_WINDOW,
            KeyboardBackdrop.resolveBackend(
                settings(backend = BlurBackend.NATIVE_WINDOW),
                colorOSSupported = true,
                nativeSupported = true,
            ),
        )
        assertEquals(
            KeyboardBackdrop.Backend.COLOROS,
            KeyboardBackdrop.resolveBackend(
                settings(backend = BlurBackend.COLOROS),
                colorOSSupported = true,
                nativeSupported = true,
            ),
        )
    }

    @Test
    fun explicitChoiceResolvesToNothingWhenUnsupported() {
        assertNull(
            KeyboardBackdrop.resolveBackend(
                settings(backend = BlurBackend.NATIVE_WINDOW),
                colorOSSupported = true,
                nativeSupported = false,
            ),
        )
        assertNull(
            KeyboardBackdrop.resolveBackend(
                settings(backend = BlurBackend.COLOROS),
                colorOSSupported = false,
                nativeSupported = true,
            ),
        )
    }

    @Test
    fun nativeWindowBlurForcesCandidateStripQuickPaste() {
        val explicitNative = settings(backend = BlurBackend.NATIVE_WINDOW, quickPaste = QuickPasteStyle.CAPSULE)
        assertEquals(
            QuickPasteStyle.CANDIDATE_STRIP,
            KeyboardBackdrop.effectiveQuickPasteStyle(
                explicitNative,
                colorOSSupported = true,
                nativeSupported = true,
            ),
        )
        // AUTO resolves to the native window blur when ColorOS is absent.
        assertEquals(
            QuickPasteStyle.CANDIDATE_STRIP,
            KeyboardBackdrop.effectiveQuickPasteStyle(
                settings(quickPaste = QuickPasteStyle.CAPSULE),
                colorOSSupported = false,
                nativeSupported = true,
            ),
        )
    }

    @Test
    fun colorOSBlurAndBlurOffKeepTheChosenQuickPasteStyle() {
        assertEquals(
            QuickPasteStyle.CAPSULE,
            KeyboardBackdrop.effectiveQuickPasteStyle(
                settings(backend = BlurBackend.COLOROS, quickPaste = QuickPasteStyle.CAPSULE),
                colorOSSupported = true,
                nativeSupported = true,
            ),
        )
        assertEquals(
            QuickPasteStyle.CAPSULE,
            KeyboardBackdrop.effectiveQuickPasteStyle(
                settings(quickPaste = QuickPasteStyle.CAPSULE),
                colorOSSupported = true,
                nativeSupported = true,
            ),
        )
        // Blur off never forces the strip, even with the native backend saved.
        assertEquals(
            QuickPasteStyle.CAPSULE,
            KeyboardBackdrop.effectiveQuickPasteStyle(
                settings(
                    enabled = false,
                    backend = BlurBackend.NATIVE_WINDOW,
                    quickPaste = QuickPasteStyle.CAPSULE,
                ),
                colorOSSupported = true,
                nativeSupported = true,
            ),
        )
        // An explicit candidate strip stays as is in every combination.
        assertEquals(
            QuickPasteStyle.CANDIDATE_STRIP,
            KeyboardBackdrop.effectiveQuickPasteStyle(
                settings(backend = BlurBackend.COLOROS, quickPaste = QuickPasteStyle.CANDIDATE_STRIP),
                colorOSSupported = true,
                nativeSupported = true,
            ),
        )
    }

    @Test
    fun scrimKeepsColorAndReplacesAlpha() {
        assertEquals(0xB4FFFFFF.toInt(), KeyboardBackdrop.scrim(0xFFFFFFFF.toInt()))
        assertEquals(0xB4123456.toInt(), KeyboardBackdrop.scrim(0xFF123456.toInt()))
        assertEquals(0x00ABCDEF, KeyboardBackdrop.withAlpha(0xFFABCDEF.toInt(), 0))
        assertEquals(0xFFABCDEF.toInt(), KeyboardBackdrop.withAlpha(0xFFABCDEF.toInt(), 255))
    }
}
