package com.copydeep.deepkey.ime.chinese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile

/**
 * Guards the prebuilt rime asset against drifting from its source zip or the
 * librime version the APK ships. Regenerate with
 * `python tools/rime/prebuild-rime-ice.py --pull` whenever this fails.
 */
class PrebuiltManifestTest {

    private val assets = findFile(
        "src/main/assets/rime/prebuilt-manifest.properties",
        "app/src/main/assets/rime/prebuilt-manifest.properties",
    )
    private val prebuilt = findFile(
        "src/main/assets/rime/rime-ice-prebuilt.zip",
        "app/src/main/assets/rime/rime-ice-prebuilt.zip",
    )
    private val source = findFile(
        "../tools/rime/source/rime-ice.zip",
        "tools/rime/source/rime-ice.zip",
    )
    private val buildScript = findFile(
        "../tools/rime/build-android.sh",
        "tools/rime/build-android.sh",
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

        val rimeTag = Regex("^RIME_TAG=(\\S+)\\s*$", RegexOption.MULTILINE)
            .find(buildScript.readText())?.groupValues?.get(1)
            ?: error("RIME_TAG not found in ${buildScript.path}")
        assertEquals(
            "rimeVersion does not match tools/rime/build-android.sh",
            rimeTag,
            properties.getProperty("rimeVersion"),
        )
    }

    @Test
    fun prebuiltZipContainsRuntimeFilesAndMatchesManifest() {
        val required = listOf(
            "build/default.yaml",
            "build/rime_ice.schema.yaml",
            "build/rime_ice.table.bin",
            "build/melt_eng.schema.yaml",
            "build/radical_pinyin.schema.yaml",
            "opencc/emoji.json",
            "en_dicts/cn_en.txt",
            "LICENSE",
            "manifest.properties",
        )
        ZipFile(prebuilt).use { zip ->
            required.forEach { name ->
                val entry = zip.getEntry(name)
                assertTrue("prebuilt zip is missing $name", entry != null)
                assertTrue("$name is empty", entry!!.size > 0L)
            }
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
        }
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
