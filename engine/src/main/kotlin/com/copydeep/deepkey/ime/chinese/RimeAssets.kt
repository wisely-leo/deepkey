package com.copydeep.deepkey.ime.chinese

import com.copydeep.deepkey.core.model.ChineseSchema

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.util.Log
import com.copydeep.deepkey.ime.StoragePaths
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Installs the prebuilt rime-ice data shipped in the APK.
 *
 * librime resolves deployed resources from `user/build` first and falls back to
 * `shared/build`; the deployed schema yaml files inline their `__include`
 * entries, so a prebuilt tree only needs `build/` plus runtime OpenCC data.
 * Nothing is compiled on the device.
 */
object RimeAssets {

    const val PREBUILT_ASSET = "rime/rime-ice-prebuilt.zip"
    const val MANIFEST_ASSET = "rime/prebuilt-manifest.properties"

    private const val TAG = "RimeAssets"
    private const val SHARED_NAME = StoragePaths.RIME_SHARED_DIR
    private const val BACKUP_NAME = "shared.old"
    private const val USER_NAME = StoragePaths.RIME_USER_DIR
    private const val STAGING_NAME = "shared.new"
    private const val MARKER_PREFIX = "shared-"
    private const val LEGACY_MARKER_PREFIX = "deployed-"
    private val REQUIRED_FILES = buildList {
        add("build/rime_ice.table.bin")
        add("build/rime_ice.reverse.bin")
        add("build/default.yaml")
        val schemaIds = LinkedHashSet<String>()
        for (schema in ChineseSchema.entries) {
            for (fuzzy in listOf(true, false)) {
                schemaIds += schema.resolveSchemaId(fuzzy)
            }
        }
        for (id in schemaIds) {
            add("build/$id.prism.bin")
            add("build/$id.schema.yaml")
        }
        add("opencc/emoji.json")
        add("opencc/emoji.txt")
        add("en_dicts/cn_en.txt")
    }
    private val ASSET_VERSION_REGEX = Regex("[A-Za-z0-9._-]+")
    private val SHA256_REGEX = Regex("[0-9a-f]{64}")
    private const val SPACE_MARGIN_BYTES = 16L * 1024 * 1024
    private const val BYTES_PER_MIB = 1024L * 1024L
    private const val FALLBACK_REQUIRED_SPACE_MB = 80
    private const val BUFFER_SIZE = 64 * 1024

    enum class Error { UNSUPPORTED, NO_SPACE, VERSION_MISMATCH, EXTRACT_FAILED }

    data class Manifest(
        val assetVersion: String,
        val rimeVersion: String,
        val sourceSha256: String,
        val uncompressedBytes: Long,
    )

    private val executor = ThreadPoolExecutor(
        1,
        1,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(),
    ) { runnable ->
        Thread(runnable, "rime-assets").apply { isDaemon = true }
    }.apply {
        allowCoreThreadTimeOut(true)
    }

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val lock = Any()

    private var running = false
    private val waiters = mutableListOf<Pair<() -> Unit, (Error) -> Unit>>()

    @Volatile
    private var verifiedInProcess = false

    /**
     * Ensures the prebuilt tree is installed and up to date. All asset, native
     * version, and filesystem checks run off the main thread; callbacks are
     * delivered on the main thread. Concurrent calls share one check/install.
     */
    fun ensure(context: Context, onReady: () -> Unit, onError: (Error) -> Unit) {
        val app = context.applicationContext
        if (!RimeNative.available) {
            mainHandler.post { onError(Error.UNSUPPORTED) }
            return
        }
        if (verifiedInProcess) {
            mainHandler.post(onReady)
            return
        }

        synchronized(lock) {
            waiters += (onReady to onError)
            if (running) return
            running = true
        }
        executor.execute {
            var failure: Error? = null
            try {
                failure = ensureBlocking(app)
            } catch (error: Throwable) {
                Log.w(TAG, "prebuilt rime installation failed", error)
                failure = Error.EXTRACT_FAILED
            } finally {
                val callbacks = synchronized(lock) {
                    running = false
                    val pending = waiters.toList()
                    waiters.clear()
                    pending
                }
                val error = failure
                mainHandler.post {
                    callbacks.forEach { (onReadyCallback, onErrorCallback) ->
                        if (error == null) {
                            onReadyCallback()
                        } else {
                            onErrorCallback(error)
                        }
                    }
                }
            }
        }
    }

