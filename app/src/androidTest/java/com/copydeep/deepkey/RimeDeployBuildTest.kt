package com.copydeep.deepkey

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.chinese.RimeNative
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regenerates a prebuilt tree from the rime-ice source zip. The app no longer
 * deploys at runtime, so this test is the supported way to produce a new
 * `build/` directory when the source or librime version changes.
 *
 * Push the source zip and schema patches to the app's external files dir, run
 * this test, then run `python tools/rime/prebuild-rime-ice.py --pull`:
 *
 *   adb push tools/rime/source/rime-ice.zip \
 *     /sdcard/Android/data/com.copydeep.deepkey/files/rime-ice.zip
 *   adb push tools/rime/rime_ice.custom.yaml \
 *     /sdcard/Android/data/com.copydeep.deepkey/files/rime_ice.custom.yaml
 *   adb push tools/rime/t9.custom.yaml \
 *     /sdcard/Android/data/com.copydeep.deepkey/files/t9.custom.yaml
 *   gradle :app:connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.class=com.copydeep.deepkey.RimeDeployBuildTest
 *
 * The test is skipped in normal runs when the zip is not present.
 */
@RunWith(AndroidJUnit4::class)
class RimeDeployBuildTest {

    private lateinit var context: Context
    private lateinit var root: File

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(context.cacheDir, "rime-deploy").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        RimeNative.nativeStop()
    }

    @Test
    fun deploySourceForPrebuild() {
        val external = context.getExternalFilesDir(null) ?: context.filesDir
        val source = File(external, "rime-ice.zip")
        if (!source.isFile) {
            // Regular test runs do not have the source zip; this test is only
            // used when regenerating the prebuilt tree.
            println("rime-ice.zip not pushed to ${source.path}; skipping prebuild deploy")
            return
        }

        val shared = File(root, "shared").apply { mkdirs() }
        val user = File(root, "user").apply { mkdirs() }
        extract(source, shared)

        val patch = File(external, "rime_ice.custom.yaml")
        assertTrue(
            "rime_ice.custom.yaml must be pushed alongside rime-ice.zip (${patch.path})",
            patch.isFile,
        )
        patch.copyTo(File(user, "rime_ice.custom.yaml"), overwrite = true)

        val t9Patch = File(external, "t9.custom.yaml")
        assertTrue(
            "t9.custom.yaml must be pushed alongside rime-ice.zip (${t9Patch.path})",
            t9Patch.isFile,
        )
        t9Patch.copyTo(File(user, "t9.custom.yaml"), overwrite = true)

        // Derive exact (fuzzy=off) schemas for QWERTY and T9 from the raw
        // upstream schemas (never via __include of deployed schemas). All 4
        // prisms share `rime_ice.table.bin` and `rime_ice.userdb`.
        val baseQwertySchema = File(shared, "rime_ice.schema.yaml")
        writeDerivedSchemaFromUpstream(
            source = baseQwertySchema,
            target = File(shared, "rime_ice_exact.schema.yaml"),
            oldSchemaId = "rime_ice",
            newSchemaId = "rime_ice_exact",
        )
        writeDerivedSchemaFromUpstream(
            source = File(shared, "t9.schema.yaml"),
            target = File(shared, "t9_exact.schema.yaml"),
            oldSchemaId = "t9",
            newSchemaId = "t9_exact",
            includeReplacement = "rime_ice.schema.yaml:/" to "rime_ice_exact.schema.yaml:/",
        )
        val exactPatch = File(user, "rime_ice_exact.custom.yaml").apply {
            writeText(deriveExactPatch(patch.readText(), prismId = "rime_ice_exact"))
        }
        val t9ExactPatch = File(user, "t9_exact.custom.yaml").apply {
            writeText(deriveExactPatch(t9Patch.readText(), prismId = "t9_exact"))
        }

        RimeNative.nativeBeginDeploy(shared.path, user.path, "prebuild")
        assertTrue(
            "default.yaml deploy failed",
            RimeNative.nativeDeployConfig("default.yaml", "config_version"),
        )
        for (name in listOf(
            "rime_ice.schema.yaml",
            "rime_ice_exact.schema.yaml",
            "t9.schema.yaml",
            "t9_exact.schema.yaml",
        )) {
            val schema = File(shared, name)
            assertTrue("missing $name in deploy shared dir", schema.isFile)
            assertTrue(
                "$name deploy failed",
                RimeNative.nativeDeploySchema(schema.path),
            )
        }
        for (artifact in listOf(
            "build/rime_ice.table.bin",
            "build/rime_ice.prism.bin",
            "build/rime_ice_exact.prism.bin",
            "build/t9.prism.bin",
            "build/t9_exact.prism.bin",
        )) {
            assertTrue("deploy did not produce $artifact", File(user, artifact).isFile)
        }
        val compiledRimeIce = assertPatchApplied(patch, File(user, "build/rime_ice.schema.yaml"))
        val compiledRimeIceExact = assertPatchApplied(exactPatch, File(user, "build/rime_ice_exact.schema.yaml"))
        val compiledT9 = assertPatchApplied(t9Patch, File(user, "build/t9.schema.yaml"))
        val compiledT9Exact = assertPatchApplied(t9ExactPatch, File(user, "build/t9_exact.schema.yaml"))

        for ((label, text) in listOf(
            "rime_ice.schema.yaml" to compiledRimeIce,
            "rime_ice_exact.schema.yaml" to compiledRimeIceExact,
        )) {
            assertFalse(
                "deployed $label must not contain leaked fuzzy rule $LEAKED_FUZZY_DERIVE_RULE",
                text.contains(LEAKED_FUZZY_DERIVE_RULE),
            )
            for (rule in FORBIDDEN_UPSTREAM_ALGEBRA_MARKERS) {
                assertFalse(
                    "deployed $label must not contain pruned upstream rule $rule",
                    text.contains(rule),
                )
            }
        }
        for ((label, text) in listOf(
            "rime_ice_exact.schema.yaml" to compiledRimeIceExact,
            "t9_exact.schema.yaml" to compiledT9Exact,
        )) {
            assertFalse("deployed $label must not contain fuzz rules", text.contains("fuzz/"))
        }
        for ((label, text) in listOf(
            "rime_ice.schema.yaml" to compiledRimeIce,
            "t9.schema.yaml" to compiledT9,
        )) {
            assertTrue("deployed $label must contain fuzz rules", text.contains("fuzz/"))
        }
        assertFalse(
            "deployed t9.schema.yaml still references unavailable t9_processor",
            compiledT9.contains("t9_processor"),
        )
        assertFalse(
            "deployed t9_exact.schema.yaml still references unavailable t9_processor",
            compiledT9Exact.contains("t9_processor"),
        )
        for (token in listOf("melt_eng", "radical_pinyin", "radical_lookup")) {
            for ((label, text) in listOf(
                "rime_ice.schema.yaml" to compiledRimeIce,
                "rime_ice_exact.schema.yaml" to compiledRimeIceExact,
                "t9.schema.yaml" to compiledT9,
                "t9_exact.schema.yaml" to compiledT9Exact,
            )) {
                assertFalse(
                    "deployed $label still references pruned $token",
                    text.contains(token),
                )
            }
        }
        assertFalse(
            "deploy should not produce melt_eng artifacts",
            File(user, "build/melt_eng.table.bin").exists(),
        )
        assertFalse(
            "deploy should not produce radical_pinyin artifacts",
            File(user, "build/radical_pinyin.table.bin").exists(),
        )
        // cache/rime-deploy/user/build is pulled by prebuild-rime-ice.py.
    }

    private fun writeDerivedSchemaFromUpstream(
        source: File,
        target: File,
        oldSchemaId: String,
        newSchemaId: String,
        includeReplacement: Pair<String, String>? = null,
    ) {
        var text = source.readText()
        val replacedId = text.replaceFirst("schema_id: $oldSchemaId", "schema_id: $newSchemaId")
        assertFalse(
            "failed to rewrite schema_id in ${source.name}",
            replacedId == text,
        )
        text = replacedId
        if (includeReplacement != null) {
            text = text.replace(includeReplacement.first, includeReplacement.second)
        }
        target.writeText(text)
    }

    private fun deriveExactPatch(sourcePatch: String, prismId: String): String {
        val out = ArrayList<String>()
        var insertedPrism = false
        for (line in sourcePatch.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("- fuzz/")) continue
            out += line
            if (!insertedPrism && trimmed == "patch:") {
                out += "  translator/prism: $prismId"
                insertedPrism = true
            }
        }
        assertTrue("patch header not found while deriving $prismId", insertedPrism)
        return out.joinToString("\n") + "\n"
    }

    private companion object {
        const val LEAKED_FUZZY_DERIVE_RULE = "derive/([tl])eng$/$1en/"
        val FORBIDDEN_UPSTREAM_ALGEBRA_MARKERS = listOf(
            "derive/([zcs])h([aeiu])$/$1$2h/",
            "derive/([rtypsdghklzcbnm])ao$/$1oa/",
            "derive/([rtysdghklzcn])ong$/$1ogn/",
            "derive/(.+)ong$/$1on/",
            "derive/([rtsdghkzc])o(u|ng)$/$1o/",
            "derive/([qwrtypsdfghjklzxcbnm])([aeio])ng$/$1ng/",
        )
    }

    private fun assertPatchApplied(patch: File, compiledSchemaFile: File): String {
        val patchRules = patch.readLines()
            .map { it.trim() }
            .filter { it.startsWith("- ") }
            .map { it.removePrefix("- ").substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
        assertTrue("expected patch rules in ${patch.path}", patchRules.isNotEmpty())
        val compiledSchema = compiledSchemaFile.readText()
        for (rule in patchRules) {
            assertTrue(
                "deployed ${compiledSchemaFile.name} is missing patched rule: $rule",
                compiledSchema.contains(rule),
            )
        }
        return compiledSchema
    }

    private fun extract(source: File, target: File) {
        val canonicalRoot = target.canonicalPath + File.separator
        ZipInputStream(source.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val output = File(target, entry.name)
                if (!output.canonicalPath.startsWith(canonicalRoot)) {
                    zip.closeEntry()
                    continue
                }
                if (entry.isDirectory) {
                    output.mkdirs()
                } else {
                    output.parentFile?.mkdirs()
                    FileOutputStream(output).use { stream -> zip.copyTo(stream) }
                }
                zip.closeEntry()
            }
        }
    }
}
