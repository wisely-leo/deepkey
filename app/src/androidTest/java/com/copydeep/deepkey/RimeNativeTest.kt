package com.copydeep.deepkey

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.copydeep.deepkey.ime.chinese.RimeNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies that the prebuilt librime bridge is packaged and callable. */
@RunWith(AndroidJUnit4::class)
class RimeNativeTest {

    @Test
    fun libraryLoadsAndReportsVersion() {
        assertTrue("libdeepkey_rime.so did not load", RimeNative.available)
        assertEquals("1.17.0", RimeNative.nativeVersion())
    }
}
