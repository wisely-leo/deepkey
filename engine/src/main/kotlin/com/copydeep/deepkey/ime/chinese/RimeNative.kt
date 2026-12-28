package com.copydeep.deepkey.ime.chinese

import android.util.Log

/**
 * librime 1.19.0 and its dependencies behind the JNI bridge in
 * `native/rime/`. The library is built by `tools/rime/build_android.py` and
 * packaged from `app/src/main/jniLibs/`.
 *
 * Byte offsets from [nativeMenu] are in the UTF-8 of the input, as librime
 * counts them; pinyin is ASCII so they match character offsets.
 */
object RimeNative {

    private const val TAG = "RimeNative"

    /** False when the APK has no matching ABI or the library failed to load. */
    val available: Boolean = try {
        System.loadLibrary("deepkey_rime")
        true
    } catch (error: UnsatisfiedLinkError) {
        Log.w(TAG, "failed to load libdeepkey_rime.so", error)
        false
    } catch (error: SecurityException) {
        Log.w(TAG, "denied loading libdeepkey_rime.so", error)
        false
    }

    @JvmStatic external fun nativeStart(sharedDir: String, userDir: String, version: String): Boolean

    @JvmStatic external fun nativeStop()

    /** Stops the service and prepares the deployer; [nativeDeploySchema] per schema follows. */
    @JvmStatic external fun nativeBeginDeploy(sharedDir: String, userDir: String, version: String)

    @JvmStatic external fun nativeDeploySchema(schemaFile: String): Boolean

    @JvmStatic external fun nativeDeployConfig(fileName: String, versionKey: String): Boolean

    @JvmStatic external fun nativeCreateSession(): Long

    @JvmStatic external fun nativeDestroySession(session: Long)

    @JvmStatic external fun nativeSelectSchema(session: Long, schemaId: String): Boolean

    @JvmStatic external fun nativeSetOption(session: Long, option: String, value: Boolean)

    /** Replaces the session's input, unconverted. */
    @JvmStatic external fun nativeSetInput(session: Long, input: String): Boolean

    /**
     * Up to [limit] candidates of the segment being composed. [spans] holds
     * limit + 1 ints: `spans[0]` is the segment start, `spans[i + 1]` where
     * candidate i ends, in UTF-8 bytes of the session input. [comments], when
     * non-null, gets spelling comments for up to `min(limit, comments.size, 2)`
     * leading candidates and clears any remaining trailing slots to null.
     */
    @JvmStatic external fun nativeMenu(
        session: Long,
        limit: Int,
        spans: IntArray,
        comments: Array<String?>?,
    ): Array<String>?

    /**
     * Picks candidate [index]: null when there is no such candidate, the
     * committed text when the pick finished the input, empty when it did not.
     */
    @JvmStatic external fun nativeSelect(session: Long, index: Int): String?

    @JvmStatic external fun nativeClear(session: Long)

    @JvmStatic external fun nativeVersion(): String?
}
