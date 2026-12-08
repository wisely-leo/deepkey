package com.copydeep.deepkey.ime

import android.content.Context
import android.content.SharedPreferences
import java.io.BufferedWriter
import java.io.File
import java.io.IOException

/**
 * Single source of truth for on-device storage paths, SharedPreferences names,
 * shared local-history limits, atomic `.tmp` file cleanup, and package version
 * lookup. Nothing leaves the device.
 */
object StoragePaths {

    const val KEYBOARD_PREFS = "keyboard"

    const val RIME_ROOT_DIR = "rime"
    const val RIME_USER_DIR = "user"
    const val RIME_USERDB_DIR = "rime_ice.userdb"

    const val EMOJI_HISTORY_MAX_ENTRIES = 40
    const val KAOMOJI_HISTORY_MAX_ENTRIES = 128
    const val CLIPBOARD_MAX_ENTRIES = 6
    const val CLIPBOARD_MAX_FAVORITES = 6
    const val CLIPBOARD_MAX_DISPLAY_CHARS = 256
    /** Clips longer than this are ignored rather than truncated. */
    const val CLIPBOARD_MAX_TEXT_LENGTH = 65_536

    private const val PREDICTION_HISTORY_REL = "prediction/history.tsv"
    private const val EMOJI_HISTORY_REL = "emoji/history.tsv"
    private const val KAOMOJI_HISTORY_REL = "kaomoji/history.tsv"
    private const val CLIPBOARD_HISTORY_REL = "clipboard/history.tsv"

    fun keyboardPreferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(KEYBOARD_PREFS, Context.MODE_PRIVATE)

    fun predictionHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, PREDICTION_HISTORY_REL)

    fun emojiHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, EMOJI_HISTORY_REL)

    fun kaomojiHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, KAOMOJI_HISTORY_REL)

    fun clipboardHistoryFile(context: Context): File =
        File(context.applicationContext.filesDir, CLIPBOARD_HISTORY_REL)

    fun chineseUserDbDir(context: Context): File =
        File(File(File(context.applicationContext.filesDir, RIME_ROOT_DIR), RIME_USER_DIR), RIME_USERDB_DIR)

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
        } catch (_: IOException) {
            temp.delete()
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

    fun appVersionName(context: Context, fallback: String = "1.0.0"): String =
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifEmpty { fallback }
}
