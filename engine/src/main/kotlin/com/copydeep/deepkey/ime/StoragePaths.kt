package com.copydeep.deepkey.ime

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import com.copydeep.deepkey.core.model.ClipboardLimits
import com.copydeep.deepkey.core.model.EmojiLimits
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Single source of truth for on-device storage paths, SharedPreferences names,
 * shared local-history limits, atomic `.tmp` file cleanup, and package version
 * lookup. Nothing leaves the device.
 */
object StoragePaths {

    const val KEYBOARD_PREFS = "keyboard"
    const val APP_UI_PREFS = "app_ui"

    const val RIME_ROOT_DIR = "rime"
    const val RIME_SHARED_DIR = "shared"
    const val RIME_USER_DIR = "user"
    const val RIME_USERDB_DIR = "rime_ice.userdb"

    const val EMOJI_HISTORY_MAX_ENTRIES = EmojiLimits.EMOJI_HISTORY_MAX_ENTRIES
    const val KAOMOJI_HISTORY_MAX_ENTRIES = EmojiLimits.KAOMOJI_HISTORY_MAX_ENTRIES
    const val CLIPBOARD_MAX_ENTRIES = ClipboardLimits.MAX_ENTRIES
    const val CLIPBOARD_MAX_FAVORITES = ClipboardLimits.MAX_FAVORITES
    /** Clips longer than this are ignored rather than truncated. */
    const val CLIPBOARD_MAX_TEXT_LENGTH = ClipboardLimits.MAX_STORED_CHARS
    const val CLIPBOARD_MAX_TOTAL_CHARS = ClipboardLimits.MAX_TOTAL_CHARS

    private const val PREDICTION_HISTORY_REL = "prediction/history.tsv"
    private const val CHINESE_PREDICTION_HISTORY_REL = "prediction/zh_history.tsv"
    private const val EMOJI_HISTORY_REL = "emoji/history.tsv"
    private const val KAOMOJI_HISTORY_REL = "kaomoji/history.tsv"
    private const val CLIPBOARD_HISTORY_REL = "clipboard/history.tsv"
    private const val CLIPBOARD_IGNORED_REL = "clipboard/ignored.tsv"
    private const val EMOJI_CATALOG_CACHE_REL = "emoji/filtered_v1.tsv"
    private const val ATOMIC_WRITE_BUFFER_SIZE = 16 * 1024

    fun keyboardPreferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(KEYBOARD_PREFS, Context.MODE_PRIVATE)

    fun predictionHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, PREDICTION_HISTORY_REL)

    fun chinesePredictionHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, CHINESE_PREDICTION_HISTORY_REL)

    fun emojiHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, EMOJI_HISTORY_REL)

    fun kaomojiHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, KAOMOJI_HISTORY_REL)

    fun clipboardHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, CLIPBOARD_HISTORY_REL)

    fun clipboardIgnoredFile(context: Context): File =
        File(context.applicationContext.filesDir, CLIPBOARD_IGNORED_REL)

    fun emojiCatalogCacheFile(context: Context): File =
        File(context.applicationContext.cacheDir, EMOJI_CATALOG_CACHE_REL)

    fun rimeRootDir(context: Context): File =
        File(context.applicationContext.filesDir, RIME_ROOT_DIR)

    fun rimeSharedDir(context: Context): File =
        File(rimeRootDir(context), RIME_SHARED_DIR)

    fun rimeUserDir(context: Context): File =
        File(rimeRootDir(context), RIME_USER_DIR)

    fun chineseUserDbDir(context: Context): File =
        File(rimeUserDir(context), RIME_USERDB_DIR)

    fun tempFileFor(file: File): File = File(file.parentFile, "${file.name}.tmp")

    /**
     * Writes UTF-8 content via a sibling `.tmp` file and atomically replaces
     * [file] (falling back to overwrite-copy if rename fails across storage
     * boundaries). Cleans up `.tmp` and returns false on any [IOException].
     */
    fun writeAtomically(file: File, write: (BufferedWriter) -> Unit): Boolean {
        val temp = tempFileFor(file)
        return try {
            file.parentFile?.mkdirs()
            temp.bufferedWriter(Charsets.UTF_8).use(write)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            true
        } catch (error: IOException) {
            temp.delete()
            runCatching { android.util.Log.w("StoragePaths", "atomic write failed for ${file.name}", error) }
            false
        }
    }

    /**
     * Binary/streaming variant of [writeAtomically] backed by a buffered
     * [OutputStream] so large encoded payloads can stream directly without
     * intermediate multi-megabyte string buffers.
     */
    fun writeAtomicallyStream(file: File, write: (OutputStream) -> Unit): Boolean {
        val temp = tempFileFor(file)
        return try {
            file.parentFile?.mkdirs()
            temp.outputStream().buffered(ATOMIC_WRITE_BUFFER_SIZE).use(write)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            true
        } catch (error: IOException) {
            temp.delete()
            runCatching { android.util.Log.w("StoragePaths", "atomic stream write failed for ${file.name}", error) }
            false
        }
    }

    /** Deletes [file] and any companion atomic-write `.tmp` file. */
    fun deleteFileAndTemp(file: File): Boolean {
        val temp = tempFileFor(file)
        val tempOk = !temp.exists() || temp.delete()
        val mainOk = !file.exists() || file.delete()
        return tempOk && mainOk
    }

    /** Total size in bytes of [dir] (or a single file), returning 0 if missing. */
    fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        val children = dir.listFiles() ?: return 0L
        var total = 0L
        for (child in children) {
            total += if (child.isDirectory) directorySizeBytes(child) else child.length()
        }
        return total
    }

    /** 包版本在进程生命周期内不变：缓存住，免得每次界面重建都做一次 PackageManager 跨进程查询。 */
    @Volatile
    private var cachedVersionName: String? = null

    fun appVersionName(context: Context, fallback: String = "1.0.0"): String {
        cachedVersionName?.let { return it }
        val resolved = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName
        }.getOrNull().orEmpty().ifEmpty { fallback }
        if (resolved.isEmpty()) return fallback
        cachedVersionName = resolved
        return resolved
    }
    fun appVersionSignature(context: Context): String =
        runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            "${info.longVersionCode}:${info.versionName.orEmpty()}:${info.lastUpdateTime}"
        }.getOrDefault("0::0")
}