    private fun ensureBlocking(app: Context): Error? {
        val manifest = try {
            loadManifest(app)
        } catch (error: Exception) {
            Log.w(TAG, "could not read $MANIFEST_ASSET", error)
            return Error.EXTRACT_FAILED
        }
        val nativeVersion = try {
            RimeNative.nativeVersion()
        } catch (error: Throwable) {
            Log.w(TAG, "could not read the native rime version", error)
            return Error.UNSUPPORTED
        }
        if (manifest.rimeVersion != nativeVersion) {
            Log.w(
                TAG,
                "prebuilt rime ${manifest.rimeVersion} does not match native $nativeVersion",
            )
            return Error.VERSION_MISMATCH
        }
        if (isInstalled(app, manifest)) {
            val root = rootDir(app)
            cleanupLeftovers(root)
            verifiedInProcess = true
            return null
        }
        return try {
            installTo(app, rootDir(app), manifest)
            verifiedInProcess = true
            null
        } catch (error: NoSpaceException) {
            Log.w(TAG, "not enough free storage for rime", error)
            Error.NO_SPACE
        } catch (error: Exception) {
            Log.w(TAG, "prebuilt rime installation failed", error)
            Error.EXTRACT_FAILED
        }
    }

    /** Estimated storage needed (in MiB, rounded up) to extract the prebuilt Rime bundle. */
    fun requiredSpaceMb(context: Context): Int = runCatching {
        val bytes = loadManifest(context).uncompressedBytes + SPACE_MARGIN_BYTES
        ((bytes + BYTES_PER_MIB - 1L) / BYTES_PER_MIB).toInt().coerceAtLeast(1)
    }.getOrDefault(FALLBACK_REQUIRED_SPACE_MB)

    fun loadManifest(context: Context): Manifest {
        val properties = Properties()
        context.assets.open(MANIFEST_ASSET).use { properties.load(it) }
        check(properties.getProperty("format") == "1") { "unsupported manifest format" }
        val assetVersion = properties.getProperty("assetVersion").orEmpty()
        val rimeVersion = properties.getProperty("rimeVersion").orEmpty()
        val sourceSha256 = properties.getProperty("sourceSha256").orEmpty()
        val uncompressedBytes = properties.getProperty("uncompressedBytes")
            ?.toLongOrNull()
            ?: 0L
        check(assetVersion.matches(ASSET_VERSION_REGEX)) { "invalid assetVersion" }
        check(rimeVersion.isNotEmpty()) { "missing rimeVersion" }
        check(sourceSha256.matches(SHA256_REGEX)) { "invalid sourceSha256" }
        check(uncompressedBytes > 0L) { "invalid uncompressedBytes" }
        return Manifest(assetVersion, rimeVersion, sourceSha256, uncompressedBytes)
    }

