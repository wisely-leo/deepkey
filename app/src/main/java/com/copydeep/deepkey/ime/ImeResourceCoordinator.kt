package com.copydeep.deepkey.ime

import android.content.Context
import android.os.Handler
import com.copydeep.deepkey.core.model.EmojiData
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.ime.emoji.EmojiRepository
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiRepository
import com.copydeep.deepkey.ime.prediction.AssetLexicon
import com.copydeep.deepkey.ime.prediction.ChineseAssetLexicon
import com.copydeep.deepkey.ime.prediction.ChinesePredictor
import com.copydeep.deepkey.ime.prediction.EnglishPredictor
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import com.copydeep.deepkey.keyboard.style.KeyboardSettings
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Coordinates lazy background loading of offline dictionaries, Emoji/Kaomoji
 * catalogs, Rime resource warmup, and the request-sequenced Kaomoji strip
 * state machine so [ImeRuntime] remains a lean Composition Root.
 */
internal class ImeResourceCoordinator(
    private val context: Context,
    handler: Handler,
    private val englishHistory: FileUserHistory,
    private val chineseHistory: FileChineseUserHistory,
    private val kaomojiHistory: KaomojiHistoryStore,
    private val rime: RimeController,
    private val host: Host,
) {
    interface Host {
        val isDestroyed: Boolean
        val isKeyboardShown: Boolean
        val isFullPageActive: Boolean
        val isKaomojiActive: Boolean
        val isDriverComposing: Boolean
        val activeCapabilities: KeyboardCapabilities
        val currentSettings: KeyboardSettings
        val chineseEligible: Boolean

        fun inputSession(): InputSession?
        fun hasAttachedView(): Boolean
        fun onEnglishPredictorReady(predictor: EnglishPredictor)
        fun onChinesePredictorReady()
        fun onEmojiDataReady(data: EmojiData)
        fun setKaomojiCandidates(items: List<String>)
        fun exitKaomojiInView()
    }

    private var background: ExecutorService? = null

    var chinesePredictor: ChinesePredictor? = null
        private set

    private var kaomojiCatalog: List<String>? = null
    private var kaomojiRequestSeq: Long = 0L

    private val predictionLoader = AsyncResourceLoader(
        context = context,
        handler = handler,
        executor = ::backgroundExecutor,
        isActive = { !host.isDestroyed },
        logTag = "PredictionLoader",
        load = { app -> EnglishPredictor(AssetLexicon.load(app), englishHistory) },
    )

    private val chinesePredictionLoader = AsyncResourceLoader(
        context = context,
        handler = handler,
        executor = ::backgroundExecutor,
        isActive = { !host.isDestroyed },
        logTag = "ChinesePredictionLoader",
        cacheResult = true,
        shouldCache = { it.isReady },
        load = { app -> ChinesePredictor(ChineseAssetLexicon.load(app), chineseHistory) },
    )

    private val emojiLoader = AsyncResourceLoader(
        context = context,
        handler = handler,
        executor = ::backgroundExecutor,
        isActive = { !host.isDestroyed },
        logTag = "EmojiLoader",
        cacheResult = true,
        shouldCache = { it.sections.isNotEmpty() },
        load = EmojiRepository::load,
    )

    private val kaomojiLoader = AsyncResourceLoader(
        context = context,
        handler = handler,
        executor = ::backgroundExecutor,
        isActive = { !host.isDestroyed },
        logTag = "KaomojiLoader",
        cacheResult = true,
        shouldCache = { it.isNotEmpty() },
        load = KaomojiRepository::load,
    )

    fun ensurePredictor() {
        val session = host.inputSession() ?: return
        if (host.isDestroyed || session.hasEnglishPredictor) return
        predictionLoader.ensureLoaded { predictor ->
            if (host.isDestroyed || !predictor.isReady) return@ensureLoaded
            host.onEnglishPredictorReady(predictor)
        }
    }

    fun prepareChineseResources() {
        val settings = host.currentSettings
        rime.prepare(
            host.activeCapabilities.chineseSchema,
            settings.fuzzyPinyinEnabled,
            settings.pinyinCorrectionEnabled,
            settings.mixedEnglishEnabled,
        )
        ensureChinesePredictor()
        ensureKaomojiCatalog()
    }

    fun ensureEmojiDataLoaded() {
        emojiLoader.ensureLoaded { data -> host.onEmojiDataReady(data) }
    }

    fun invalidateKaomojiRequest() {
        kaomojiRequestSeq++
    }

    fun exitKaomojiTransient() {
        invalidateKaomojiRequest()
        host.exitKaomojiInView()
    }

    fun openKaomojiStripAsync(): Boolean {
        if (!host.hasAttachedView() || host.isFullPageActive) return false
        val requestSeq = ++kaomojiRequestSeq
        val cached = kaomojiCatalog
        if (cached != null) {
            val ordered = kaomojiHistory.orderCatalog(cached)
            if (ordered.isEmpty()) return false
            host.setKaomojiCandidates(ordered)
            return true
        }
        ensureKaomojiCatalog {
            if (requestSeq == kaomojiRequestSeq &&
                !host.isDestroyed &&
                host.isKeyboardShown &&
                host.hasAttachedView() &&
                !host.isFullPageActive &&
                !host.isDriverComposing &&
                host.activeCapabilities.usesComposingEngine &&
                host.chineseEligible
            ) {
                val ordered = kaomojiCatalog?.let(kaomojiHistory::orderCatalog).orEmpty()
                if (ordered.isNotEmpty()) {
                    host.setKaomojiCandidates(ordered)
                }
            }
        }
        return true
    }

    fun refreshKaomojiIfActive() {
        if (!host.hasAttachedView() || !host.isKaomojiActive) return
        val cached = kaomojiCatalog
        if (cached != null) {
            val list = kaomojiHistory.orderCatalog(cached)
            if (list.isNotEmpty()) host.setKaomojiCandidates(list)
        } else {
            ensureKaomojiCatalog {
                if (!host.isDestroyed && host.hasAttachedView() && host.isKaomojiActive) {
                    val list = kaomojiCatalog?.let(kaomojiHistory::orderCatalog).orEmpty()
                    if (list.isNotEmpty()) host.setKaomojiCandidates(list)
                }
            }
        }
    }

    fun restoreKaomojiStripIfEligible() {
        if (!host.activeCapabilities.usesComposingEngine || !host.chineseEligible) return
        openKaomojiStripAsync()
    }

    fun rimeErrorText(error: RimeAssets.Error): String = when (error) {
        RimeAssets.Error.NO_SPACE -> KeyboardStrings.rimeNoSpace(RimeAssets.requiredSpaceMb(context))
        RimeAssets.Error.UNSUPPORTED -> KeyboardStrings.RIME_UNSUPPORTED
        RimeAssets.Error.VERSION_MISMATCH -> KeyboardStrings.RIME_VERSION_MISMATCH
        RimeAssets.Error.EXTRACT_FAILED -> KeyboardStrings.RIME_EXTRACT_FAILED
    }

    fun destroy() {
        invalidateKaomojiRequest()
        background?.shutdown()
        background = null
    }

    private fun ensureChinesePredictor() {
        if (host.isDestroyed || chinesePredictor != null) return
        chinesePredictionLoader.ensureLoaded { predictor ->
            if (host.isDestroyed) return@ensureLoaded
            chinesePredictor = predictor
            host.onChinesePredictorReady()
        }
    }

    private fun ensureKaomojiCatalog(onReady: (() -> Unit)? = null) {
        if (host.isDestroyed) return
        if (kaomojiCatalog != null) {
            onReady?.invoke()
            return
        }
        kaomojiLoader.ensureLoaded { loaded ->
            if (host.isDestroyed) return@ensureLoaded
            if (loaded.isNotEmpty()) {
                kaomojiCatalog = loaded
            }
            onReady?.invoke()
        }
    }

    private fun backgroundExecutor(): ExecutorService {
        background?.let { return it }
        return ThreadPoolExecutor(
            1,
            1,
            30L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(),
        ) { runnable ->
            Thread(runnable, "engine-loader").apply { isDaemon = true }
        }.apply {
            allowCoreThreadTimeOut(true)
        }.also { background = it }
    }
}
