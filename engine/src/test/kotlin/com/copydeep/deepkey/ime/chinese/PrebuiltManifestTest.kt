package com.copydeep.deepkey.ime.chinese

import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the prebuilt rime asset against drifting from its source zip or the
 * librime version the APK ships. Regenerate with
 * `python tools/rime/prebuild-rime-ice.py --pull` whenever this fails.
 */
class PrebuiltManifestTest {

    private val assets = findFile(
        "src/main/assets/rime/prebuilt-manifest.properties",
        "../app/src/main/assets/rime/prebuilt-manifest.properties",
        "app/src/main/assets/rime/prebuilt-manifest.properties",
    )
    private val prebuilt = findFile(
        "src/main/assets/rime/rime-ice-prebuilt.zip",
        "../app/src/main/assets/rime/rime-ice-prebuilt.zip",
        "app/src/main/assets/rime/rime-ice-prebuilt.zip",
    )
    private val source = findFile(
        "../tools/rime/source/rime-ice.zip",
        "tools/rime/source/rime-ice.zip",
    )
    private val patch = findFile(
        "../tools/rime/rime_ice.custom.yaml",
        "tools/rime/rime_ice.custom.yaml",
    )
    private val t9Patch = findFile(
        "../tools/rime/t9.custom.yaml",
        "tools/rime/t9.custom.yaml",
    )
    private val buildScript = findFile(
        "../tools/rime/build_android.py",
        "tools/rime/build_android.py",
    )

    @Test
    fun manifestMatchesSourceAndLibrimeVersion() {
        val properties = Properties()
        assets.inputStream().use { properties.load(it) }

        assertEquals("1", properties.getProperty("format"))
        assertTrue(
            "assetVersion is missing",
            properties.getProperty("assetVersion").orEmpty().startsWith("rime-ice-prebuilt-"),
        )
        assertEquals(
            "sourceSha256 does not match tools/rime/source/rime-ice.zip",
            sha256(source),
            properties.getProperty("sourceSha256"),
        )
        assertEquals(
            "patchSha256 does not match tools/rime/rime_ice.custom.yaml",
            sha256(patch),
            properties.getProperty("patchSha256"),
        )
        assertEquals(
            "t9PatchSha256 does not match tools/rime/t9.custom.yaml",
            sha256(t9Patch),
            properties.getProperty("t9PatchSha256"),
        )

        val rimeTag = Regex("""^RIME_TAG\s*=\s*"([^"]+)"\s*$""", RegexOption.MULTILINE)
            .find(buildScript.readText())?.groupValues?.get(1)
            ?: error("RIME_TAG not found in ${buildScript.path}")
        assertEquals(
            "rimeVersion does not match tools/rime/build_android.py",
            rimeTag,
            properties.getProperty("rimeVersion"),
        )
    }

