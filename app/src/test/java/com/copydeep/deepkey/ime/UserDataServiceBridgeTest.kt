package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ClipboardEntry
import com.copydeep.deepkey.ime.emoji.EmojiHistoryStore
import com.copydeep.deepkey.ime.kaomoji.KaomojiHistoryStore
import com.copydeep.deepkey.ime.prediction.FileChineseUserHistory
import com.copydeep.deepkey.ime.prediction.FileUserHistory
import com.copydeep.deepkey.core.model.KeyboardCapabilities
import com.copydeep.deepkey.packs.enqwerty.EnQwertyPack
import com.copydeep.deepkey.packs.zhqwerty.ZhQwertyPack
import com.copydeep.deepkey.packs.zht9.ZhT9Pack
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDataServiceBridgeTest {

    private class FakeHost(
        override var isDestroyed: Boolean = false,
        override var isKeyboardShown: Boolean = false,
        override var activeCapabilities: KeyboardCapabilities = ZhT9Pack.capabilities,
        override var fuzzyPinyinEnabled: Boolean = false,
        override var pinyinCorrectionEnabled: Boolean = true,
        override var mixedEnglishEnabled: Boolean = true,
    ) : UserDataServiceBridge.Host {
        var preparedResets = 0
        var refreshedSuggestions = 0
        var clearedEmojiView = 0
        var refreshedKaomoji = 0

        override fun prepareChineseEngineReset() {
            preparedResets++
        }

        override fun refreshSuggestions() {
            refreshedSuggestions++
        }

        override fun clearEmojiHistoryInView() {
            clearedEmojiView++
        }

        override fun refreshKaomojiIfActive() {
            refreshedKaomoji++
        }
    }

    private data class RimeResetCall(
        val dir: File,
        val restartAfter: Boolean,
        val schema: ChineseSchema,
        val fuzzyPinyin: Boolean,
        val pinyinCorrection: Boolean,
        val mixedEnglish: Boolean,
    )

    @Test
    fun clearChineseRespectsKeyboardVisibilityForRimeRestart() {
        val dir = Files.createTempDirectory("bridge-zh-test").toFile()
        try {
            val english = FileUserHistory.load(File(dir, "en.tsv"))
            val chinese = FileChineseUserHistory.load(File(dir, "zh.tsv"))
            val emoji = EmojiHistoryStore.load(File(dir, "emoji.tsv"))
            val kaomoji = KaomojiHistoryStore.load(File(dir, "kaomoji.tsv"))
            val host = FakeHost(
                isKeyboardShown = false,
                activeCapabilities = ZhT9Pack.capabilities,
                fuzzyPinyinEnabled = false,
            )
            val rimeCalls = mutableListOf<RimeResetCall>()
            val bridge = UserDataServiceBridge(
                englishHistory = english,
                chineseHistory = chinese,
                emojiHistory = emoji,
                kaomojiHistory = kaomoji,
                clipboardSnapshotProvider = { emptyList() },
                clearClipboardSync = { true },
                onClipboardClearedMain = {},
                resetRimeUserDb = { userDbDir, restartAfter, schema, fuzzy, correction, mixedEnglish, onComplete ->
                    rimeCalls += RimeResetCall(userDbDir, restartAfter, schema, fuzzy, correction, mixedEnglish)
                    onComplete(true)
                },
                host = host,
                runIo = { task, onComplete -> onComplete(task()) },
            )

            chinese.recordStarter("你好")
            assertEquals(1, bridge.chineseHistorySnapshot().starters.size)

            // Fullscreen settings (keyboard hidden): do NOT restart Rime immediately.
            val userDb = File(dir, "rime_user")
            var result = false
            bridge.clearChinese(userDb) { result = it }
            assertTrue(result)
            assertEquals(1, host.preparedResets)
            assertEquals(0, host.refreshedSuggestions)
            assertTrue(bridge.chineseHistorySnapshot().isEmpty)
            assertEquals(
                listOf(
                    RimeResetCall(
                        userDb,
                        restartAfter = false,
                        ChineseSchema.T9,
                        fuzzyPinyin = false,
                        pinyinCorrection = true,
                        mixedEnglish = true,
                    ),
                ),
                rimeCalls,
            )

            // Split-screen (keyboard shown in Chinese mode): restart Rime & refresh strip.
            host.isKeyboardShown = true
            host.activeCapabilities = ZhQwertyPack.capabilities
            host.fuzzyPinyinEnabled = true
            host.pinyinCorrectionEnabled = false
            host.mixedEnglishEnabled = false
            bridge.clearChinese(userDb) { result = it }
            assertTrue(result)
            assertEquals(1, host.refreshedSuggestions)
            assertEquals(
                RimeResetCall(
                    userDb,
                    restartAfter = true,
                    ChineseSchema.QWERTY,
                    fuzzyPinyin = true,
                    pinyinCorrection = false,
                    mixedEnglish = false,
                ),
                rimeCalls.last(),
            )

            english.close()
            chinese.close()
            emoji.close()
            kaomoji.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun clearAllClearsEveryStoreAndPropagatesRimeFailure() {
        val dir = Files.createTempDirectory("bridge-all-test").toFile()
        try {
            val english = FileUserHistory.load(File(dir, "en.tsv"))
            val chinese = FileChineseUserHistory.load(File(dir, "zh.tsv"))
            val emoji = EmojiHistoryStore.load(File(dir, "emoji.tsv"))
            val kaomoji = KaomojiHistoryStore.load(File(dir, "kaomoji.tsv"))
            english.record(null, "hello")
            chinese.recordStarter("今天")
            emoji.record("😀")
            kaomoji.record("(^_^)")

            val host = FakeHost(isKeyboardShown = false, activeCapabilities = EnQwertyPack.capabilities)
            var clipboardClearedSync = 0
            var clipboardClearedMain = 0
            var rimeOk = false
            val clip = ClipboardEntry(text = "abc", timestamp = 1L, favorite = false)
            val bridge = UserDataServiceBridge(
                englishHistory = english,
                chineseHistory = chinese,
                emojiHistory = emoji,
                kaomojiHistory = kaomoji,
                clipboardSnapshotProvider = { listOf(clip) },
                clearClipboardSync = {
                    clipboardClearedSync++
                    true
                },
                onClipboardClearedMain = { clipboardClearedMain++ },
                resetRimeUserDb = { _, _, _, _, _, _, onComplete -> onComplete(rimeOk) },
                host = host,
                runIo = { task, onComplete -> onComplete(task()) },
            )

            assertEquals(1, bridge.clipboardSnapshot().size)
            assertEquals(1, bridge.emojiSnapshot().size)
            assertEquals(1, bridge.kaomojiSnapshot().size)

            var overallOk = true
            bridge.clearAll(File(dir, "rime_user")) { overallOk = it }
            assertFalse("Rime failure must make clearAll return false", overallOk)
            assertEquals(1, clipboardClearedSync)
            assertEquals(1, clipboardClearedMain)
            assertEquals(1, host.preparedResets)
            assertEquals(1, host.clearedEmojiView)
            assertEquals(1, host.refreshedKaomoji)
            assertEquals(1, host.refreshedSuggestions)
            assertTrue(bridge.englishSnapshot().isEmpty)
            assertTrue(bridge.chineseHistorySnapshot().isEmpty)
            assertTrue(bridge.emojiSnapshot().isEmpty())
            assertTrue(bridge.kaomojiSnapshot().isEmpty())

            rimeOk = true
            bridge.clearAll(File(dir, "rime_user")) { overallOk = it }
            assertTrue(overallOk)

            english.close()
            chinese.close()
            emoji.close()
            kaomoji.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun clearClipboardUsesProcessIoAndDeliversCompletionWhenServiceDestroyed() {
        val dir = Files.createTempDirectory("bridge-clip-test").toFile()
        try {
            val english = FileUserHistory.load(File(dir, "en.tsv"))
            val chinese = FileChineseUserHistory.load(File(dir, "zh.tsv"))
            val emoji = EmojiHistoryStore.load(File(dir, "emoji.tsv"))
            val kaomoji = KaomojiHistoryStore.load(File(dir, "kaomoji.tsv"))
            val host = FakeHost(isDestroyed = false)

            var syncCalls = 0
            var mainCalls = 0
            val pendingMain = ArrayDeque<() -> Unit>()
            val bridge = UserDataServiceBridge(
                englishHistory = english,
                chineseHistory = chinese,
                emojiHistory = emoji,
                kaomojiHistory = kaomoji,
                clipboardSnapshotProvider = { emptyList() },
                clearClipboardSync = {
                    syncCalls++
                    true
                },
                onClipboardClearedMain = { mainCalls++ },
                resetRimeUserDb = { _, _, _, _, _, _, onComplete -> onComplete(true) },
                host = host,
                runIo = { task, onComplete ->
                    val ok = task()
                    pendingMain.addLast { onComplete(ok) }
                },
            )

            // Active service: syncs main-thread clipboard state and delivers completion.
            var firstResult: Boolean? = null
            bridge.clearClipboard { firstResult = it }
            assertEquals(1, syncCalls)
            assertEquals(0, mainCalls)
            pendingMain.removeFirst().invoke()
            assertEquals(1, mainCalls)
            assertEquals(true, firstResult)

            // Service destroyed before main callback runs: skips view sync yet STILL invokes onComplete
            // so PersonalDataActivity.clearInFlight can never stay permanently wedged.
            var secondResult: Boolean? = null
            bridge.clearClipboard { secondResult = it }
            assertEquals(2, syncCalls)
            host.isDestroyed = true
            pendingMain.removeFirst().invoke()
            assertEquals(1, mainCalls)
            assertEquals(true, secondResult)

            english.close()
            chinese.close()
            emoji.close()
            kaomoji.close()
        } finally {
            dir.deleteRecursively()
        }
    }
}
