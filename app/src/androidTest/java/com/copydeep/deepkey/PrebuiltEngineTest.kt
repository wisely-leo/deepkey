package com.copydeep.deepkey

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.ime.chinese.RimeNative
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Loads the shipped prebuilt tree in a temporary directory and queries it
 * through librime. This is the end-to-end guard that the APK no longer needs
 * an on-device deploy and that all runtime files are packaged.
 */
@RunWith(AndroidJUnit4::class)
class PrebuiltEngineTest {

    private lateinit var context: Context
    private lateinit var root: File
    private var session = 0L

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        RimeNative.nativeStop()
        root = File(context.cacheDir, "prebuilt-engine-test").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        if (session != 0L) {
            RimeNative.nativeDestroySession(session)
            session = 0L
        }
        RimeNative.nativeStop()
        root.deleteRecursively()
    }

    @Test
    fun prebuiltTreeLoadsAndProducesCandidates() {
        assertTrue("librime native library did not load", RimeNative.available)
        val manifest = RimeAssets.loadManifest(context)
        val shared = RimeAssets.installTo(context, root, manifest)
        val user = File(root, "user").apply { mkdirs() }

        assertTrue(
            "prebuilt tree must not contain a user/build that shadows it",
            !File(user, "build").exists(),
        )
        assertTrue("shared/build must contain the compiled table", File(shared, "build/rime_ice.table.bin").isFile)

        assertTrue(RimeNative.nativeStart(shared.path, user.path, "test"))
        session = RimeNative.nativeCreateSession()
        assertTrue("librime did not create a session", session != 0L)
        assertTrue(
            "rime_ice did not load from the prebuilt tree",
            RimeNative.nativeSelectSchema(session, "rime_ice"),
        )

        assertCandidates("nihao", "你好")
        assertCandidates("xiexie", "谢谢")
    }

    private fun assertCandidates(input: String, expected: String) {
        assertTrue(RimeNative.nativeSetInput(session, input))
        val limit = 12
        val spans = IntArray(limit + 1)
        val comments = arrayOfNulls<String>(limit)
        val menu = RimeNative.nativeMenu(session, limit, spans, comments)
        assertNotNull("no menu for $input", menu)
        assertTrue(
            "candidates for $input did not contain $expected: ${menu?.toList()}",
            menu!!.contains(expected),
        )
        RimeNative.nativeClear(session)
    }
}