    /**
     * Installs the prebuilt asset under [root] and returns the shared directory.
     * Exposed for the instrumentation test; normal callers use [ensure].
     */
    fun installTo(context: Context, root: File, manifest: Manifest): File {
        val shared = File(root, SHARED_NAME)
        val backup = File(root, BACKUP_NAME)
        val staging = File(root, STAGING_NAME)
        val user = File(root, USER_NAME)
        val legacyBuild = File(user, "build")

        root.mkdirs()
        staging.deleteRecursively()
        backup.deleteRecursively()

        user.mkdirs()
        if (!user.isDirectory) {
            throw IOException("could not create ${user.path}")
        }
        if (legacyBuild.exists() && !legacyBuild.deleteRecursively()) {
            throw IOException("could not remove ${legacyBuild.path}")
        }

        // Prefer extracting into staging before touching an existing working
        // shared/ tree so a mid-upgrade failure leaves the previous install intact.
        // Fall back to removing the old shared/ first only when storage is tight.
        val required = manifest.uncompressedBytes + SPACE_MARGIN_BYTES
        val statPath = if (root.exists()) root.absolutePath else context.filesDir.absolutePath
        val available = StatFs(statPath).availableBytes
        if (available < required) {
            val reclaimable = if (shared.exists()) StoragePaths.directorySizeBytes(shared) else 0L
            if (available + reclaimable < required) {
                throw NoSpaceException(required, available)
            }
            if (shared.exists() && !shared.deleteRecursively()) {
                throw IOException("could not remove ${shared.path}")
            }
        }

        staging.mkdirs()
        try {
            extract(context, staging)
            verify(staging)
            if (shared.exists()) {
                move(shared, backup)
                try {
                    move(staging, shared)
                } catch (error: Exception) {
                    // Roll back the working tree if the swap failed.
                    runCatching { if (!shared.exists() && backup.exists()) move(backup, shared) }
                    throw error
                }
                if (!backup.deleteRecursively() && backup.exists()) {
                    Log.w(TAG, "could not remove previous rime backup ${backup.path}")
                }
            } else {
                move(staging, shared)
            }
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }

        val marker = File(root, MARKER_PREFIX + manifest.assetVersion)
        cleanupMarkers(root)
        if (!StoragePaths.writeAtomically(marker) { it.write(manifest.assetVersion) }) {
            throw IOException("failed to write rime marker ${marker.path}")
        }
        Log.i(TAG, "installed ${manifest.assetVersion} at ${shared.path}")
        return shared
    }

    private fun rootDir(context: Context): File = StoragePaths.rimeRootDir(context)

    private fun isInstalled(context: Context, manifest: Manifest): Boolean {
        val root = rootDir(context)
        val shared = File(root, SHARED_NAME)
        val marker = File(root, MARKER_PREFIX + manifest.assetVersion)
        if (!marker.isFile) return false
        // A legacy user/build would be preferred by librime over shared/build.
        if (File(root, "$USER_NAME/build").exists()) return false
        return REQUIRED_FILES.all { name -> File(shared, name).let { it.isFile && it.length() > 0L } }
    }

    private fun extract(context: Context, target: File) {
        val canonicalRootPath = target.canonicalPath
        val canonicalRootPrefix = canonicalRootPath + File.separator
        val buffer = ByteArray(BUFFER_SIZE)
        context.assets.open(PREBUILT_ASSET).use { input ->
            java.util.zip.ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val output = File(target, entry.name)
                    val canonicalOutput = output.canonicalPath
                    if (entry.isDirectory && canonicalOutput == canonicalRootPath) {
                        zip.closeEntry()
                        continue
                    }
                    if (!canonicalOutput.startsWith(canonicalRootPrefix)) {
                        zip.closeEntry()
                        throw IOException("illegal zip entry path: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        output.mkdirs()
                    } else {
                        output.parentFile?.mkdirs()
                        BufferedOutputStream(FileOutputStream(output), BUFFER_SIZE).use { stream ->
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                stream.write(buffer, 0, count)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun verify(root: File) {
        for (name in REQUIRED_FILES) {
            val file = File(root, name)
            check(file.isFile && file.length() > 0L) { "prebuilt asset is missing $name" }
        }
    }

    private fun move(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return
        } catch (_: AtomicMoveNotSupportedException) {
            // Fall through to a plain move.
        }
        try {
            Files.move(from.toPath(), to.toPath())
            return
        } catch (_: IOException) {
            // Some devices' java.nio cannot rename a directory; try File.
        }
        if (!from.renameTo(to)) {
            throw IOException("could not move ${from.path} to ${to.path}")
        }
    }

    private fun cleanupMarkers(root: File) {
        root.listFiles()?.forEach { file ->
            val name = file.name
            if (name.startsWith(MARKER_PREFIX) || name.startsWith(LEGACY_MARKER_PREFIX)) {
                file.delete()
            }
        }
    }

    private fun cleanupLeftovers(root: File) {
        val backup = File(root, BACKUP_NAME)
        if (backup.exists() && !backup.deleteRecursively()) {
            Log.w(TAG, "could not remove leftover rime backup ${backup.path}")
        }
        val staging = File(root, STAGING_NAME)
        if (staging.exists()) {
            staging.deleteRecursively()
        }
    }

    private class NoSpaceException(required: Long, available: Long) :
        IOException("need $required bytes, only $available available")
}
