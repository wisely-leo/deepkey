package com.copydeep.deepkey.keyboard.pack

import com.copydeep.deepkey.core.model.KeyPageId
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.model.KeyboardPackDescriptor
import com.copydeep.deepkey.core.model.KeyboardPackId
import com.copydeep.deepkey.core.spi.KeyboardFieldConfig
import com.copydeep.deepkey.core.spi.PageSwitchRequest
import com.copydeep.deepkey.keyboard.KeyRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostKeyboardPackRegistryTest {

    private class StubPack(
        override val id: KeyboardPackId,
        override val group: String,
        override val capabilities: KeyboardCapabilities,
    ) : HostKeyboardPack {
        override val defaultPageId: KeyPageId = KeyPageId.LETTERS
        override val pages: Set<KeyPageId> = setOf(KeyPageId.LETTERS)

        override fun resolveInitialPage(fieldConfig: KeyboardFieldConfig): KeyPageId = KeyPageId.LETTERS
        override fun resolvePageSwitch(current: KeyPageId, request: PageSwitchRequest): KeyPageId? = null
        override fun buildKeyRects(
            pageId: KeyPageId,
            context: HostPageBuildContext,
            extension: PackSurfaceExtension?,
        ): List<KeyRect> = emptyList()
    }

    @Test
    fun registryDeduplicatesPacksAndExposesCoreRegistry() {
        val en = StubPack(
            id = KeyboardPackId.EN_QWERTY,
            group = KeyboardPackDescriptor.GROUP_ENGLISH,
            capabilities = KeyboardCapabilities(
                isAsciiSafe = true,
                supportsAutoCaps = true,
                usesComposingEngine = false,
                preferredLanguageTag = "en",
            ),
        )
        val zh = StubPack(
            id = KeyboardPackId.ZH_QWERTY,
            group = KeyboardPackDescriptor.GROUP_ZH_CN,
            capabilities = KeyboardCapabilities(
                isAsciiSafe = false,
                supportsAutoCaps = false,
                usesComposingEngine = true,
                preferredLanguageTag = "zh",
            ),
        )
        val registry = HostKeyboardPackRegistry(listOf(en, zh, en))

        assertEquals(2, registry.packs.size)
        assertTrue(registry.contains(KeyboardPackId.EN_QWERTY))
        assertTrue(registry.contains(KeyboardPackId.ZH_QWERTY))
        assertFalse(registry.contains(KeyboardPackId.ZH_T9))
        assertEquals(en, registry.defaultPack())
        assertEquals(zh, registry.requirePack(KeyboardPackId.ZH_QWERTY))
        assertNull(registry.packOf(KeyboardPackId.ZH_T9))
        assertEquals(KeyboardPackId.EN_QWERTY, registry.coreRegistry.fallbackSafePackId())
    }

    @Test
    fun packSurfaceExtensionComposesAllOptionalFacetsWithNoOpDefaults() {
        val ext: PackSurfaceExtension = object : PackSurfaceExtension {}
        val layoutFacet: PackLayoutFacet = ext
        val auxFacet: PackAuxiliaryPanelFacet = ext
        val gridFacet: PackGridGestureFacet = ext
        val renderFacet: PackRenderFacet = ext

        assertNull(layoutFacet.frameOverride)
        assertFalse(layoutFacet.isGridPageActive)
        assertFalse(layoutFacet.excludesKeyHitTest(0f, 0f))
        assertFalse(auxFacet.onPackStripCandidateSelected("x"))
        assertFalse(gridFacet.isCrossPopupActive)
        assertFalse(gridFacet.isCrossPopupActiveFor(0))
        assertFalse(renderFacet.isKeyHighlighted("a"))
    }
}
