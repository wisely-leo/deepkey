package com.copydeep.deepkey.ui.chrome

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * DeepKey: 首页壁纸存储。
 *
 * 从相册选择后压缩保存到应用私有目录，仅作为 SetupActivity 页面壳
 * （[io.github.wiselyleo.softui.SoftUi.scrollingScreen] 的 `bg`）的背景底图；
 * 未设置壁纸时返回 null（首页保持原有的纯色画布，不生成内置壁纸）。
 * 二级页面仍使用无壁纸的页面壳，不读取本类。
 *
 * 解码、写盘与删除都排在一个后台线程上执行：读取接口（[current] / [has]）
 * 永不阻塞调用线程，未命中缓存时返回 null 并在后台开始解码，随后通过
 * [preload] 的回调（主线程）告知结果，调用方据此刷新页面。这样冷启动时
 * 主线程不再做 JPEG 解码，首帧也不必等壁纸。
 *
 * 移植自 SoftUi demo 的 Wallpapers（去掉内置默认壁纸），Toast 文案由调用方按当前界面语言弹出。
 */
internal object Wallpapers {

    private const val FILE_NAME = "wallpaper.jpg"

    /** 单张壁纸大小上限（沿用 SoftUi demo：15MB）。 */
    private const val MAX_BYTES = 15L * 1024L * 1024L

    enum class ImportResult { OK, TOO_LARGE, DECODE_FAILED }

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 单线程排队：[set] / [clear] 与后台解码 / 写盘 / 删除都按调用顺序落地，
     * 因此"先写后删"这类组合不会被乱序执行。
     */
    private val io: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "deepkey-wallpaper").apply { isDaemon = true }
    }

    private var cache: Bitmap? = null
    private var loaded = false
    private var loading = false

    /** 每次 [set] / [clear] / [release] 递增：还在解码的旧任务回来时据此丢弃结果。 */
    private var generation = 0
    private val waiters = ArrayList<(Boolean) -> Unit>()

    private fun file(context: Context): File =
        File(context.applicationContext.filesDir, FILE_NAME)

    /**
     * 触发后台解码已保存的壁纸；[onLoaded] 在主线程回调"当前是否有壁纸"。
     * 结果已就绪时立即（post 到主线程）回调。永不阻塞调用线程。
     */
    fun preload(context: Context, onLoaded: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext
        var readyNow = false
        var hasWallpaper = false
        synchronized(lock) {
            if (loaded) {
                readyNow = true
                hasWallpaper = bitmapLocked() != null
            } else {
                if (onLoaded != null) waiters.add(onLoaded)
                if (!loading) {
                    loading = true
                    val gen = generation
                    io.execute { decodeStored(app, gen) }
                }
            }
        }
        if (readyNow && onLoaded != null) mainHandler.post { onLoaded(hasWallpaper) }
    }

    /**
     * 已缓存的壁纸；未设置、或仍在后台解码时返回 null。
     * 不会阻塞调用线程（首次调用只负责触发后台解码）。
     */
    fun current(context: Context): Bitmap? {
        preload(context)
        synchronized(lock) { return bitmapLocked() }
    }

    /** 是否设置了用户自选壁纸（尚未解码完成时按"暂无壁纸"处理，已在后台加载）。 */
    fun has(context: Context): Boolean = current(context) != null

    /** 保存并设为当前壁纸；内存中立即生效，写盘在后台完成。 */
    fun set(context: Context, bitmap: Bitmap) {
        val app = context.applicationContext
        val pending = publish(bitmap)
        io.execute { writeFile(app, bitmap) }
        notifyWaiters(pending, true)
    }

    /** 清除自选壁纸（移除后首页回到无壁纸的纯色画布）；内存中立即生效，删除文件在后台完成。 */
    fun clear(context: Context) {
        val app = context.applicationContext
        val pending = publish(null)
        io.execute { deleteFile(app) }
        notifyWaiters(pending, false)
    }

    /**
     * 释放缓存的壁纸（首页关掉且不再需要时调用），让大图不再常驻进程内存。
     * 下次 [current] / [preload] 会在后台重新解码。
     */
    fun release() {
        synchronized(lock) {
            generation += 1
            cache = null
            loaded = false
            loading = false
            waiters.clear()
        }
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

    /**
     * 从用户选中的 Uri 导入壁纸：限制 15MB、申请持久读权限、按屏幕尺寸降采样解码并保存。
     * 解码与压缩都在后台线程完成，[onResult] 在主线程回调。
     */
    fun importUri(context: Context, uri: Uri, onResult: (ImportResult) -> Unit) {
        val app = context.applicationContext
        io.execute {
            val result = importBlocking(app, uri)
            mainHandler.post { onResult(result) }
        }
    }

    private fun importBlocking(app: Context, uri: Uri): ImportResult {
        try {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: Throwable) {
        }
        if (querySize(app, uri) > MAX_BYTES) return ImportResult.TOO_LARGE
        val bitmap = decodeUri(app, uri) ?: return ImportResult.DECODE_FAILED
        // 已经在后台线程上：直接落地这枚壁纸，不再另排一次队。
        val pending = publish(bitmap)
        writeFile(app, bitmap)
        notifyWaiters(pending, true)
        return ImportResult.OK
    }

    /** 把 [bitmap]（null 表示清除）设为当前壁纸并返回等待中的回调。 */
    private fun publish(bitmap: Bitmap?): List<(Boolean) -> Unit> {
        synchronized(lock) {
            generation += 1
            cache = bitmap
            loaded = true
            loading = false
            val pending = waiters.toList()
            waiters.clear()
            return pending
        }
    }

    private fun notifyWaiters(pending: List<(Boolean) -> Unit>, hasWallpaper: Boolean) {
        if (pending.isEmpty()) return
        mainHandler.post { pending.forEach { it(hasWallpaper) } }
    }

    private fun bitmapLocked(): Bitmap? = cache?.takeIf { !it.isRecycled }

    private fun decodeStored(app: Context, gen: Int) {
        val bitmap = try {
            decodeFile(file(app))
        } catch (_: Throwable) {
            null
        }
        val pending: List<(Boolean) -> Unit>
        val hasWallpaper: Boolean
        synchronized(lock) {
            if (gen != generation) return // set / clear / release 已经接管，结果作废
            loading = false
            loaded = true
            if (bitmap != null) cache = bitmap
            hasWallpaper = bitmapLocked() != null
            pending = waiters.toList()
            waiters.clear()
        }
        notifyWaiters(pending, hasWallpaper)
    }

    private fun writeFile(app: Context, bitmap: Bitmap) {
        try {
            FileOutputStream(file(app)).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
        } catch (_: Throwable) {
            // 写盘失败时本次会话仍以内存中的壁纸为准
        }
    }

    private fun deleteFile(app: Context) {
        val f = file(app)
        if (!f.exists()) return
        try {
            f.delete()
        } catch (_: Throwable) {
        }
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
