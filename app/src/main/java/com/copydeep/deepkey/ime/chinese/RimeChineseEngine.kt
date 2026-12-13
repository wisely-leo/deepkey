package com.copydeep.deepkey.ime.chinese

import android.content.Context
import android.util.Log
import com.copydeep.deepkey.ime.StoragePaths
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * librime-backed Chinese engine supporting both full-pinyin (`rime_ice`) and
 * 9-key (`t9`) schemas over the same shared dictionary and user database.
 * The native library and prebuilt tree are prepared on a dedicated background
 * executor; until [prepare] succeeds the service uses [PendingChineseEngine]
 * so typing never blocks.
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
) : ChineseEngine {

    private var activeSchema: ChineseSchema = initialSchema
    private var qwertyBuffer = ""
    private val t9Buffer = T9InputBuffer()
    private var state: ComposingState? = null
    private var lastTexts: List<String> = emptyList()
    private val lastEnds = IntArray(MENU_LIMIT)
    private val lastOriginalIndices = IntArray(MENU_LIMIT)
    private val menuSpans = IntArray(MENU_LIMIT + 1)
    private val menuComments = arrayOfNulls<String>(MENU_LIMIT)

    private val closed = AtomicBoolean(false)
    private var learningEnabled = true

    override val schema: ChineseSchema
        get() = activeSchema

    override val composing: ComposingState?
        get() = if (closed.get()) null else state

    private val isT9: Boolean
        get() = activeSchema == ChineseSchema.T9

    override fun setSchema(schema: ChineseSchema): Boolean {
        if (closed.get() || session == 0L) return false
        if (activeSchema == schema) return true
        clearState()
        RimeNative.nativeClear(session)
        if (!RimeNative.nativeSelectSchema(session, schema.schemaId)) return false
        RimeNative.nativeSetOption(session, "ascii_mode", false)
        activeSchema = schema
        return true
    }

    override fun setLearningEnabled(enabled: Boolean) {
        learningEnabled = enabled
    }

    override fun input(letter: Char): ComposingState? {
        if (closed.get()) return null
        if (isT9) {
            if (!t9Buffer.append(letter)) return state
            return refresh()
        }
        val lower = letter.lowercaseChar()
        if (lower !in 'a'..'z' || qwertyBuffer.length >= ChineseEngine.MAX_BUFFER) return state
        qwertyBuffer += lower
        return refresh()
    }

    override fun backspace(): ComposingState? {
        if (closed.get()) return null
        if (isT9) {
            if (!t9Buffer.backspace()) return null
            return refresh()
        }
        if (qwertyBuffer.isEmpty()) return null
        qwertyBuffer = qwertyBuffer.dropLast(1)
        return refresh()
    }

    override fun selectPinyin(index: Int): ComposingState? {
        if (closed.get() || !isT9) return state
        if (!t9Buffer.selectPinyin(index)) return state
        return refresh()
    }

    override fun cyclePinyin(): ComposingState? {
        if (closed.get() || !isT9) return state
        if (!t9Buffer.cyclePinyin()) return state
        return refresh()
    }

    override fun select(index: Int): CandidateSelection? {
        if (closed.get()) return null
        val query = currentQuery()
        if (query.isEmpty()) return null
        val selected = lastTexts.getOrNull(index) ?: return null
        val originalIndex = lastOriginalIndices[index]
        val rawEnd = lastEnds[index]
        val consumed = if (rawEnd <= 0) query.length else rawEnd.coerceAtMost(query.length)
        if (learningEnabled) {
            // Rime's own commit text is not used: the keyboard writes the chosen
            // candidate itself, so a later whole-phrase commit cannot duplicate
            // the prefix that was already written. Private/incognito fields skip
            // nativeSelect -> CommitComposition so userdb is never touched.
            RimeNative.nativeSelect(session, originalIndex) ?: return null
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
            clearState()
            RimeNative.nativeClear(session)
            return CandidateSelection(selected, null)
        }
        // When learning is active, keep Rime's confirmed prefix and ask for the
        // menu of the rest; resetting here would drop the in-progress composition.
        // In T9 mode, only reuse the session tail when it still matches the
        // buffer's remaining query verbatim (stripping a delimiter `'` or
        // dropping a partial pinyin lock alters the tail and requires set_input).
        val canReuseSession = learningEnabled && (!isT9 || query.substring(consumed) == remaining)
        val next = refresh(reuseSession = canReuseSession)
        return CandidateSelection(selected, next)
    }

    override fun commit(): String? {
        if (closed.get() || currentQuery().isEmpty()) return null
        val out = StringBuilder()
        var guard = 0
        while (guard++ < MAX_COMMIT_STEPS) {
            val selection = select(0) ?: break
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

    override fun restore(buffer: String, lockedPinyin: String?): ComposingState? {
        if (closed.get()) return null
        clearState()
        if (isT9) {
            if (!t9Buffer.restore(buffer, lockedPinyin)) {
                RimeNative.nativeClear(session)
                return null
            }
            return refresh()
        }
        val sanitized = ChineseEngine.sanitizePinyinBuffer(buffer)
        if (sanitized.isEmpty()) {
            RimeNative.nativeClear(session)
            return null
        }
        qwertyBuffer = sanitized
        return refresh()
    }

    override fun reset() {
        clearState()
        if (!closed.get() && session != 0L) RimeNative.nativeClear(session)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (session != 0L) RimeNative.nativeDestroySession(session)
        clearState()
    }

    /**
     * Marks this wrapper closed without calling `nativeDestroySession`, used
     * when a generation-bumping `nativeStop()` already finalized the runtime
     * that owned [session].
     */
    internal fun markClosedLocally() {
        if (closed.compareAndSet(false, true)) {
            clearState()
        }
    }

    private fun currentQuery(): String =
        if (isT9) t9Buffer.rimeInput else qwertyBuffer

    private fun refresh(reuseSession: Boolean = false): ComposingState? {
        if (closed.get()) return null
        val query = currentQuery()
        if (query.isEmpty()) {
            RimeNative.nativeClear(session)
            clearState()
            return null
        }
        val commentsArg = if (isT9) menuComments else null
        if (!reuseSession) RimeNative.nativeSetInput(session, query)
        var texts = RimeNative.nativeMenu(session, MENU_LIMIT, menuSpans, commentsArg)
        if (reuseSession && texts.isNullOrEmpty()) {
            // Some sessions only answer after a fresh set_input; fall back
            // without losing the buffer.
            RimeNative.nativeSetInput(session, query)
            texts = RimeNative.nativeMenu(session, MENU_LIMIT, menuSpans, commentsArg)
        }
        val raw = texts ?: emptyArray()
        if (isT9 && raw.size < menuComments.size) {
            menuComments.fill(null, raw.size, menuComments.size)
        }
        val start = menuSpans[0]
        // rime-ice mounts melt_eng, which floods the menu with English
        // completions. Chinese mode should stay Chinese; keep the original
        // indices so selecting a filtered candidate still selects in Rime.
        val items = ArrayList<String>(raw.size)
        var outIndex = 0
        var firstComment: String? = null
        var firstEnd = 0
        for (i in raw.indices) {
            if (outIndex >= MENU_LIMIT) break
            val candidate = raw[i]
            if (!isEnglishCandidate(candidate)) {
                val endOffset = (menuSpans[i + 1] - start).coerceAtLeast(0)
                if (outIndex == 0 && isT9) {
                    firstComment = menuComments[i]
                    firstEnd = endOffset
                }
                items.add(candidate)
                lastOriginalIndices[outIndex] = i
                lastEnds[outIndex] = endOffset
                outIndex++
            }
        }
        lastTexts = items
        val next = if (isT9) {
            ComposingState(
                text = t9Buffer.formatDisplayText(firstComment, firstEnd),
                candidates = items,
                pinyinOptions = t9Buffer.pinyinOptions,
                selectedPinyinIndex = t9Buffer.selectedPinyinIndex,
                rawBuffer = t9Buffer.rawInput,
                lockedPinyin = t9Buffer.lockedPinyinSpec,
            )
        } else {
            ComposingState(qwertyBuffer, items)
        }
        return next.also { state = it }
    }

    private fun clearState() {
        qwertyBuffer = ""
        t9Buffer.clear()
        state = null
        lastTexts = emptyList()
        menuComments.fill(null)
    }

    companion object {
        private const val TAG = "RimeChineseEngine"
        private const val MENU_LIMIT = 100
        private const val MAX_COMMIT_STEPS = 16

        /**
         * Installs the prebuilt rime-ice tree if needed, then starts librime and
         * creates a session. [RimeAssets] owns extraction; the native start runs
         * on [executor]. Extraction errors arrive on the main thread.
         */
        internal fun prepare(
            context: Context,
            version: String,
            executor: Executor,
            initialSchema: ChineseSchema = ChineseSchema.QWERTY,
            shouldContinue: () -> Boolean = { true },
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
                                onReady(RimeChineseEngine(session, initialSchema))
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
         * Chinese mode hides the pure-English completions that rime-ice's
         * melt_eng adds after the Chinese candidates. Short raw pinyin ("pa",
         * "p o") and mixed Chinese-English phrases containing Han ideographs
         * (such as cn_en's "Dock栏", "macOS版", "Cinity厅") stay; anything
         * starting with three ASCII letters and no Han characters is treated
         * as an English word. Kept internal for the unit test.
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