    @Test
    fun prebuiltZipContainsRuntimeFilesAndMatchesManifest() {
        val required = listOf(
            "build/default.yaml",
            "build/rime_ice.schema.yaml",
            "build/rime_ice.prism.bin",
            "build/rime_ice.table.bin",
            "build/rime_ice_exact.schema.yaml",
            "build/rime_ice_exact.prism.bin",
            "build/t9.schema.yaml",
            "build/t9.prism.bin",
            "build/t9_exact.schema.yaml",
            "build/t9_exact.prism.bin",
            "opencc/emoji.json",
            "en_dicts/cn_en.txt",
            "LICENSE",
            "manifest.properties",
        )
        val forbiddenPrefixes = listOf(
            "build/melt_eng.",
            "build/radical_pinyin.",
            "build/rime_ice_no_corr.",
            "build/rime_ice_exact_no_corr.",
            "en_dicts/en.",
            "en_dicts/en_ext.",
            "en_dicts/cn_en_",
        )
        ZipFile(prebuilt).use { zip ->
            required.forEach { name ->
                val entry = zip.getEntry(name)
                assertTrue("prebuilt zip is missing $name", entry != null)
                assertTrue("$name is empty", entry!!.size > 0L)
            }
            val unexpectedEntries = zip.entries().asSequence()
                .map { it.name }
                .filter { name -> forbiddenPrefixes.any { name.startsWith(it) } }
                .toList()
            assertTrue(
                "prebuilt zip contains pruned artifacts: $unexpectedEntries",
                unexpectedEntries.isEmpty(),
            )
            val payloadBytes = zip.entries().asSequence()
                .filter { !it.isDirectory && it.name != "manifest.properties" }
                .sumOf { it.size }
            val properties = Properties()
            assets.inputStream().use { properties.load(it) }
            assertEquals(
                "uncompressedBytes must describe the payload (manifest excluded)",
                properties.getProperty("uncompressedBytes"),
                payloadBytes.toString(),
            )
            val embedded = zip.getInputStream(zip.getEntry("manifest.properties"))
                .bufferedReader()
                .readText()
            assertEquals(
                "the manifest inside the zip must match the asset",
                assets.readText().replace("\r\n", "\n"),
                embedded.replace("\r\n", "\n"),
            )

            val compiledRimeIce = assertPatchApplied(zip, patch, "build/rime_ice.schema.yaml")
            val compiledRimeIceExact = assertPatchApplied(
                zip,
                patch,
                "build/rime_ice_exact.schema.yaml",
                excludeFuzz = true,
            )
            val compiledT9 = assertPatchApplied(zip, t9Patch, "build/t9.schema.yaml")
            val compiledT9Exact = assertPatchApplied(
                zip,
                t9Patch,
                "build/t9_exact.schema.yaml",
                excludeFuzz = true,
            )
            val leakedFuzzyRule = "derive/([tl])eng$/$1en/"
            val prunedUpstreamRules = listOf(
                "derive/([zcs])h([aeiu])$/$1$2h/",
                "derive/([rtypsdghklzcbnm])ao$/$1oa/",
                "derive/([rtysdghklzcn])ong$/$1ogn/",
                "derive/(.+)ong$/$1on/",
                "derive/([rtsdghkzc])o(u|ng)$/$1o/",
                "derive/([qwrtypsdfghjklzxcbnm])([aeio])ng$/$1ng/",
            )
            for ((label, text) in listOf(
                "build/rime_ice.schema.yaml" to compiledRimeIce,
                "build/rime_ice_exact.schema.yaml" to compiledRimeIceExact,
            )) {
                assertFalse(
                    "prebuilt $label must not contain leaked fuzzy rule $leakedFuzzyRule",
                    text.contains(leakedFuzzyRule),
                )
                for (marker in prunedUpstreamRules) {
                    assertFalse(
                        "prebuilt $label must not contain pruned upstream rule $marker",
                        text.contains(marker),
                    )
                }
            }
            for ((label, text) in listOf(
                "build/rime_ice_exact.schema.yaml" to compiledRimeIceExact,
                "build/t9_exact.schema.yaml" to compiledT9Exact,
            )) {
                assertFalse("prebuilt $label must not contain fuzz/ rules", text.contains("fuzz/"))
            }
            assertFalse(
                "prebuilt build/t9.schema.yaml still references unavailable t9_processor",
                compiledT9.contains("t9_processor"),
            )
            assertFalse(
                "prebuilt build/t9_exact.schema.yaml still references unavailable t9_processor",
                compiledT9Exact.contains("t9_processor"),
            )
            for (token in listOf("melt_eng", "radical_pinyin", "radical_lookup")) {
                for ((label, text) in listOf(
                    "build/rime_ice.schema.yaml" to compiledRimeIce,
                    "build/rime_ice_exact.schema.yaml" to compiledRimeIceExact,
                    "build/t9.schema.yaml" to compiledT9,
                    "build/t9_exact.schema.yaml" to compiledT9Exact,
                )) {
                    assertFalse(
                        "prebuilt $label still references pruned $token",
                        text.contains(token),
                    )
                }
            }
        }
    }

    private fun assertPatchApplied(
        zip: ZipFile,
        patchFile: File,
        schemaEntry: String,
        excludeFuzz: Boolean = false,
    ): String {
        val patchRules = patchFile.readLines()
            .map { it.trim() }
            .filter { it.startsWith("- ") }
            .map { it.removePrefix("- ").substringBefore('#').trim() }
            .filter { it.isNotEmpty() && (!excludeFuzz || !it.startsWith("fuzz/")) }
        assertTrue("expected patch rules in ${patchFile.path}", patchRules.isNotEmpty())
        val compiledSchema = zip.getInputStream(zip.getEntry(schemaEntry))
            .bufferedReader()
            .readText()
        patchRules.forEach { rule ->
            assertTrue(
                "prebuilt $schemaEntry is missing patched rule: $rule",
                compiledSchema.contains(rule),
            )
        }
        return compiledSchema
    }

    private fun findFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull { it.isFile }
            ?: error(
                "could not find any of ${candidates.toList()} " +
                    "(working dir: ${File(".").absolutePath})",
            )

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
