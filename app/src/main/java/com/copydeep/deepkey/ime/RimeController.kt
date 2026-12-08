package com.copydeep.deepkey.ime

import android.content.Context
import android.os.Handler
import android.util.Log
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.ime.chinese.RimeChineseEngine
import com.copydeep.deepkey.ime.chinese.RimeNative
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns the librime lifecycle on a dedicated single-thread executor: prebuilt
 * asset extraction, background startup, userdb reset, and ordered teardown.
 *
 * Isolating librime on its own executor keeps Chinese startup independent of
 * English lexicon parsing and emoji glyph probing, and serializes every
 * global [RimeNative.nativeStart] / [RimeNative.nativeStop] transition so a
 * stale startup can never tear down a newly started instance.
 */
internal class RimeController(
    context: Context,
    private val handler: Handler,
    private val appVersionName: () -> String,
    private val isActive: () -> Boolean,
    private val onReady: (RimeChineseEngine) -> Unit,
    /** Displays an initialization error; returns true when shown so retries can notify once visible. */
    private val onError: (RimeAssets.Error) -> Boolean,
) {

    private val appContext = context.applicationContext
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "rime-engine").apply { isDaemon = true }
    }

    var engine: RimeChineseEngine? = null
        private set

    private var preparing = false
    private var errorShown = false
    private val generation = AtomicInteger(0)

    /** Extracts the prebuilt rime tree so the first Chinese switch is quick. */
    fun ensureAssets() {
        if (!isActive()) return
        RimeAssets.ensure(
            appContext,
            onReady = {},
            onError = { error -> Log.w(TAG, "prebuilt rime unavailable: $error") },
        )
    }

    /** Starts librime if it is not running and no start is in flight. */
    fun prepare() {
        if (!isActive() || engine != null || preparing) return
        preparing = true
        val token = generation.get()
        RimeChineseEngine.prepare(
            context = appContext,
            version = appVersionName(),
            executor = executor,
            shouldContinue = { token == generation.get() && isActive() },
            onReady = { ready ->
                handler.post {
                    if (token != generation.get() || !isActive()) {
                        // Destroy only the stale session; never call nativeStop()
                        // here because a newer generation may already be live.
                        destroySessionAsync(ready)
                        return@post
                    }
                    preparing = false
                    errorShown = false
                    engine = ready
                    onReady(ready)
                }
            },
            onError = { error ->
                handler.post {
                    if (token != generation.get()) return@post
                    preparing = false
                    Log.w(TAG, "librime unavailable: $error")
                    if (isActive() && !errorShown && onError(error)) {
                        errorShown = true
                    }
                }
            },
        )
    }

    /**
     * Safely stops librime on the dedicated Rime executor before deleting
     * [userDbDir], preventing LevelDB lock races with any in-flight [prepare].
     * Restarts librime afterward when [restartAfter] is true.
     */
    fun resetUserDb(
        userDbDir: File,
        restartAfter: Boolean,
        onComplete: (Boolean) -> Unit,
    ) {
        generation.incrementAndGet()
        preparing = false
        val previous = engine
        engine = null
        try {
            executor.execute {
                previous?.close()
                if (RimeNative.available) RimeNative.nativeStop()
                val deleted = !userDbDir.exists() || userDbDir.deleteRecursively()
                handler.post {
                    if (restartAfter && isActive()) {
                        prepare()
                    }
                    onComplete(deleted)
                }
            }
        } catch (_: RejectedExecutionException) {
            previous?.close()
            if (RimeNative.available) RimeNative.nativeStop()
            val deleted = !userDbDir.exists() || userDbDir.deleteRecursively()
            handler.post { onComplete(deleted) }
        }
    }

    fun clearError() {
        errorShown = false
    }

    /**
     * Schedules ordered teardown on the Rime executor without blocking the
     * main thread. Any in-flight [prepare] finishes before [nativeStop] runs.
     */
    fun close() {
        generation.incrementAndGet()
        val previous = engine
        engine = null
        preparing = false
        try {
            executor.execute {
                previous?.close()
                if (RimeNative.available) RimeNative.nativeStop()
            }
        } catch (_: RejectedExecutionException) {
            previous?.close()
            if (RimeNative.available) RimeNative.nativeStop()
        } finally {
            executor.shutdown()
        }
    }

    private fun destroySessionAsync(stale: RimeChineseEngine) {
        try {
            executor.execute { stale.close() }
        } catch (_: RejectedExecutionException) {
            stale.close()
        }
    }

    private companion object {
        const val TAG = "RimeController"
    }
}
