package com.copydeep.deepkey.ime.chinese

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

/**
 * librime-backed full-pinyin engine. The native library and the rime-ice
 * schema are prepared on a dedicated background executor; until [prepare]
 * succeeds the service uses [PendingChineseEngine] so typing never blocks.
 *
 * Per-instance [close] only destroys this session. Process-global
 * [RimeNative.nativeStart] / [RimeNative.nativeStop] lifecycle is serialized
 * by [com.copydeep.deepkey.ime.RimeController].
 *
 * Rime counts candidate ends in UTF-8 bytes. Pinyin is ASCII, so the spans
 * map directly to [buffer] character offsets.
 */
class RimeChineseEngine private constructor(
    private val session: Long,
) : ChineseEngine {

    private var buffer = ""
    private var state: ComposingState? = null
    private var lastTexts: List<String> = emptyList()
    private var lastEnds: IntArray = IntArray(0)
    private var lastOriginalIndices: IntArray = IntArray(0)
    private val menuSpans = IntArray(MENU_LIMIT + 1)

    @Volatile
    private var closed = false
    private var learningEnabled = true
    override val composing: ComposingState?
        get() = if (closed) null else state

    override fun setLearningEnabled(enabled: Boolean) {
        learningEnabled = enabled
    }

    override fun input(letter: Char): ComposingState? {
        if (closed) return null
        val lower = letter.lowercaseChar()
        if (lower !in 'a'..'z' || buffer.length >= MAX_BUFFER) return state
        buffer += lower
        return refresh()
    }

    override fun backspace(): ComposingState? {
        if (closed || buffer.isEmpty()) return null
        buffer = buffer.dropLast(1)
        return refresh()
    }

    override fun select(index: Int): CandidateSelection? {
        if (closed || buffer.isEmpty()) return null
        val selected = lastTexts.getOrNull(index) ?: return null
        val originalIndex = lastOriginalIndices.getOrNull(index) ?: return null
        val rawEnd = lastEnds.getOrNull(index) ?: buffer.length
        val consumed = if (rawEnd <= 0) buffer.length else rawEnd.coerceAtMost(buffer.length)
        if (!learningEnabled) {
            // Avoid calling nativeSelect -> CommitComposition so private/incognito
            // fields never write into rime_ice.userdb.
            val remaining = buffer.substring(consumed)
            if (remaining.isEmpty()) {
                clearState()
                RimeNative.nativeClear(session)
                return CandidateSelection(selected, null)
            }
            buffer = remaining
            val next = refresh(reuseSession = false)
            return CandidateSelection(selected, next)
        }
        // Rime's own commit text is not used: the keyboard writes the chosen
        // candidate itself, so a later whole-phrase commit cannot duplicate
        // the prefix that was already written.
        RimeNative.nativeSelect(session, originalIndex) ?: return null
        val remaining = buffer.substring(consumed)
        if (remaining.isEmpty()) {
            clearState()
            RimeNative.nativeClear(session)
            return CandidateSelection(selected, null)
        }
        // Keep Rime's confirmed prefix and ask for the menu of the rest; a
        // reset here would drop the composition the user is still building.
        buffer = remaining
        val next = refresh(reuseSession = true)
        return CandidateSelection(selected, next)
    }

    override fun commit(): String? {
        if (closed || buffer.isEmpty()) return null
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
        // remaining raw reading too.
        out.append(state?.text.orEmpty())
        reset()
        return out.toString().ifEmpty { null }
    }

    override fun restore(buffer: String): ComposingState? {
        if (closed) return null
        clearState()
        val sanitized = buildString(buffer.length.coerceAtMost(MAX_BUFFER)) {
            for (letter in buffer) {
                val lower = letter.lowercaseChar()
                if (lower in 'a'..'z' && length < MAX_BUFFER) append(lower)
            }
        }
        if (sanitized.isEmpty()) {
            RimeNative.nativeClear(session)
            return null
        }
        this.buffer = sanitized
        return refresh()
    }

    override fun reset() {
        clearState()
        if (!closed && session != 0L) RimeNative.nativeClear(session)
    }

    override fun close() {
        if (closed) return
        closed = true
        if (session != 0L) RimeNative.nativeDestroySession(session)
        clearState()
    }

    private fun refresh(reuseSession: Boolean = false): ComposingState? {
        if (closed) return null
        if (buffer.isEmpty()) {
            RimeNative.nativeClear(session)
            clearState()
            return null
        }
        if (!reuseSession) RimeNative.nativeSetInput(session, buffer)
        var texts = RimeNative.nativeMenu(session, MENU_LIMIT, menuSpans, null)
        if (reuseSession && texts.isNullOrEmpty()) {
            // Some sessions only answer after a fresh set_input; fall back
            // without losing the buffer.
            RimeNative.nativeSetInput(session, buffer)
            texts = RimeNative.nativeMenu(session, MENU_LIMIT, menuSpans, null)
        }
        val raw = texts ?: emptyArray()
        val start = menuSpans[0]
        // rime-ice mounts melt_eng, which floods the menu with English
        // completions. Chinese mode should stay Chinese; keep the original
        // indices so selecting a filtered candidate still selects in Rime.
        var keptCount = 0
        for (candidate in raw) {
            if (!isEnglishCandidate(candidate)) keptCount++
        }
        val items = ArrayList<String>(keptCount)
        val origIndices = IntArray(keptCount)
        val ends = IntArray(keptCount)
        var outIndex = 0
        for (i in raw.indices) {
            val candidate = raw[i]
            if (!isEnglishCandidate(candidate)) {
                items.add(candidate)
                origIndices[outIndex] = i
                ends[outIndex] = (menuSpans[i + 1] - start).coerceAtLeast(0)
                outIndex++
            }
        }
        lastTexts = items
        lastOriginalIndices = origIndices
        lastEnds = ends
        return ComposingState(buffer, items).also { state = it }
    }

    private fun clearState() {
        buffer = ""
        state = null
        lastTexts = emptyList()
        lastEnds = IntArray(0)
        lastOriginalIndices = IntArray(0)
    }

    companion object {
        private const val TAG = "RimeChineseEngine"
        private const val SCHEMA_ID = "rime_ice"
        private const val MENU_LIMIT = 100
        private const val MAX_BUFFER = 64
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
                                val root = File(app.filesDir, "rime")
                                val shared = File(root, "shared")
                                val user = File(root, "user")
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
                                if (!RimeNative.nativeSelectSchema(session, SCHEMA_ID)) {
                                    RimeNative.nativeDestroySession(session)
                                    RimeNative.nativeStop()
                                    onError(RimeAssets.Error.EXTRACT_FAILED)
                                    return@execute
                                }
                                RimeNative.nativeSetOption(session, "ascii_mode", false)
                                onReady(RimeChineseEngine(session))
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
