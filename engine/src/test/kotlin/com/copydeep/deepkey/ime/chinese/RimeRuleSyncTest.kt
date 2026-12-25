package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.ChineseSchema

import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards against rule drift between Rime YAML algebra rules
 * (`tools/rime/rime_ice.custom.yaml` + compiled `build/rime_ice.schema.yaml`)
 * and Kotlin's [PinyinCorrectionPlanner].
 */
class RimeRuleSyncTest {

    private val customPatch = findFile(
        "../tools/rime/rime_ice.custom.yaml",
        "tools/rime/rime_ice.custom.yaml",
    )
    private val prebuiltZip = findFile(
        "src/main/assets/rime/rime-ice-prebuilt.zip",
        "../app/src/main/assets/rime/rime-ice-prebuilt.zip",
        "app/src/main/assets/rime/rime-ice-prebuilt.zip",
    )

    @Test
    fun customPatchFuzzyRulesMatchKotlinPlannerExpectations() {
        val patchFuzzRules = customPatch.readLines()
            .map { it.trim() }
            .filter { it.startsWith("- fuzz/") }
            .map { it.removePrefix("- ").substringBefore('#').trim() }
            .toSet()

        val expectedFuzzRules = setOf(
            "fuzz/^([zcs])h/\$1/",
            "fuzz/^([zcs])([^h])/\$1h\$2/",
            "fuzz/en\$/eng/",
            "fuzz/eng\$/en/",
            "fuzz/in\$/ing/",
            "fuzz/ing\$/in/",
        )
        assertEquals(
            "rime_ice.custom.yaml fuzz rules changed; update PinyinCorrectionPlanner.FUZZY_STANDARD_SYLLABLES in lockstep",
            expectedFuzzRules,
            patchFuzzRules,
        )

        // Verify representative spellings from every fuzzy pair pass without interference.
        val fuzzySamples = listOf(
            "zongguo",   // zh -> z
            "zhege",     // baseline
            "shuan",     // sh
            "suang",     // sh -> s
            "shenme",    // en
            "shengme",   // en -> eng
            "lenfeng",   // eng -> en (leng -> len)
            "jingtian",  // in -> ing
            "dintian",   // ing -> in (ding -> din)
        )
        for (sample in fuzzySamples) {
            assertNull(
                "fuzzy sample '$sample' must not be hijacked when fuzzyPinyin=true",
                PinyinCorrectionPlanner.plan(sample, fuzzyPinyin = true),
            )
        }
    }

    @Test
    fun compiledQwertyAlgebraContainsOnlyCanonicalAndFuzzyRules() {
        val expectedExactAlgebra = listOf(
            "erase/^hm\$/",
            "erase/^m\$/",
            "erase/^n\$/",
            "erase/^ng\$/",
            "abbrev/^([a-z]).+\$/\$1/",
            "abbrev/^([zcs]h).+\$/\$1/",
            "derive/^([nl])ve\$/\$1ue/",
            "derive/^([jqxy])u/\$1v/",
            "derive/^([nl])ue\$/\$1ve/",
            "derive/^([jqxy])v/\$1u/",
        )
        val expectedFuzzyAlgebra = listOf(
            "fuzz/^([zcs])h/\$1/",
            "fuzz/^([zcs])([^h])/\$1h\$2/",
            "fuzz/en\$/eng/",
            "fuzz/eng\$/en/",
            "fuzz/in\$/ing/",
            "fuzz/ing\$/in/",
        ) + expectedExactAlgebra

        ZipFile(prebuiltZip).use { zip ->
            assertEquals(
                "build/rime_ice.schema.yaml algebra drifted from expected clean fuzzy rules",
                expectedFuzzyAlgebra,
                readCompiledAlgebra(zip, "build/rime_ice.schema.yaml"),
            )
            assertEquals(
                "build/rime_ice_exact.schema.yaml algebra drifted from expected clean exact rules",
                expectedExactAlgebra,
                readCompiledAlgebra(zip, "build/rime_ice_exact.schema.yaml"),
            )
        }
    }

    @Test
    fun prebuiltZipContainsAllRequiredRuntimeAndFourSchemaFiles() {
        val entries = ZipFile(prebuiltZip).use { zip ->
            zip.entries().asSequence().map { it.name }.toSet()
        }
        val expectedSchemaIds = buildSet {
            for (schema in ChineseSchema.entries) {
                for (fuzzy in listOf(true, false)) {
                    add(schema.resolveSchemaId(fuzzy))
                }
            }
        }
        assertEquals(4, expectedSchemaIds.size)
        for (id in expectedSchemaIds) {
            assertTrue("missing build/$id.prism.bin", "build/$id.prism.bin" in entries)
            assertTrue("missing build/$id.schema.yaml", "build/$id.schema.yaml" in entries)
        }
        assertTrue("missing build/rime_ice.reverse.bin", "build/rime_ice.reverse.bin" in entries)
        assertTrue("missing opencc/emoji.txt", "opencc/emoji.txt" in entries)
    }

    private fun readCompiledAlgebra(zip: ZipFile, entryName: String): List<String> {
        val entry = zip.getEntry(entryName)
        requireNotNull(entry) { "missing $entryName in prebuilt zip" }
        val lines = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).readLines()
        val out = ArrayList<String>()
        var inAlgebra = false
        for (line in lines) {
            if (line.startsWith("  algebra:")) {
                inAlgebra = true
                continue
            }
            if (inAlgebra) {
                if (line.startsWith("    - ")) {
                    out += line.trim().removePrefix("- ").trim().trim('"', '\'')
                } else if (line.isNotBlank() && !line.startsWith("    ")) {
                    break
                }
            }
        }
        return out
    }

    private fun findFile(vararg candidates: String): File {
        for (path in candidates) {
            val file = File(path)
            if (file.isFile) return file
        }
        error("could not locate required file; tried: ${candidates.joinToString()}")
    }
}
