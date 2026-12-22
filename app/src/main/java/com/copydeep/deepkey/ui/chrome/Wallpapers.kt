package com.copydeep.deepkey.ui.chrome

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

/**
 * DeepKey: 首页壁纸存储。
 *
 * 从相册选择后压缩保存到应用私有目录，仅作为 SetupActivity 页面壳
 * （[io.github.wiselyleo.softui.SoftUi.scrollingScreen] 的 `bg`）的背景底图；
 * 未设置壁纸时返回 null（首页保持原有的纯色画布，不生成内置壁纸）。
 * 二级页面仍使用无壁纸的页面壳，不读取本类。
 *
 * 移植自 SoftUi demo 的 Wallpapers（去掉内置默认壁纸），Toast 文案由调用方按当前界面语言弹出。
 */
internal object Wallpapers {

    private const val FILE_NAME = "wallpaper.jpg"

    /** 单张壁纸大小上限（沿用 SoftUi demo：15MB）。 */
    private const val MAX_BYTES = 15L * 1024L * 1024L

    private var cache: Bitmap? = null
    private var loaded = false

    enum class ImportResult { OK, TOO_LARGE, DECODE_FAILED }

    private fun file(context: Context): File =
        File(context.applicationContext.filesDir, FILE_NAME)

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (!loaded) {
            loaded = true
            cache = decodeFile(file(context))
        }
    }

    /** 当前壁纸；未设置时返回 null（首页不使用内置壁纸，保持纯色画布）。 */
    @Synchronized
    fun current(context: Context): Bitmap? {
        ensureLoaded(context)
        return cache?.takeIf { !it.isRecycled }
    }

    /** 是否设置了用户自选壁纸。 */
    @Synchronized
    fun has(context: Context): Boolean {
        ensureLoaded(context)
        return cache?.let { !it.isRecycled } == true
    }

    /** 保存并设为当前壁纸。 */
    @Synchronized
    fun set(context: Context, bitmap: Bitmap) {
        cache = bitmap
        loaded = true
        try {
            FileOutputStream(file(context)).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
        } catch (_: Throwable) {
            // 写盘失败时本次会话仍以内存中的壁纸为准
        }
    }

    /** 清除自选壁纸（移除后首页回到无壁纸的纯色画布）。 */
    @Synchronized
    fun clear(context: Context) {
        val old = cache
        cache = null
        loaded = true
        val f = file(context)
        if (f.exists()) {
            try {
                f.delete()
            } catch (_: Throwable) {
            }
        }
        if (old != null && !old.isRecycled) old.recycle()
    }

    /**
     * 选择背景图的 Intent：系统文档选择器（ACTION_OPEN_DOCUMENT），无需存储权限，
     * 只读取用户主动选中的那一张图；带持久化读权限标记。
     */
    fun pickIntent(): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "image/*"
        addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
    }

    /** 从用户选中的 Uri 导入壁纸：限制 15MB、申请持久读权限、按屏幕尺寸降采样解码并保存。 */
    fun importUri(context: Context, uri: Uri): ImportResult {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: Throwable) {
        }
        if (querySize(context, uri) > MAX_BYTES) return ImportResult.TOO_LARGE
        val bitmap = decodeUri(context, uri) ?: return ImportResult.DECODE_FAILED
        set(context, bitmap)
        return ImportResult.OK
    }

    /** 查询 Uri 对应文件大小（拿不到返回 -1）。 */
    private fun querySize(context: Context, uri: Uri): Long {
        var cursor: android.database.Cursor? = null
        return try {
            cursor = context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )
            if (cursor != null && cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
            } else {
                -1L
            }
        } catch (_: Throwable) {
            -1L
        } finally {
            try {
                cursor?.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun decodeFile(file: File): Bitmap? {
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Throwable) {
            null
        }
    }

    /** 从 content Uri 解码壁纸（按屏幕尺寸降采样，避免 OOM）；失败返回 null。 */
    private fun decodeUri(context: Context, uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsInput = context.contentResolver.openInputStream(uri) ?: return null
            boundsInput.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val dm = context.resources.displayMetrics
            val target = maxOf(1080, maxOf(dm.widthPixels, dm.heightPixels))
            var sample = 1
            while (bounds.outWidth / sample > target || bounds.outHeight / sample > target) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            }
        } catch (_: Throwable) {
            null
        }
    }
}
