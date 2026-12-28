package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.ime.clipboard.ClipboardCoordinator
import com.copydeep.deepkey.core.model.ClipboardEntry
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.prediction.ChineseHistorySnapshot
import com.copydeep.deepkey.ime.prediction.EnglishHistorySnapshot
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import java.io.File

/**
 * Bridges [UserDataManager.LiveServiceHook] inspection and reset requests from
 * the Settings UI into the live [DeepKeyService] stores and Rime engine.
 */
internal class UserDataServiceBridge internal constructor(
    private val englishHistory: FileUserHistory,
    private val chineseHistory: FileChineseUserHistory,
    private val emojiHistory: EmojiHistoryStore,
    private val kaomojiHistory: KaomojiHistoryStore,
    private val clipboardSnapshotProvider: () -> List<ClipboardEntry>,
    private val prepareClearClipboardOnMain: () -> Unit = {},
    private val clearClipboardSync: () -> Boolean,
    private val onClipboardClearedMain: () -> Unit,
    private val resetRimeUserDb: (
        userDbDir: File,
        restartAfter: Boolean,
        restartSchema: ChineseSchema,
        restartFuzzyPinyin: Boolean,
        restartPinyinCorrection: Boolean,
        restartMixedEnglish: Boolean,
        onComplete: (Boolean) -> Unit,
    ) -> Unit,
    private val host: Host,
    private val runIo: (task: () -> Boolean, onComplete: (Boolean) -> Unit) -> Unit = UserDataManager::runIo,
) : UserDataManager.LiveServiceHook {

    constructor(
        englishHistory: FileUserHistory,
        chineseHistory: FileChineseUserHistory,
        emojiHistory: EmojiHistoryStore,
        kaomojiHistory: KaomojiHistoryStore,
        clipboard: ClipboardCoordinator,
        rime: RimeController,
        host: Host,
    ) : this(
        englishHistory = englishHistory,
        chineseHistory = chineseHistory,
        emojiHistory = emojiHistory,
        kaomojiHistory = kaomojiHistory,
        clipboardSnapshotProvider = clipboard::entriesSnapshot,
        prepareClearClipboardOnMain = clipboard::prepareClearAllOnMain,
        clearClipboardSync = clipboard::clearAllSync,
        onClipboardClearedMain = clipboard::onClearedAllOnMain,
        resetRimeUserDb = { dir, restart, schema, fuzzy, pinyinCorrection, mixedEnglish, onComplete ->
            rime.resetUserDb(
                userDbDir = dir,
                restartAfter = restart,
                restartSchema = schema,
                restartFuzzyPinyin = fuzzy,
                restartPinyinCorrection = pinyinCorrection,
                restartMixedEnglish = mixedEnglish,
                onComplete = onComplete,
            )
        },
        host = host,
    )

    interface Host {
        val isDestroyed: Boolean
        val isKeyboardShown: Boolean
        val activeCapabilities: KeyboardCapabilities
        val fuzzyPinyinEnabled: Boolean
        val pinyinCorrectionEnabled: Boolean get() = true
        val mixedEnglishEnabled: Boolean get() = true
        fun prepareChineseEngineReset()
        fun refreshSuggestions()
        fun clearEmojiHistoryInView()
        fun refreshKaomojiIfActive()
    }

    override fun englishSnapshot(): EnglishHistorySnapshot =
        englishHistory.snapshot()

    override fun chineseHistorySnapshot(): ChineseHistorySnapshot =
        chineseHistory.snapshot()

    override fun emojiSnapshot(): List<Pair<String, Int>> =
        emojiHistory.snapshot()

    override fun kaomojiSnapshot(): List<Pair<String, Int>> =
        kaomojiHistory.snapshot()

    override fun clipboardSnapshot(): List<ClipboardEntry> =
        clipboardSnapshotProvider()

    override fun clearEnglish(onComplete: (Boolean) -> Unit) {
        runIo(
            { englishHistory.clearAndConfirm() },
            { ok ->
                if (!host.isDestroyed) {
                    host.refreshSuggestions()
                }
                onComplete(ok)
            },
        )
    }

    override fun clearChinese(userDbDir: File, onComplete: (Boolean) -> Unit) {
        host.prepareChineseEngineReset()
        runIo(
            { chineseHistory.clearAndConfirm() },
            { historyOk ->
                if (!host.isDestroyed && host.activeCapabilities.usesComposingEngine && host.isKeyboardShown) {
                    host.refreshSuggestions()
                }
                resetChineseUserDb(userDbDir, localOk = historyOk, onComplete = onComplete)
            },
        )
    }

    override fun clearEmoji(onComplete: (Boolean) -> Unit) {
        runIo(
            { emojiHistory.clear() },
            { ok ->
                if (!host.isDestroyed) {
                    host.clearEmojiHistoryInView()
                }
                onComplete(ok)
            },
        )
    }

    override fun clearKaomoji(onComplete: (Boolean) -> Unit) {
        runIo(
            { kaomojiHistory.clear() },
            { ok ->
                if (!host.isDestroyed) {
                    host.refreshKaomojiIfActive()
                }
                onComplete(ok)
            },
        )
    }

    override fun clearClipboard(onComplete: (Boolean) -> Unit) {
        if (!host.isDestroyed) {
            prepareClearClipboardOnMain()
        }
        runIo(
            { clearClipboardSync() },
            { ok ->
                if (!host.isDestroyed) {
                    onClipboardClearedMain()
                }
                onComplete(ok)
            },
        )
    }

    override fun clearAll(userDbDir: File, onComplete: (Boolean) -> Unit) {
        host.prepareChineseEngineReset()
        if (!host.isDestroyed) {
            prepareClearClipboardOnMain()
        }
        runIo(
            {
                val englishOk = englishHistory.clearAndConfirm()
                val chineseHistoryOk = chineseHistory.clearAndConfirm()
                val emojiOk = emojiHistory.clear()
                val kaomojiOk = kaomojiHistory.clear()
                val clipboardOk = clearClipboardSync()
                englishOk && chineseHistoryOk && emojiOk && kaomojiOk && clipboardOk
            },
            { localOk ->
                if (!host.isDestroyed) {
                    onClipboardClearedMain()
                    host.clearEmojiHistoryInView()
                    host.refreshKaomojiIfActive()
                    host.refreshSuggestions()
                }
                resetChineseUserDb(userDbDir, localOk = localOk, onComplete = onComplete)
            },
        )
    }

    private fun resetChineseUserDb(
        userDbDir: File,
        localOk: Boolean,
        onComplete: (Boolean) -> Unit,
    ) {
        val capabilities = host.activeCapabilities
        // Only restart librime immediately when the keyboard is actually shown
        // (e.g. split-screen); when PersonalDataActivity is fullscreen, leave
        // userdb deleted so onStartInputView restarts librime on next focus and
        // the data screen immediately reads 0 B.
        resetRimeUserDb(
            userDbDir,
            !host.isDestroyed && capabilities.usesComposingEngine && host.isKeyboardShown,
            capabilities.chineseSchema,
            host.fuzzyPinyinEnabled,
            host.pinyinCorrectionEnabled,
            host.mixedEnglishEnabled,
        ) { rimeOk -> onComplete(localOk && rimeOk) }
    }
}
