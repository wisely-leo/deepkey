package com.copydeep.deepkey.ime.chinese

import android.content.Context
import android.util.Log
import com.copydeep.deepkey.core.model.CandidateSelection
import com.copydeep.deepkey.core.model.CandidateSource
import com.copydeep.deepkey.core.model.ChineseEngine
import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.core.model.PinyinTapHint
import com.copydeep.deepkey.core.model.ResolvedCandidate
import com.copydeep.deepkey.ime.StoragePaths
import com.copydeep.deepkey.ime.prediction.Lexicon
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * librime-backed [ChineseEngine] supporting both full-pinyin (`rime_ice`) and
 * 9-key (`t9`) schemas over the same shared dictionary and user database.
 *
 * Delegates cross-thread coalescing/barriers to [RimeQueryScheduler], candidate
 * extraction/filtering/shadow-correction merging to [RimeCandidatePipeline],
 * and provisional T9 echo to [T9ProvisionalEchoTracker].
 *
 * Mutable buffers (`qwertyBuffer`, `t9Buffer`), visible [state], and resolved
 * candidates remain strictly main-thread confined.
 */
class RimeChineseEngine constructor(
    private val session: Long,
    initialSchema: ChineseSchema = ChineseSchema.QWERTY,
    initialFuzzyPinyin: Boolean = true,
    initialPinyinCorrection: Boolean = true,
    initialMixedEnglish: Boolean = true,
    initialFallbackEnglishLexicon: Lexicon? = null,
    queryExecutor: Executor? = null,
    mainExecutor: Executor? = null,
    private val onAsyncStateUpdated: ((ComposingState) -> Unit)? = null,
    private val bridge: NativeBridge = RealNativeBridge,
) : ChineseEngine {

    interface NativeBridge {
        fun selectSchema(session: Long, schemaId: String): Boolean
        fun setOption(session: Long, option: String, value: Boolean)
        fun setInput(session: Long, input: String): Boolean
        fun menu(session: Long, limit: Int, spans: IntArray, comments: Array<String?>?): Array<String>?
        fun select(session: Long, index: Int): String?
        fun clear(session: Long)
        fun destroySession(session: Long)
    }

    private object RealNativeBridge : NativeBridge {
        override fun selectSchema(session: Long, schemaId: String): Boolean =
            RimeNative.nativeSelectSchema(session, schemaId)

        override fun setOption(session: Long, option: String, value: Boolean) =
            RimeNative.nativeSetOption(session, option, value)

        override fun setInput(session: Long, input: String): Boolean =
            RimeNative.nativeSetInput(session, input)

        override fun menu(
            session: Long,
            limit: Int,
            spans: IntArray,
            comments: Array<String?>?,
        ): Array<String>? = RimeNative.nativeMenu(session, limit, spans, comments)

        override fun select(session: Long, index: Int): String? =
            RimeNative.nativeSelect(session, index)

        override fun clear(session: Long) = RimeNative.nativeClear(session)

        override fun destroySession(session: Long) = RimeNative.nativeDestroySession(session)
    }

    private val scheduler = RimeQueryScheduler(queryExecutor, mainExecutor)
    private val pipeline = RimeCandidatePipeline()
    private val t9Echo = T9ProvisionalEchoTracker()

    // Main-thread confined state.
    private var activeSchema: ChineseSchema = initialSchema
    private var fuzzyPinyinEnabled: Boolean = initialFuzzyPinyin
    private var pinyinCorrectionEnabled: Boolean = initialPinyinCorrection
    private var mixedEnglishEnabled: Boolean = initialMixedEnglish

    @Volatile
    private var desiredSchemaId: String = initialSchema.resolveSchemaId(initialFuzzyPinyin)
    // Guarded by scheduler's nativeLock.
    private var appliedSchemaId: String = desiredSchemaId

    @Volatile
    private var fallbackEnglishLexicon: Lexicon? = initialFallbackEnglishLexicon
    private var qwertyBuffer = ""
    private val qwertyTapHints = ArrayList<PinyinTapHint>()
    private val t9Buffer = T9InputBuffer()
    private var state: ComposingState? = null
    private var resolvedCandidates: List<ResolvedCandidate> = emptyList()
    private var learningEnabled = true
    private var currentQueryLimit: Int = 0
    private var currentQueryHasMore: Boolean = false
    private var currentQueryReusedSession: Boolean = false
    private var expansionRequestedForSeq: Long = -1L

    override val schema: ChineseSchema
        get() = activeSchema

    override val composing: ComposingState?
        get() = if (scheduler.isClosing) null else state

    override fun literalText(): String? {
        if (scheduler.isClosing) return null
        val current = state ?: return null
        return if (isT9) t9Echo.literalText(current.text) else current.text
    }

    private val isT9: Boolean
        get() = activeSchema == ChineseSchema.T9

    override fun setSchema(schema: ChineseSchema): Boolean =
        configure(schema, fuzzyPinyinEnabled, pinyinCorrectionEnabled, mixedEnglishEnabled)

    override fun setFuzzyPinyinEnabled(enabled: Boolean): Boolean =
        configure(activeSchema, enabled, pinyinCorrectionEnabled, mixedEnglishEnabled)

    override fun setPinyinCorrectionEnabled(enabled: Boolean): Boolean =
        configure(activeSchema, fuzzyPinyinEnabled, enabled, mixedEnglishEnabled)

    override fun setMixedEnglishEnabled(enabled: Boolean): Boolean =
        configure(activeSchema, fuzzyPinyinEnabled, pinyinCorrectionEnabled, enabled)

    override fun configure(
        schema: ChineseSchema,
        fuzzyPinyin: Boolean,
        pinyinCorrection: Boolean,
        mixedEnglish: Boolean,
    ): Boolean {
        if (scheduler.isClosing || session == 0L) return false
        if (activeSchema == schema &&
            fuzzyPinyinEnabled == fuzzyPinyin &&
            pinyinCorrectionEnabled == pinyinCorrection &&
            mixedEnglishEnabled == mixedEnglish
        ) {
            return true
        }
        val prevSchemaId = activeSchema.resolveSchemaId(fuzzyPinyinEnabled)
        val nextSchemaId = schema.resolveSchemaId(fuzzyPinyin)
        if (prevSchemaId == nextSchemaId) {
            val qwertyOptionChanged = activeSchema == ChineseSchema.QWERTY &&
                schema == ChineseSchema.QWERTY &&
                (mixedEnglishEnabled != mixedEnglish || pinyinCorrectionEnabled != pinyinCorrection)
            activeSchema = schema
            fuzzyPinyinEnabled = fuzzyPinyin
            pinyinCorrectionEnabled = pinyinCorrection
            mixedEnglishEnabled = mixedEnglish
            if (qwertyOptionChanged && state != null) {
                reset()
            }
            return true
        }
        val ok = selectCompiledSchema(nextSchemaId)
        if (ok) {
            activeSchema = schema
            fuzzyPinyinEnabled = fuzzyPinyin
            pinyinCorrectionEnabled = pinyinCorrection
            mixedEnglishEnabled = mixedEnglish
        }
        return ok
    }

    private fun selectCompiledSchema(schemaId: String): Boolean {
        val prevDesired = desiredSchemaId
        val seq = scheduler.nextEpochSeq()
        clearLocalState()
        desiredSchemaId = schemaId
        if (scheduler.isAsync) {
            val scheduled = scheduler.scheduleNativeWork(seq) {
                ensureSchemaAppliedLocked()
            }
            if (scheduled) return true
        }
        val ok = scheduler.withNativeLock {
            if (scheduler.isClosing) return@withNativeLock false
            ensureSchemaAppliedLocked()
        }
        if (!ok) {
            desiredSchemaId = prevDesired
        }
        return ok
    }

    private fun ensureSchemaAppliedLocked(): Boolean {
        val target = desiredSchemaId
        if (appliedSchemaId == target) return true
        scheduler.invalidateNativeCacheLocked()
        bridge.clear(session)
        if (!bridge.selectSchema(session, target)) return false
        bridge.setOption(session, "ascii_mode", false)
        appliedSchemaId = target
        return true
    }

    override fun setLearningEnabled(enabled: Boolean) {
        learningEnabled = enabled
    }

    /** Attaches the shared read-only English QuickType lexicon for Layer 2 mixed-English fallback. */
    fun setFallbackEnglishLexicon(lexicon: Lexicon?) {
        val previous = fallbackEnglishLexicon
        fallbackEnglishLexicon = lexicon
        if (previous !== lexicon &&
            lexicon != null &&
            !lexicon.isEmpty &&
            !scheduler.isClosing &&
            !scheduler.deferredQueryPending &&
            !isT9 &&
            mixedEnglishEnabled &&
            state != null &&
            qwertyBuffer.length >= MixedEnglishCatalog.MIN_KEY_LENGTH
        ) {
            refreshAfterEdit(T9ProvisionalEchoTracker.EditHint.Flush)
        }
    }

    override fun input(letter: Char): ComposingState? = input(letter, tapHint = null)

    override fun input(letter: Char, tapHint: PinyinTapHint?): ComposingState? {
        if (scheduler.isClosing) return null
        scheduler.bumpPreviewSeq()
        scheduler.deferredQueryPending = false
        if (isT9) {
            if (!t9Buffer.append(letter)) return state
            return refreshAfterEdit(T9ProvisionalEchoTracker.EditHint.Input(letter.lowercaseChar()))
        }
        val lower = letter.lowercaseChar()
        if (lower !in 'a'..'z' || qwertyBuffer.length >= ChineseEngine.MAX_BUFFER) return state
        qwertyBuffer += lower
        qwertyTapHints.add(
            tapHint?.takeIf { it.primaryChar == lower } ?: PinyinTapHint(lower),
        )
        return refreshAfterEdit(T9ProvisionalEchoTracker.EditHint.Input(lower))
    }

    override fun backspace(): ComposingState? = backspace(deferQuery = false)

    override fun backspace(deferQuery: Boolean): ComposingState? {
        if (scheduler.isClosing) return null
        scheduler.bumpPreviewSeq()
        val rawShrank: Boolean
        if (isT9) {
            val beforeLen = t9Buffer.rawInput.length
            if (!t9Buffer.backspace()) return null
            rawShrank = t9Buffer.rawInput.length < beforeLen
        } else {
            if (qwertyBuffer.isEmpty()) return null
            qwertyBuffer = qwertyBuffer.dropLast(1)
            if (qwertyTapHints.isNotEmpty()) qwertyTapHints.removeAt(qwertyTapHints.lastIndex)
            rawShrank = true
        }
        val hint = T9ProvisionalEchoTracker.EditHint.Backspace(rawShrank)
        if (currentQuery().isEmpty()) {
            val seq = scheduler.nextEpochSeq()
            clearLocalState()
            scheduler.scheduleClearNative(seq, session, bridge)
            return null
        }
        if (deferQuery) {
            scheduler.nextSeq()
            scheduler.deferredQueryPending = true
            val provisional = buildProvisionalState(state, hint)
            state = provisional
            return provisional
        }
        scheduler.deferredQueryPending = false
        return refreshAfterEdit(hint)
    }

    override fun flushDeferredQuery(): ComposingState? {
        if (scheduler.isClosing) return null
        if (!scheduler.deferredQueryPending) return state
        scheduler.deferredQueryPending = false
        if (currentQuery().isEmpty()) return null
        return refreshAfterEdit(T9ProvisionalEchoTracker.EditHint.Flush)
    }

    override fun selectPinyin(index: Int): ComposingState? {
        if (scheduler.isClosing) return null
        if (!isT9) return state
        if (!t9Buffer.selectPinyin(index)) return state
        scheduler.deferredQueryPending = false
        return refreshAfterEdit(T9ProvisionalEchoTracker.EditHint.PinyinChange)
    }

    override fun cyclePinyin(): ComposingState? {
        if (scheduler.isClosing) return null
        if (!isT9) return state
        if (!t9Buffer.cyclePinyin()) return state
        scheduler.deferredQueryPending = false
        return refreshAfterEdit(T9ProvisionalEchoTracker.EditHint.PinyinChange)
    }

    override fun expandCandidates(): ComposingState? {
        if (scheduler.isClosing || scheduler.deferredQueryPending || state == null) return state
        val query = currentQuery()
        if (query.isEmpty()) return state
        val inFlight = scheduler.needsSyncBarrier()
        if (!inFlight && (!currentQueryHasMore || currentQueryLimit >= RimeCandidatePipeline.MENU_LIMIT)) {
            return state
        }
        val activeSeq = scheduler.currentQuerySeq
        if (expansionRequestedForSeq == activeSeq) return state
        val reuseSession = if (inFlight) {
            scheduler.pendingReuseSession
        } else {
            currentQueryReusedSession
        }
        val next = if (scheduler.isAsync) {
            refreshAsync(
                reuseSession = reuseSession,
                hint = T9ProvisionalEchoTracker.EditHint.Expand,
                bumpResetEpoch = false,
                menuLimit = RimeCandidatePipeline.MENU_LIMIT,
                allowSameQuerySkipSetInput = !inFlight,
            )
        } else {
            refreshSync(
                reuseSession = reuseSession,
                bumpResetEpoch = false,
                menuLimit = RimeCandidatePipeline.MENU_LIMIT,
                allowSameQuerySkipSetInput = !inFlight,
            )
        }
        expansionRequestedForSeq = scheduler.currentQuerySeq
        return next
    }

    override fun select(index: Int): CandidateSelection? =
        selectInternal(
            index = index,
            allowAsyncRemaining = scheduler.isAsync,
            menuLimit = defaultTypingMenuLimit(),
        )

    private fun selectInternal(
        index: Int,
        allowAsyncRemaining: Boolean,
        menuLimit: Int,
    ): CandidateSelection? {
        if (scheduler.isClosing) return null
        val query = currentQuery()
        if (query.isEmpty()) return null
        val targetSeq = scheduler.currentQuerySeq
        val needsSync = scheduler.needsSyncBarrier()
        val reuseSession = scheduler.pendingReuseSession && !scheduler.deferredQueryPending
        val hintsSnapshot = if (needsSync && !reuseSession) snapshotTapHints() else emptyList()
        val correctionEnabled = pinyinCorrectionEnabled && !reuseSession
        val fuzzyEnabled = fuzzyPinyinEnabled
        val mixedEnabled = mixedEnglishEnabled
        val fallbackLexicon = fallbackEnglishLexicon
        val effectiveMenuLimit = if (index >= menuLimit) {
            RimeCandidatePipeline.MENU_LIMIT
        } else {
            menuLimit
        }

        // Pre-compute strategy outside nativeLock whenever a cache reuse cannot happen
        // (deferredQueryPending is true) or after a fast lock probe misses the cache.
        var precomputedStrategy: RimeCandidatePipeline.QueryStrategy? =
            if (needsSync && scheduler.deferredQueryPending) {
                pipeline.resolveStrategy(
                    query = query,
                    t9 = isT9,
                    tapHints = hintsSnapshot,
                    correctionEnabled = correctionEnabled,
                    fuzzyEnabled = fuzzyEnabled,
                    mixedEnglishEnabled = mixedEnabled,
                    fallbackEnglishLexicon = fallbackLexicon,
                )
            } else {
                null
            }
        if (needsSync && precomputedStrategy == null) {
            val hitCached = scheduler.withNativeLock {
                if (scheduler.isClosing) return null
                scheduler.tryReuseCompletedLocked(targetSeq) != null
            }
            if (!hitCached) {
                precomputedStrategy = pipeline.resolveStrategy(
                    query = query,
                    t9 = isT9,
                    tapHints = hintsSnapshot,
                    correctionEnabled = correctionEnabled,
                    fuzzyEnabled = fuzzyEnabled,
                    mixedEnglishEnabled = mixedEnabled,
                    fallbackEnglishLexicon = fallbackLexicon,
                )
            }
        }

        var chosen: ResolvedCandidate? = null
        var syncResult: RimeCandidatePipeline.QueryResult? = null
        var syncSeq = targetSeq
        var earlyFail = false

        scheduler.withNativeLock {
            if (scheduler.isClosing) return null
            if (!ensureSchemaAppliedLocked()) {
                earlyFail = true
                return@withNativeLock
            }
            if (needsSync) {
                val cached = scheduler.tryReuseCompletedLocked(targetSeq)
                if (cached != null && (index < cached.candidates.size || !cached.hasMoreCandidates)) {
                    syncResult = cached
                    syncSeq = targetSeq
                } else {
                    syncSeq = scheduler.nextSeq()
                    val strategy = precomputedStrategy ?: pipeline.resolveStrategy(
                        query = query,
                        t9 = isT9,
                        tapHints = hintsSnapshot,
                        correctionEnabled = correctionEnabled,
                        fuzzyEnabled = fuzzyEnabled,
                        mixedEnglishEnabled = mixedEnabled,
                        fallbackEnglishLexicon = fallbackLexicon,
                    )
                    val executed = pipeline.executeQueryLocked(
                        session = session,
                        bridge = bridge,
                        query = query,
                        t9 = isT9,
                        reuseSession = reuseSession,
                        strategy = strategy,
                        onSessionQueryUpdated = { scheduler.nativeSessionQuery = it },
                        menuLimit = effectiveMenuLimit,
                    )
                    scheduler.recordCompletedLocked(syncSeq, executed)
                    syncResult = executed
                }
            }
            val candidates = syncResult?.candidates ?: resolvedCandidates
            val item = candidates.getOrNull(index)
            if (item == null) {
                earlyFail = true
                return@withNativeLock
            }
            chosen = item
            if (learningEnabled) {
                when (val source = item.source) {
                    is CandidateSource.RimeRaw -> {
                        if (scheduler.nativeSessionQuery != query) {
                            pipeline.prepareSelectionMenuLocked(session, bridge, query, source.originalIndex)
                        }
                        scheduler.invalidateNativeCacheLocked()
                        if (bridge.select(session, source.originalIndex) == null) {
                            earlyFail = true
                            return@withNativeLock
                        }
                    }
                    is CandidateSource.RimeShadow -> {
                        if (scheduler.nativeSessionQuery != source.shadowQuery) {
                            pipeline.prepareSelectionMenuLocked(
                                session,
                                bridge,
                                source.shadowQuery,
                                source.originalIndex,
                            )
                        }
                        scheduler.invalidateNativeCacheLocked()
                        if (bridge.select(session, source.originalIndex) == null) {
                            earlyFail = true
                            return@withNativeLock
                        }
                    }
                    CandidateSource.MixedEnglish -> {
                        // Curated mixed-English commits stay out of Rime's Chinese userdb.
                    }
                }
            }
        }

        if (earlyFail) {
            val updated = syncResult?.let { applyExactQueryResult(syncSeq, it) }
            scheduler.deferredQueryPending = false
            scheduler.pendingReuseSession = false
            if (updated != null) onAsyncStateUpdated?.invoke(updated)
            return null
        }

        val item = chosen ?: return null
        syncResult?.let { applyExactQueryResult(syncSeq, it) }
        scheduler.deferredQueryPending = false
        scheduler.pendingReuseSession = false
        expansionRequestedForSeq = -1L

        val consumed = if (item.consumedRawLength <= 0) {
            query.length
        } else {
            item.consumedRawLength.coerceAtMost(query.length)
        }
        if (isT9) {
            t9Buffer.consumeRimePrefix(consumed)
        } else {
            qwertyBuffer = qwertyBuffer.substring(consumed)
            val dropHints = consumed.coerceAtMost(qwertyTapHints.size)
            if (dropHints > 0) qwertyTapHints.subList(0, dropHints).clear()
        }
        // A consumed span can end right on a manual separator; the leftover
        // spelling must not start with one.
        val remaining = currentQuery().trimStart('\'')
        if (remaining.isEmpty()) {
            val seq = scheduler.nextEpochSeq()
            clearLocalState()
            scheduler.scheduleClearNative(seq, session, bridge)
            return CandidateSelection(item.text, null)
        }
        val selectedWasRaw = item.source is CandidateSource.RimeRaw
        val canReuseSession = learningEnabled &&
            selectedWasRaw &&
            (!isT9 || query.substring(consumed) == remaining)
        val next = if (allowAsyncRemaining) {
            refreshAsync(
                reuseSession = canReuseSession,
                hint = T9ProvisionalEchoTracker.EditHint.PrefixRemaining,
                bumpResetEpoch = true,
                menuLimit = menuLimit,
            )
        } else {
            refreshSync(
                reuseSession = canReuseSession,
                bumpResetEpoch = true,
                menuLimit = menuLimit,
            )
        }
        return CandidateSelection(item.text, next)
    }

    override fun commit(): String? {
        if (scheduler.isClosing || currentQuery().isEmpty()) return null
        val out = StringBuilder()
        var guard = 0
        while (guard++ < MAX_COMMIT_STEPS) {
            val selection = selectInternal(
                index = 0,
                allowAsyncRemaining = false,
                menuLimit = RimeCandidatePipeline.COMMIT_MENU_LIMIT,
            ) ?: break
            out.append(selection.committed)
            val remainingState = selection.state
            if (remainingState == null || remainingState.text.isEmpty()) {
                return out.toString().ifEmpty { null }
            }
        }
        // No candidate finished the input (or there were none): commit the
        // remaining raw reading too, without the manual separators.
        out.append(state?.text.orEmpty().filter { it in 'a'..'z' })
        reset()
        return out.toString().ifEmpty { null }
    }

    override fun restore(buffer: String, lockedPinyin: String?): ComposingState? =
        restoreInternal(buffer, lockedPinyin, async = false, deferQuery = false)

    override fun restoreAfterEdit(
        buffer: String,
        lockedPinyin: String?,
        deferQuery: Boolean,
    ): ComposingState? = restoreInternal(buffer, lockedPinyin, async = true, deferQuery = deferQuery)

    /**
     * Runs one throwaway query for [buffer] and puts the live rime input back.
     *
     * The menu is computed off the main thread on the same executor as regular
     * queries, so previews never block typing. Any state change bumps the
     * preview sequence and the queued task drops itself; the input is restored
     * inside the native lock so the cached menu of the live buffer stays valid.
     */
    override fun previewCandidates(buffer: String, onResult: (List<String>?) -> Unit) {
        if (scheduler.isClosing || isT9 || scheduler.deferredQueryPending) {
            onResult(null)
            return
        }
        val sanitized = ChineseEngine.sanitizePinyinBuffer(buffer)
        val query = currentQuery()
        if (sanitized.isEmpty() || sanitized == query || !scheduler.isAsync) {
            onResult(null)
            return
        }
        val seq = scheduler.nextPreviewSeq()
        val queued = scheduler.executePreview(
            seq = seq,
            computeLocked = {
                try {
                    pipeline.previewTextsLocked(session, bridge, sanitized)
                } finally {
                    // Preview mutated the live rime input: put the real
                    // spelling back so the cached menu stays selectable.
                    bridge.setInput(session, query)
                }
            },
            deliverOnMain = { texts -> onResult(texts) },
        )
        if (!queued) onResult(null)
    }

    private fun restoreInternal(
        buffer: String,
        lockedPinyin: String?,
        async: Boolean,
        deferQuery: Boolean,
    ): ComposingState? {
        if (scheduler.isClosing) return null
        val seq = scheduler.nextEpochSeq()
        val keptCandidates = state?.candidates.orEmpty()
        clearLocalState()
        if (isT9) {
            if (!t9Buffer.restore(buffer, lockedPinyin)) {
                scheduler.scheduleClearNative(seq, session, bridge)
                return null
            }
        } else {
            val sanitized = ChineseEngine.sanitizePinyinBuffer(buffer)
            if (sanitized.isEmpty()) {
                scheduler.scheduleClearNative(seq, session, bridge)
                return null
            }
            qwertyBuffer = sanitized
            qwertyTapHints.clear()
            for (ch in sanitized) qwertyTapHints.add(PinyinTapHint(ch))
        }
        if (deferQuery) {
            // Hold the candidate list frozen while the hold-delete repeat keeps
            // shrinking the buffer; flushDeferredQuery() runs the single query
            // when the finger lifts.
            scheduler.deferredQueryPending = true
            val provisional = restoreProvisional(keptCandidates)
            state = provisional
            return provisional
        }
        scheduler.deferredQueryPending = false
        if (async && scheduler.isAsync) {
            // Seed the provisional state with the previous candidates so the
            // candidate bar does not flash empty while the worker queries.
            state = restoreProvisional(keptCandidates)
            return refreshAsync(
                reuseSession = false,
                hint = T9ProvisionalEchoTracker.EditHint.Restore,
                bumpResetEpoch = true,
            )
        }
        return refreshSync(reuseSession = false, bumpResetEpoch = true)
    }

    /** State shown while a restore query is still running (or deferred). */
    private fun restoreProvisional(candidates: List<String>): ComposingState =
        if (isT9) {
            ComposingState(
                text = t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0),
                candidates = candidates,
                pinyinOptions = t9Buffer.pinyinOptions,
                selectedPinyinIndex = t9Buffer.selectedPinyinIndex,
                rawBuffer = t9Buffer.rawInput,
                lockedPinyin = t9Buffer.lockedPinyinSpec,
            )
        } else {
            ComposingState(qwertyBuffer, candidates)
        }

    override fun reset() {
        val seq = scheduler.nextEpochSeq()
        clearLocalState()
        if (!scheduler.isClosing && session != 0L) {
            scheduler.scheduleClearNative(seq, session, bridge)
        }
    }

    fun markClosing() {
        scheduler.markClosing()
        clearLocalState()
    }

    override fun close() {
        scheduler.closeSession(session, bridge)
    }

    fun markClosedLocally() {
        scheduler.markClosedLocally()
    }

    private fun currentQuery(): String = if (isT9) t9Buffer.rimeInput else qwertyBuffer

    private fun defaultTypingMenuLimit(): Int =
        if (scheduler.isAsync) {
            RimeCandidatePipeline.INITIAL_MENU_LIMIT
        } else {
            RimeCandidatePipeline.MENU_LIMIT
        }

    private fun refreshAfterEdit(hint: T9ProvisionalEchoTracker.EditHint): ComposingState? {
        expansionRequestedForSeq = -1L
        return if (scheduler.isAsync) {
            refreshAsync(
                reuseSession = false,
                hint = hint,
                bumpResetEpoch = false,
                menuLimit = RimeCandidatePipeline.INITIAL_MENU_LIMIT,
            )
        } else {
            refreshSync(
                reuseSession = false,
                bumpResetEpoch = false,
                menuLimit = RimeCandidatePipeline.MENU_LIMIT,
            )
        }
    }

    private fun refreshAsync(
        reuseSession: Boolean,
        hint: T9ProvisionalEchoTracker.EditHint,
        bumpResetEpoch: Boolean,
        menuLimit: Int = RimeCandidatePipeline.INITIAL_MENU_LIMIT,
        allowSameQuerySkipSetInput: Boolean = false,
    ): ComposingState? {
        if (scheduler.isClosing) return null
        scheduler.bumpPreviewSeq()
        val query = currentQuery()
        val seq = scheduler.nextSeq(bumpResetEpoch = bumpResetEpoch)
        if (query.isEmpty()) {
            scheduler.advanceResetEpoch(seq)
            clearLocalState()
            scheduler.scheduleClearNative(seq, session, bridge)
            return null
        }
        val previous = if (hint == T9ProvisionalEchoTracker.EditHint.PrefixRemaining) null else state
        val provisional = buildProvisionalState(previous, hint)
        state = provisional
        scheduler.pendingReuseSession = reuseSession
        currentQueryReusedSession = reuseSession

        val t9 = isT9
        val hintsSnapshot = if (reuseSession) emptyList() else snapshotTapHints()
        val correctionEnabled = pinyinCorrectionEnabled && !reuseSession
        val fuzzyEnabled = fuzzyPinyinEnabled
        val mixedEnabled = mixedEnglishEnabled
        val fallbackLexicon = fallbackEnglishLexicon
        val queued = scheduler.enqueueAsyncQuery(
            seq = seq,
            computeOutsideLock = {
                pipeline.resolveStrategy(
                    query = query,
                    t9 = t9,
                    tapHints = hintsSnapshot,
                    correctionEnabled = correctionEnabled,
                    fuzzyEnabled = fuzzyEnabled,
                    mixedEnglishEnabled = mixedEnabled,
                    fallbackEnglishLexicon = fallbackLexicon,
                )
            },
            runLocked = { strategy ->
                if (!ensureSchemaAppliedLocked()) return@enqueueAsyncQuery null
                val effectiveReuse = reuseSession ||
                    (allowSameQuerySkipSetInput && scheduler.nativeSessionQuery == query)
                pipeline.executeQueryLocked(
                    session = session,
                    bridge = bridge,
                    query = query,
                    t9 = t9,
                    reuseSession = effectiveReuse,
                    strategy = strategy,
                    onSessionQueryUpdated = { scheduler.nativeSessionQuery = it },
                    menuLimit = menuLimit,
                )
            },
            deliverOnMain = { result ->
                deliverAsyncResult(seq, query, result)
            },
        )
        if (!queued) {
            return refreshSync(
                reuseSession = reuseSession,
                bumpResetEpoch = bumpResetEpoch,
                menuLimit = menuLimit,
                allowSameQuerySkipSetInput = allowSameQuerySkipSetInput,
            )
        }
        return provisional
    }

    private fun buildProvisionalState(
        previous: ComposingState?,
        hint: T9ProvisionalEchoTracker.EditHint,
    ): ComposingState {
        val keptCandidates = previous?.candidates.orEmpty()
        val keptHasMore = previous?.hasMoreCandidates ?: false
        if (!isT9) {
            return ComposingState(
                text = qwertyBuffer,
                candidates = keptCandidates,
                hasMoreCandidates = keptHasMore,
            )
        }
        val displayText = t9Echo.buildProvisionalText(
            previousText = previous?.text,
            hint = hint,
            pendingQueryCount = scheduler.pendingCount,
            t9Buffer = t9Buffer,
        )
        return ComposingState(
            text = displayText,
            candidates = keptCandidates,
            pinyinOptions = t9Buffer.pinyinOptions,
            selectedPinyinIndex = t9Buffer.selectedPinyinIndex,
            rawBuffer = t9Buffer.rawInput,
            lockedPinyin = t9Buffer.lockedPinyinSpec,
            hasMoreCandidates = keptHasMore,
        )
    }

    private fun deliverAsyncResult(
        seq: Long,
        queryAtIssue: String,
        result: RimeCandidatePipeline.QueryResult,
    ) {
        if (state == null || scheduler.isStaleDelivery(seq)) return
        if (scheduler.isExactDelivery(seq)) {
            val next = applyExactQueryResult(seq, result)
            onAsyncStateUpdated?.invoke(next)
            return
        }
        val liveQuery = currentQuery()
        if (!liveQuery.startsWith(queryAtIssue)) return
        scheduler.markProgressiveDisplayed(seq)
        t9Echo.clear()
        val next = buildComposingState(result)
        state = next
        onAsyncStateUpdated?.invoke(next)
    }

    private fun refreshSync(
        reuseSession: Boolean,
        bumpResetEpoch: Boolean,
        menuLimit: Int = defaultTypingMenuLimit(),
        allowSameQuerySkipSetInput: Boolean = false,
    ): ComposingState? {
        if (scheduler.isClosing) return null
        scheduler.bumpPreviewSeq()
        val query = currentQuery()
        val seq = scheduler.nextSeq(bumpResetEpoch = bumpResetEpoch)
        if (query.isEmpty()) {
            scheduler.advanceResetEpoch(seq)
            clearLocalState()
            scheduler.withNativeLock {
                if (scheduler.isClosing) return@withNativeLock
                scheduler.invalidateNativeCacheLocked()
                bridge.clear(session)
            }
            return null
        }
        currentQueryReusedSession = reuseSession
        val strategy = pipeline.resolveStrategy(
            query = query,
            t9 = isT9,
            tapHints = if (reuseSession) emptyList() else snapshotTapHints(),
            correctionEnabled = pinyinCorrectionEnabled && !reuseSession,
            fuzzyEnabled = fuzzyPinyinEnabled,
            mixedEnglishEnabled = mixedEnglishEnabled,
            fallbackEnglishLexicon = fallbackEnglishLexicon,
        )
        val result = scheduler.withNativeLock {
            if (scheduler.isClosing || !ensureSchemaAppliedLocked()) return@withNativeLock null
            val effectiveReuse = reuseSession ||
                (allowSameQuerySkipSetInput && scheduler.nativeSessionQuery == query)
            val executed = pipeline.executeQueryLocked(
                session = session,
                bridge = bridge,
                query = query,
                t9 = isT9,
                reuseSession = effectiveReuse,
                strategy = strategy,
                onSessionQueryUpdated = { scheduler.nativeSessionQuery = it },
                menuLimit = menuLimit,
            )
            scheduler.recordCompletedLocked(seq, executed)
            executed
        } ?: return null
        return applyExactQueryResult(seq, result)
    }

    private fun snapshotTapHints(): List<PinyinTapHint> =
        if (!isT9 && pinyinCorrectionEnabled && qwertyTapHints.isNotEmpty()) {
            ArrayList(qwertyTapHints)
        } else {
            emptyList()
        }

    private fun applyExactQueryResult(
        seq: Long,
        result: RimeCandidatePipeline.QueryResult,
    ): ComposingState {
        resolvedCandidates = result.candidates
        currentQueryLimit = result.menuLimit
        currentQueryHasMore = result.hasMoreCandidates
        scheduler.markExactApplied(seq)
        t9Echo.clear()
        val next = buildComposingState(result)
        state = next
        return next
    }

    private fun buildComposingState(result: RimeCandidatePipeline.QueryResult): ComposingState =
        if (isT9) {
            ComposingState(
                text = t9Buffer.formatDisplayText(result.firstComment, result.firstEnd),
                candidates = result.texts,
                pinyinOptions = t9Buffer.pinyinOptions,
                selectedPinyinIndex = t9Buffer.selectedPinyinIndex,
                rawBuffer = t9Buffer.rawInput,
                lockedPinyin = t9Buffer.lockedPinyinSpec,
                hasMoreCandidates = result.hasMoreCandidates,
            )
        } else {
            ComposingState(
                text = qwertyBuffer,
                candidates = result.texts,
                hasMoreCandidates = result.hasMoreCandidates,
            )
        }

    private fun clearLocalState() {
        scheduler.bumpPreviewSeq()
        qwertyBuffer = ""
        qwertyTapHints.clear()
        t9Buffer.clear()
        state = null
        resolvedCandidates = emptyList()
        currentQueryLimit = 0
        currentQueryHasMore = false
        currentQueryReusedSession = false
        expansionRequestedForSeq = -1L
        scheduler.clearMainThreadTracking()
        t9Echo.clear()
    }

    companion object {
        private const val TAG = "RimeChineseEngine"
        private const val MAX_COMMIT_STEPS = ChineseEngine.MAX_BUFFER

        internal fun isEnglishCandidate(text: String): Boolean =
            RimeCandidatePipeline.isEnglishCandidate(text)

        internal fun prepare(
            context: Context,
            version: String,
            executor: Executor,
            mainExecutor: Executor? = null,
            initialSchema: ChineseSchema = ChineseSchema.QWERTY,
            initialFuzzyPinyin: Boolean = true,
            initialPinyinCorrection: Boolean = true,
            initialMixedEnglish: Boolean = true,
            shouldContinue: () -> Boolean = { true },
            onNativeStarted: () -> Unit = {},
            onNativeStopped: () -> Unit = {},
            onAsyncStateUpdated: ((ComposingState) -> Unit)? = null,
            onReady: (RimeChineseEngine) -> Unit,
            onError: (RimeAssets.Error) -> Unit,
        ) {
            val app = context.applicationContext
            RimeAssets.ensure(
                app,
                onReady = {
                    if (!shouldContinue()) return@ensure
                    try {
                        executor.execute {
                            if (!shouldContinue()) return@execute
                            try {
                                val shared = StoragePaths.rimeSharedDir(app)
                                val user = StoragePaths.rimeUserDir(app)
                                user.mkdirs()

                                if (!RimeNative.nativeStart(shared.path, user.path, version)) {
                                    onNativeStopped()
                                    onError(RimeAssets.Error.EXTRACT_FAILED)
                                    return@execute
                                }
                                onNativeStarted()
                                val session = RimeNative.nativeCreateSession()
                                if (session == 0L) {
                                    RimeNative.nativeStop()
                                    onNativeStopped()
                                    onError(RimeAssets.Error.EXTRACT_FAILED)
                                    return@execute
                                }
                                if (!RimeNative.nativeSelectSchema(
                                        session,
                                        initialSchema.resolveSchemaId(initialFuzzyPinyin),
                                    )
                                ) {
                                    RimeNative.nativeDestroySession(session)
                                    RimeNative.nativeStop()
                                    onNativeStopped()
                                    onError(RimeAssets.Error.EXTRACT_FAILED)
                                    return@execute
                                }
                                RimeNative.nativeSetOption(session, "ascii_mode", false)
                                onReady(
                                    RimeChineseEngine(
                                        session = session,
                                        initialSchema = initialSchema,
                                        initialFuzzyPinyin = initialFuzzyPinyin,
                                        initialPinyinCorrection = initialPinyinCorrection,
                                        initialMixedEnglish = initialMixedEnglish,
                                        queryExecutor = if (mainExecutor != null) executor else null,
                                        mainExecutor = mainExecutor,
                                        onAsyncStateUpdated = onAsyncStateUpdated,
                                    ),
                                )
                            } catch (error: Throwable) {
                                Log.w(TAG, "prepare failed", error)
                                RimeNative.nativeStop()
                                onNativeStopped()
                                onError(RimeAssets.Error.EXTRACT_FAILED)
                            }
                        }
                    } catch (_: RejectedExecutionException) {
                        onError(RimeAssets.Error.EXTRACT_FAILED)
                    }
                },
                onError = onError,
            )
        }
    }
}
