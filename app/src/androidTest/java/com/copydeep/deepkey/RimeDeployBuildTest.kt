package com.copydeep.deepkey

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.chinese.RimeNative
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Regenerates a prebuilt tree from the rime-ice source zip. The app no longer
 * deploys at runtime, so this test is the supported way to produce a new
 * `build/` directory when the source or librime version changes.
 *
 * Push the source zip to the app's external files dir, run this test, then run
 * `python tools/rime/prebuild-rime-ice.py --pull`:
 *
 *   adb push tools/rime/source/rime-ice.zip \
 *     /sdcard/Android/data/com.copydeep.deepkey/files/rime-ice.zip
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

        RimeNative.nativeBeginDeploy(shared.path, user.path, "prebuild")
        assertTrue(
            "default.yaml deploy failed",
            RimeNative.nativeDeployConfig("default.yaml", "config_version"),
        )
        for (name in listOf(
            "melt_eng.schema.yaml",
            "radical_pinyin.schema.yaml",
            "rime_ice.schema.yaml",
        )) {
            val schema = File(shared, name)
            assertTrue("missing $name in source zip", schema.isFile)
            assertTrue(
                "$name deploy failed",
                RimeNative.nativeDeploySchema(schema.path),
            )
        }
        assertTrue(
            "deploy did not produce a table",
            File(user, "build/rime_ice.table.bin").isFile,
        )
        // cache/rime-deploy/user/build is pulled by prebuild-rime-ice.py.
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
