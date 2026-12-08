package com.copydeep.deepkey.ime.emoji

import android.content.Context
import android.os.Handler
import android.util.Log
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/**
 * Loads the emoji asset off the main thread, mirroring PredictionCoordinator.
 * The emoji page can be opened before the first load finishes; the view shows
 * an empty grid and is refreshed through the callback when it is ready.
 */
class EmojiCoordinator(
    private val context: Context,
    private val handler: Handler,
    private val executor: () -> ExecutorService,
    private val isActive: () -> Boolean,
) {

    private var loading = false
    private var cached: EmojiData? = null

    fun ensureLoaded(onReady: (EmojiData) -> Unit) {
        cached?.let {
            onReady(it)
            return
        }
        if (!isActive() || loading) return
        loading = true
        try {
            executor().execute {
                var data: EmojiData? = null
                try {
                    data = EmojiRepository.load(context)
                } catch (error: Throwable) {
                    Log.w(TAG, "failed to load emoji catalog", error)
                } finally {
                    val loaded = data
                    handler.post {
                        loading = false
                        if (loaded == null || !isActive()) return@post
                        cached = loaded
                        onReady(loaded)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            loading = false
        }
    }

    private companion object {
        const val TAG = "EmojiCoordinator"
    }
}
