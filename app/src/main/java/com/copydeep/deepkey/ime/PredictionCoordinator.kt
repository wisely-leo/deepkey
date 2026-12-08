package com.copydeep.deepkey.ime

import android.content.Context
import android.os.Handler
import android.util.Log
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/**
 * Loads the English prediction assets off the main thread. The caller owns the
 * resulting predictor (through [InputSession]) and closes it.
 */
class PredictionCoordinator(
    private val context: Context,
    private val handler: Handler,
    private val executor: () -> ExecutorService,
    private val isActive: () -> Boolean,
) {

    private var loading = false

    fun ensureLoaded(onReady: (EnglishPredictor) -> Unit) {
        if (!isActive() || loading) return
        loading = true
        try {
            executor().execute {
                var predictor: EnglishPredictor? = null
                try {
                    val lexicon = AssetLexicon.load(context)
                    val history = FileUserHistory.load(StoragePaths.predictionHistoryFile(context))
                    predictor = EnglishPredictor(lexicon, history)
                } catch (error: Throwable) {
                    Log.w(TAG, "failed to load English predictor", error)
                } finally {
                    val created = predictor
                    handler.post {
                        loading = false
                        if (created == null) return@post
                        if (!isActive()) {
                            created.close()
                            return@post
                        }
                        onReady(created)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            loading = false
        }
    }

    private companion object {
        const val TAG = "PredictionCoordinator"
    }
}
