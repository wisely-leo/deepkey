package com.copydeep.deepkey.ime.chinese

import android.content.Context
import android.util.Log
import com.copydeep.deepkey.ime.StoragePaths
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * librime-backed Chinese engine supporting both full-pinyin (`rime_ice`) and
 * 9-key (`t9`) schemas over the same shared dictionary and user database.
 * The native library and prebuilt tree are prepared on a dedicated background
 * executor; until [prepare] succeeds the service uses [PendingChineseEngine]
 * so typing never blocks.
 *
 * When constructed with [queryExecutor] + [mainExecutor] (production path,
 * reusing [com.copydeep.deepkey.ime.RimeController]'s single-thread
 * `rime-engine` executor), heavy `nativeSetInput + nativeMenu` queries run off
 * the UI thread:
 * - Queued intermediate tasks coalesce before starting (`seq != querySeq`),
 *   while already-completed forward queries still deliver progressively
 *   (`seq > displayedSeq && liveQuery.startsWith(queryAtIssue)`) to prevent UI
 *   starvation when long random T9 queries exceed typing cadence.
 * - Press-and-hold delete repeat uses [backspace]`(deferQuery = true)` to keep
 *   candidates frozen with zero native queries until [flushDeferredQuery] runs
 *   on release (matching iOS 18's two-update contract).
 * - [select] and [commit] enforce a sync barrier that reuses the latest
 *   in-flight result under [nativeLock] whenever it matches the target buffer.
 *
 * Mutable buffers (`qwertyBuffer`, `t9Buffer`), visible [state], and selection
 * arrays remain strictly main-thread confined.
 *
 * Per-instance [close] only destroys this session. Process-global
 * [RimeNative.nativeStart] / [RimeNative.nativeStop] lifecycle is serialized
 * by [com.copydeep.deepkey.ime.RimeController].
 *
 * Rime counts candidate ends in UTF-8 bytes. Both QWERTY pinyin and T9 queries
 * are pure ASCII, so the spans map directly to character offsets.
 */
class RimeChineseEngine internal constructor(
    private val session: Long,
    initialSchema: ChineseSchema = ChineseSchema.QWERTY,
    private val queryExecutor: Executor? = null,
    private val mainExecutor: Executor? = null,
    private val onAsyncStateUpdated: ((ComposingState) -> Unit)? = null,
    private val bridge: NativeBridge = RealNativeBridge,
) : ChineseEngine {

    internal interface NativeBridge {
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

    private data class QueryResult(
        val texts: List<String>,
        val originalIndices: IntArray,
        val ends: IntArray,
        val firstComment: String?,
        val firstEnd: Int,
    )

    private sealed interface EditHint {
        data class Input(val ch: Char) : EditHint
        data class Backspace(val rawShrank: Boolean) : EditHint
        data object PinyinChange : EditHint
        data object Flush : EditHint
        data object Restore : EditHint
        data object PrefixRemaining : EditHint
    }

    // Main-thread confined state.
    private var activeSchema: ChineseSchema = initialSchema
    private var qwertyBuffer = ""
    private val t9Buffer = T9InputBuffer()
    private var state: ComposingState? = null
    private var lastTexts: List<String> = emptyList()
    private var lastEnds = IntArray(0)
    private var lastOriginalIndices = IntArray(0)
    private var learningEnabled = true
    private var syncedSeq = 0L
    private var displayedSeq = 0L
    private var deferredQueryPending = false

    // Cross-thread coordination (sequence numbers + native scratch lock).
    private val querySeq = AtomicLong(0L)
    private val resetEpochSeq = AtomicLong(0L)
    /** Bumped whenever the live buffer changes, so a queued preview cannot run stale. */
    private val previewSeq = AtomicLong(0L)
    private val pendingQueryCount = AtomicInteger(0)
    private val closing = AtomicBoolean(false)
    private val sessionDestroyed = AtomicBoolean(false)
    private val nativeLock = Any()
    private val nativeMenuSpans = IntArray(MENU_LIMIT + 1)
    private val nativeMenuComments = arrayOfNulls<String>(MENU_LIMIT)
    private var lastCompletedSeq = 0L
    private var lastCompletedResult: QueryResult? = null

    private val isAsync: Boolean
        get() = queryExecutor != null && mainExecutor != null

    override val schema: ChineseSchema
        get() = activeSchema

    override val composing: ComposingState?
        get() = if (closing.get()) null else state

    private val isT9: Boolean
        get() = activeSchema == ChineseSchema.T9

    override fun setSchema(schema: ChineseSchema): Boolean {
        if (closing.get() || session == 0L) return false
        if (activeSchema == schema) return true
        val seq = querySeq.incrementAndGet()
        resetEpochSeq.set(seq)
        clearLocalState()
        val ok = synchronized(nativeLock) {
            invalidateNativeCacheLocked()
            bridge.clear(session)
            if (!bridge.selectSchema(session, schema.schemaId)) return false
            bridge.setOption(session, "ascii_mode", false)
            true
        }
        if (ok) activeSchema = schema
        return ok
    }

    override fun setLearningEnabled(enabled: Boolean) {
        learningEnabled = enabled
    }

    override fun input(letter: Char): ComposingState? {
        if (closing.get()) return null
        previewSeq.incrementAndGet()
        deferredQueryPending = false
        if (isT9) {
            if (!t9Buffer.append(letter)) return state
            return refreshAfterEdit(EditHint.Input(letter.lowercaseChar()))
        }
        val lower = letter.lowercaseChar()
        if (lower !in 'a'..'z' || qwertyBuffer.length >= ChineseEngine.MAX_BUFFER) return state
        qwertyBuffer += lower
        return refreshAfterEdit(EditHint.Input(lower))
    }

    override fun backspace(): ComposingState? = backspace(deferQuery = false)

    override fun backspace(deferQuery: Boolean): ComposingState? {
        if (closing.get()) return null
        previewSeq.incrementAndGet()
        val rawShrank: Boolean
        if (isT9) {
            val beforeLen = t9Buffer.rawInput.length
            if (!t9Buffer.backspace()) return null
            rawShrank = t9Buffer.rawInput.length < beforeLen
        } else {
            if (qwertyBuffer.isEmpty()) return null
            qwertyBuffer = qwertyBuffer.dropLast(1)
            rawShrank = true
        }
        val hint = EditHint.Backspace(rawShrank)
        if (currentQuery().isEmpty()) {
            val seq = querySeq.incrementAndGet()
            resetEpochSeq.set(seq)
            clearLocalState()
            clearNative(seq)
            return null
        }
        if (deferQuery) {
            // iOS 18 repeat-delete contract: freeze candidates and skip native
            // queries until finger release, while shrinking visible text per tick.
            querySeq.incrementAndGet()
            deferredQueryPending = true
            val provisional = buildProvisionalState(state, hint)
            state = provisional
            return provisional
        }
        deferredQueryPending = false
        return refreshAfterEdit(hint)
    }

    override fun flushDeferredQuery(): ComposingState? {
        if (closing.get()) return null
        if (!deferredQueryPending) return state
        deferredQueryPending = false
        if (currentQuery().isEmpty()) return null
        return refreshAfterEdit(EditHint.Flush)
    }

    override fun selectPinyin(index: Int): ComposingState? {
        if (closing.get() || !isT9) return state
        if (!t9Buffer.selectPinyin(index)) return state
        deferredQueryPending = false
        return refreshAfterEdit(EditHint.PinyinChange)
    }

    override fun cyclePinyin(): ComposingState? {
        if (closing.get() || !isT9) return state
        if (!t9Buffer.cyclePinyin()) return state
        deferredQueryPending = false
        return refreshAfterEdit(EditHint.PinyinChange)
    }

    override fun select(index: Int): CandidateSelection? =
        selectInternal(index, allowAsyncRemaining = isAsync)

    private fun selectInternal(index: Int, allowAsyncRemaining: Boolean): CandidateSelection? {
        if (closing.get()) return null
        val query = currentQuery()
        if (query.isEmpty()) return null
        // Barrier: ensure candidate indices and byte spans match the live buffer.
        val targetSeq = querySeq.get()
        if (syncedSeq != targetSeq || deferredQueryPending) {
            syncBarrier(targetSeq) ?: return null
        }
        val selected = lastTexts.getOrNull(index) ?: return null
        val originalIndex = lastOriginalIndices[index]
        val rawEnd = lastEnds[index]
        val consumed = if (rawEnd <= 0) query.length else rawEnd.coerceAtMost(query.length)
        if (learningEnabled) {
            // Rime's own commit text is not used: the keyboard writes the chosen
            // candidate itself, so a later whole-phrase commit cannot duplicate
            // the prefix that was already written. Private/incognito fields skip
            // nativeSelect -> CommitComposition so userdb is never touched.
            val result = synchronized(nativeLock) {
                invalidateNativeCacheLocked()
                bridge.select(session, originalIndex)
            }
            if (result == null) return null
        }
        if (isT9) {
            t9Buffer.consumeRimePrefix(consumed)
        } else {
            qwertyBuffer = qwertyBuffer.substring(consumed)
        }
        // A consumed span can end right on a manual separator; the leftover
        // spelling must not start with one.
        val remaining = currentQuery().trimStart('\'')
        if (remaining.isEmpty()) {
            val seq = querySeq.incrementAndGet()
            resetEpochSeq.set(seq)
            clearLocalState()
            clearNative(seq)
            return CandidateSelection(selected, null)
        }
        // When learning is active, keep Rime's confirmed prefix and ask for the
        // menu of the rest; resetting here would drop the in-progress composition.
        // In T9 mode, only reuse the session tail when it still matches the
        // buffer's remaining query verbatim (stripping a delimiter `'` or
        // dropping a partial pinyin lock alters the tail and requires set_input).
        val canReuseSession = learningEnabled && (!isT9 || query.substring(consumed) == remaining)
        val next = if (allowAsyncRemaining) {
            refreshAsync(
                reuseSession = canReuseSession,
                hint = EditHint.PrefixRemaining,
                bumpResetEpoch = true,
            )
        } else {
            refreshSync(reuseSession = canReuseSession, bumpResetEpoch = true)
        }
        return CandidateSelection(selected, next)
    }

    override fun commit(): String? {
        if (closing.get() || currentQuery().isEmpty()) return null
        val out = StringBuilder()
        var guard = 0
        while (guard++ < MAX_COMMIT_STEPS) {
            val selection = selectInternal(0, allowAsyncRemaining = false) ?: break
            out.append(selection.committed)
            if (selection.state == null || selection.state.text.isEmpty()) {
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
     * queries, so previews never block typing. Any state change bumps
     * [previewSeq] and the queued task drops itself; the input is restored
     * inside [nativeLock] so the cached menu of the live buffer stays valid.
     */
    override fun previewCandidates(buffer: String, onResult: (List<String>?) -> Unit) {
        if (closing.get() || isT9 || deferredQueryPending) {
            onResult(null)
            return
        }
        val sanitized = ChineseEngine.sanitizePinyinBuffer(buffer)
        val query = currentQuery()
        if (sanitized.isEmpty() || sanitized == query) {
            onResult(null)
            return
        }
        val worker = queryExecutor
        val main = mainExecutor
        if (worker == null || main == null) {
            onResult(null)
            return
        }
        val seq = previewSeq.incrementAndGet()
        try {
            worker.execute {
                if (seq != previewSeq.get() || closing.get() || sessionDestroyed.get()) return@execute
                val texts: List<String>? = synchronized(nativeLock) {
                    if (seq != previewSeq.get() || closing.get() || sessionDestroyed.get()) {
                        return@synchronized null
                    }
                    try {
                        bridge.setInput(session, sanitized)
                        bridge.menu(session, MENU_LIMIT, nativeMenuSpans, null)
                            ?.filterNot { isEnglishCandidate(it) }
                            ?.take(MENU_LIMIT)
                            ?: emptyList()
                    } finally {
                        // Preview mutated the live rime input: put the real
                        // spelling back so the cached menu stays selectable.
                        bridge.setInput(session, query)
                    }
                }
                if (texts == null) return@execute
                main.execute {
                    if (seq == previewSeq.get() && !closing.get()) onResult(texts)
                }
            }
        } catch (_: RejectedExecutionException) {
            onResult(null)
        }
    }

    private fun restoreInternal(
        buffer: String,
        lockedPinyin: String?,
        async: Boolean,
        deferQuery: Boolean,
    ): ComposingState? {
        if (closing.get()) return null
        val seq = querySeq.incrementAndGet()
        resetEpochSeq.set(seq)
        val keptCandidates = state?.candidates.orEmpty()
        clearLocalState()
        if (isT9) {
            if (!t9Buffer.restore(buffer, lockedPinyin)) {
                clearNative(seq)
                return null
            }
        } else {
            val sanitized = ChineseEngine.sanitizePinyinBuffer(buffer)
            if (sanitized.isEmpty()) {
                clearNative(seq)
                return null
            }
            qwertyBuffer = sanitized
        }
        if (deferQuery) {
            // Hold the candidate list frozen while the hold-delete repeat keeps
            // shrinking the buffer; flushDeferredQuery() runs the single query
            // when the finger lifts.
            deferredQueryPending = true
            val provisional = restoreProvisional(keptCandidates)
            state = provisional
            return provisional
        }
        deferredQueryPending = false
        if (async && isAsync) {
            // Seed the provisional state with the previous candidates so the
            // candidate bar does not flash empty while the worker queries.
            state = restoreProvisional(keptCandidates)
            return refreshAsync(reuseSession = false, hint = EditHint.Restore, bumpResetEpoch = true)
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
        val seq = querySeq.incrementAndGet()
        resetEpochSeq.set(seq)
        clearLocalState()
        if (!closing.get() && session != 0L) {
            clearNative(seq)
        }
    }

    /**
     * Immediately stops accepting new queries or delivering in-flight results
     * from the main thread before [close] executes on the Rime executor.
     */
    internal fun markClosing() {
        closing.set(true)
        val seq = querySeq.incrementAndGet()
        resetEpochSeq.set(seq)
        clearLocalState()
    }

    override fun close() {
        closing.set(true)
        val seq = querySeq.incrementAndGet()
        resetEpochSeq.set(seq)
        if (sessionDestroyed.compareAndSet(false, true) && session != 0L) {
            synchronized(nativeLock) {
                invalidateNativeCacheLocked()
                bridge.destroySession(session)
            }
        }
        clearLocalState()
    }

    /**
     * Marks this wrapper closed without calling `nativeDestroySession`, used
     * when a generation-bumping `nativeStop()` already finalized the runtime
     * that owned [session].
     */
    internal fun markClosedLocally() {
        closing.set(true)
        sessionDestroyed.set(true)
        val seq = querySeq.incrementAndGet()
        resetEpochSeq.set(seq)
        clearLocalState()
    }

    private fun currentQuery(): String =
        if (isT9) t9Buffer.rimeInput else qwertyBuffer

    private fun refreshAfterEdit(hint: EditHint): ComposingState? =
        if (isAsync) {
            refreshAsync(reuseSession = false, hint = hint, bumpResetEpoch = false)
        } else {
            refreshSync(reuseSession = false, bumpResetEpoch = false)
        }

    private fun refreshAsync(
        reuseSession: Boolean,
        hint: EditHint,
        bumpResetEpoch: Boolean,
    ): ComposingState? {
        if (closing.get()) return null
        previewSeq.incrementAndGet()
        val query = currentQuery()
        val seq = querySeq.incrementAndGet()
        if (bumpResetEpoch) resetEpochSeq.set(seq - 1L)
        if (query.isEmpty()) {
            resetEpochSeq.set(seq)
            clearLocalState()
            clearNative(seq)
            return null
        }
        val previous = if (hint == EditHint.PrefixRemaining) null else state
        val provisional = buildProvisionalState(previous, hint)
        state = provisional

        val worker = queryExecutor ?: return refreshSync(reuseSession, bumpResetEpoch)
        val main = mainExecutor ?: return refreshSync(reuseSession, bumpResetEpoch)
        val t9 = isT9
        pendingQueryCount.incrementAndGet()
        try {
            worker.execute {
                try {
                    // Coalesce while queued: skip superseded tasks before touching librime.
                    if (closing.get() || seq != querySeq.get()) return@execute
                    val result = runNativeQuery(seq, query, t9, reuseSession)
                    // Do not drop already-completed work on newer edits so continuous
                    // mashing still gets progressive updates; only drop on close/reset.
                    if (closing.get() || seq <= resetEpochSeq.get()) return@execute
                    main.execute {
                        deliverAsyncResult(seq, query, result)
                    }
                } finally {
                    pendingQueryCount.decrementAndGet()
                }
            }
        } catch (_: RejectedExecutionException) {
            pendingQueryCount.decrementAndGet()
            // Executor was shut down during service teardown; keep local buffer inert.
        }
        return provisional
    }

    private fun buildProvisionalState(previous: ComposingState?, hint: EditHint): ComposingState {
        val keptCandidates = previous?.candidates.orEmpty()
        if (!isT9) {
            return ComposingState(qwertyBuffer, keptCandidates)
        }
        val prevText = previous?.text?.takeIf { it.isNotEmpty() }
        val displayText = when (hint) {
            is EditHint.Input -> when {
                prevText == null -> t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
                // When a slow query is already in flight (e.g. long random mashing),
                // echo the new character immediately so the editor never looks frozen;
                // on the fast idle path (< 2 ms) keep prevText to avoid raw-digit flash.
                pendingQueryCount.get() > 0 -> "$prevText${hint.ch}"
                else -> prevText
            }
            is EditHint.Backspace -> when {
                prevText == null -> t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
                hint.rawShrank -> trimLastVisibleChar(prevText, fallback = t9Buffer.rimeInput)
                else -> prevText
            }
            EditHint.PinyinChange, EditHint.Flush, EditHint.Restore ->
                prevText ?: t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
            EditHint.PrefixRemaining ->
                t9Buffer.formatDisplayText(firstComment = null, firstEnd = 0)
        }
        return ComposingState(
            text = displayText,
            candidates = keptCandidates,
            pinyinOptions = t9Buffer.pinyinOptions,
            selectedPinyinIndex = t9Buffer.selectedPinyinIndex,
            rawBuffer = t9Buffer.rawInput,
            lockedPinyin = t9Buffer.lockedPinyinSpec,
        )
    }

    private fun deliverAsyncResult(seq: Long, queryAtIssue: String, result: QueryResult) {
        if (closing.get() || state == null || deferredQueryPending) return
        if (seq <= resetEpochSeq.get() || seq <= displayedSeq) return
        val currentSeq = querySeq.get()
        if (seq == currentSeq) {
            val next = applyExactQueryResult(seq, result)
            onAsyncStateUpdated?.invoke(next)
            return
        }
        // Progressive intermediate update while typing forward: only accept
        // monotonic prefix extensions so a stale longer query can never
        // resurrect deleted characters or clobber a pinyin lock.
        val liveQuery = currentQuery()
        if (!liveQuery.startsWith(queryAtIssue)) return
        displayedSeq = seq
        val next = if (isT9) {
            ComposingState(
                text = t9Buffer.formatDisplayText(result.firstComment, result.firstEnd),
                candidates = result.texts,
                pinyinOptions = t9Buffer.pinyinOptions,
                selectedPinyinIndex = t9Buffer.selectedPinyinIndex,
                rawBuffer = t9Buffer.rawInput,
                lockedPinyin = t9Buffer.lockedPinyinSpec,
            )
        } else {
            ComposingState(qwertyBuffer, result.texts)
        }
        state = next
        onAsyncStateUpdated?.invoke(next)
    }

    private fun syncBarrier(targetSeq: Long): ComposingState? {
        if (closing.get()) return null
        previewSeq.incrementAndGet()
        val query = currentQuery()
        if (query.isEmpty()) {
            val seq = querySeq.incrementAndGet()
            resetEpochSeq.set(seq)
            clearLocalState()
            synchronized(nativeLock) {
                invalidateNativeCacheLocked()
                bridge.clear(session)
            }
            return null
        }
        val result: QueryResult
        val finalSeq: Long
        synchronized(nativeLock) {
            val cached = lastCompletedResult
            if (!deferredQueryPending && lastCompletedSeq == targetSeq && cached != null) {
                // Worker finished the exact target query while we waited on nativeLock;
                // reuse it directly instead of running nativeSetInput a second time.
                result = cached
                finalSeq = targetSeq
            } else {
                finalSeq = querySeq.incrementAndGet()
                result = runNativeQueryLocked(finalSeq, query, isT9, reuseSession = false)
            }
        }
        deferredQueryPending = false
        return applyExactQueryResult(finalSeq, result)
    }

    private fun refreshSync(reuseSession: Boolean, bumpResetEpoch: Boolean): ComposingState? {
        if (closing.get()) return null
        previewSeq.incrementAndGet()
        val query = currentQuery()
        val seq = querySeq.incrementAndGet()
        if (bumpResetEpoch) resetEpochSeq.set(seq - 1L)
        if (query.isEmpty()) {
            resetEpochSeq.set(seq)
            clearLocalState()
            synchronized(nativeLock) {
                invalidateNativeCacheLocked()
                bridge.clear(session)
            }
            return null
        }
        val result = runNativeQuery(seq, query, isT9, reuseSession)
        return applyExactQueryResult(seq, result)
    }

    private fun runNativeQuery(
        seq: Long,
        query: String,
        t9: Boolean,
        reuseSession: Boolean,
    ): QueryResult = synchronized(nativeLock) {
        runNativeQueryLocked(seq, query, t9, reuseSession)
    }

    private fun runNativeQueryLocked(
        seq: Long,
        query: String,
        t9: Boolean,
        reuseSession: Boolean,
    ): QueryResult {
        val commentsArg = if (t9) nativeMenuComments else null
        if (!reuseSession) bridge.setInput(session, query)
        var texts = bridge.menu(session, MENU_LIMIT, nativeMenuSpans, commentsArg)
        if (reuseSession && texts.isNullOrEmpty()) {
            // Some sessions only answer after a fresh set_input; fall back
            // without losing the buffer.
            bridge.setInput(session, query)
            texts = bridge.menu(session, MENU_LIMIT, nativeMenuSpans, commentsArg)
        }
        val raw = texts ?: emptyArray()
        if (t9 && raw.size < nativeMenuComments.size) {
            nativeMenuComments.fill(null, raw.size, nativeMenuComments.size)
        }
        val start = nativeMenuSpans[0]
        // Guard against stray pure-English entries (e.g. custom_phrase.txt
        // samples). Chinese mode keeps Chinese and mixed cn_en phrases; keep
        // the original indices so selecting a filtered candidate still selects
        // in Rime.
        val items = ArrayList<String>(raw.size)
        val originalIndices = IntArray(raw.size)
        val ends = IntArray(raw.size)
        var outIndex = 0
        var firstComment: String? = null
        var firstEnd = 0
        for (i in raw.indices) {
            if (outIndex >= MENU_LIMIT) break
            val candidate = raw[i]
            if (!isEnglishCandidate(candidate)) {
                val endOffset = (nativeMenuSpans[i + 1] - start).coerceAtLeast(0)
                if (outIndex == 0 && t9) {
                    firstComment = nativeMenuComments[i]
                    firstEnd = endOffset
                }
                items.add(candidate)
                originalIndices[outIndex] = i
                ends[outIndex] = endOffset
                outIndex++
            }
        }
        val result = QueryResult(
            texts = items,
            originalIndices = if (outIndex == originalIndices.size) originalIndices else originalIndices.copyOf(outIndex),
            ends = if (outIndex == ends.size) ends else ends.copyOf(outIndex),
            firstComment = firstComment,
            firstEnd = firstEnd,
        )
        lastCompletedSeq = seq
        lastCompletedResult = result
        return result
    }

    private fun invalidateNativeCacheLocked() {
        lastCompletedSeq = 0L
        lastCompletedResult = null
    }

    private fun applyExactQueryResult(seq: Long, result: QueryResult): ComposingState {
        lastTexts = result.texts
        lastOriginalIndices = result.originalIndices
        lastEnds = result.ends
        syncedSeq = seq
        displayedSeq = seq
        val next = if (isT9) {
            ComposingState(
                text = t9Buffer.formatDisplayText(result.firstComment, result.firstEnd),
                candidates = result.texts,
                pinyinOptions = t9Buffer.pinyinOptions,
                selectedPinyinIndex = t9Buffer.selectedPinyinIndex,
                rawBuffer = t9Buffer.rawInput,
                lockedPinyin = t9Buffer.lockedPinyinSpec,
            )
        } else {
            ComposingState(qwertyBuffer, result.texts)
        }
        state = next
        return next
    }

    private fun clearNative(seq: Long) {
        val worker = queryExecutor
        if (worker != null) {
            try {
                worker.execute {
                    if (closing.get() || seq != querySeq.get()) return@execute
                    synchronized(nativeLock) {
                        invalidateNativeCacheLocked()
                        bridge.clear(session)
                    }
                }
            } catch (_: RejectedExecutionException) {
                // Service is tearing down; nativeStop will clear all sessions.
            }
        } else {
            synchronized(nativeLock) {
                invalidateNativeCacheLocked()
                bridge.clear(session)
            }
        }
    }

    private fun clearLocalState() {
        previewSeq.incrementAndGet()
        qwertyBuffer = ""
        t9Buffer.clear()
        state = null
        lastTexts = emptyList()
        lastEnds = IntArray(0)
        lastOriginalIndices = IntArray(0)
        syncedSeq = 0L
        displayedSeq = 0L
        deferredQueryPending = false
    }

    companion object {
        private const val TAG = "RimeChineseEngine"
        private const val MENU_LIMIT = 100
        private const val MAX_COMMIT_STEPS = 16

        /**
         * Drops one trailing visible character (and any dangling whitespace or
         * syllable delimiter left behind) for smooth provisional T9 deletion;
         * falls back to [fallback] so non-empty buffers never render blank.
         */
        internal fun trimLastVisibleChar(text: String, fallback: String): String {
            var end = text.length
            while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\'')) {
                end--
            }
            if (end > 0) end--
            while (end > 0 && (text[end - 1] == ' ' || text[end - 1] == '\'')) {
                end--
            }
            return if (end > 0) text.substring(0, end) else fallback
        }

        /**
         * Installs the prebuilt rime-ice tree if needed, then starts librime and
         * creates a session. [RimeAssets] owns extraction; the native start runs
         * on [executor]. Extraction errors arrive on the main thread.
         */
        internal fun prepare(
            context: Context,
            version: String,
            executor: Executor,
            mainExecutor: Executor? = null,
            initialSchema: ChineseSchema = ChineseSchema.QWERTY,
            shouldContinue: () -> Boolean = { true },
            onAsyncStateUpdated: ((ComposingState) -> Unit)? = null,
            onReady: (RimeChineseEngine) -> Unit,
            onError: (RimeAssets.Error) -> Unit,
        ) {
            if (!RimeNative.available) {
                onError(RimeAssets.Error.UNSUPPORTED)
                return
            }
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
                                    onError(RimeAssets.Error.EXTRACT_FAILED)
                                    return@execute
                                }
                                val session = RimeNative.nativeCreateSession()
                                if (session == 0L) {
                                    RimeNative.nativeStop()
                                    onError(RimeAssets.Error.EXTRACT_FAILED)
                                    return@execute
                                }
                                if (!RimeNative.nativeSelectSchema(session, initialSchema.schemaId)) {
                                    RimeNative.nativeDestroySession(session)
                                    RimeNative.nativeStop()
                                    onError(RimeAssets.Error.EXTRACT_FAILED)
                                    return@execute
                                }
                                RimeNative.nativeSetOption(session, "ascii_mode", false)
                                onReady(
                                    RimeChineseEngine(
                                        session = session,
                                        initialSchema = initialSchema,
                                        queryExecutor = if (mainExecutor != null) executor else null,
                                        mainExecutor = mainExecutor,
                                        onAsyncStateUpdated = onAsyncStateUpdated,
                                    ),
                                )
                            } catch (error: Exception) {
                                Log.w(TAG, "prepare failed", error)
                                RimeNative.nativeStop()
                                onError(RimeAssets.Error.EXTRACT_FAILED)
                            }
                        }
                    } catch (_: RejectedExecutionException) {
                        // The service was destroyed while extraction was running.
                        onError(RimeAssets.Error.EXTRACT_FAILED)
                    }
                },
                onError = onError,
            )
        }

        /**
         * Defensive filter keeping Chinese mode free of pure-English entries
         * (such as sample rows in upstream custom_phrase.txt). Short raw pinyin
         * ("pa", "p o") and mixed Chinese-English phrases containing Han
         * ideographs (such as cn_en's "Dock栏", "macOS版", "Cinity厅") stay;
         * anything starting with three ASCII letters and no Han characters is
         * treated as an English word. Kept internal for the unit test.
         */
        internal fun isEnglishCandidate(text: String): Boolean {
            if (text.length < 3) return false
            if (!isAsciiLetter(text[0]) ||
                !isAsciiLetter(text[1]) ||
                !isAsciiLetter(text[2])
            ) {
                return false
            }
            return !containsHan(text)
        }

        private fun isAsciiLetter(character: Char): Boolean =
            character in 'a'..'z' || character in 'A'..'Z'

        private fun containsHan(text: String): Boolean {
            var index = 0
            while (index < text.length) {
                val codePoint = Character.codePointAt(text, index)
                if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) {
                    return true
                }
                index += Character.charCount(codePoint)
            }
            return false
        }
    }
}
