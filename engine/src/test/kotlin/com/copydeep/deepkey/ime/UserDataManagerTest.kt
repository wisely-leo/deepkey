package com.copydeep.deepkey.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserDataManagerTest {

    @Test
    fun trackedClearSurvivesListenerSwapAcrossRotationAndNotifiesNewObserver() {
        val oldStates = mutableListOf<Boolean>()
        val oldFinishes = mutableListOf<Pair<UserDataManager.ClearKind, Boolean>>()
        val oldListener = object : UserDataManager.ClearListener {
            override fun onClearStateChanged(inFlight: Boolean) {
                oldStates += inFlight
            }

            override fun onClearFinished(kind: UserDataManager.ClearKind, ok: Boolean) {
                oldFinishes += kind to ok
            }
        }

        val newStates = mutableListOf<Boolean>()
        val newFinishes = mutableListOf<Pair<UserDataManager.ClearKind, Boolean>>()
        val newListener = object : UserDataManager.ClearListener {
            override fun onClearStateChanged(inFlight: Boolean) {
                newStates += inFlight
            }

            override fun onClearFinished(kind: UserDataManager.ClearKind, ok: Boolean) {
                newFinishes += kind to ok
            }
        }

        var deferredDone: ((Boolean) -> Unit)? = null
        var callbackResult: Boolean? = null

        UserDataManager.addClearListener(oldListener)
        try {
            assertFalse(UserDataManager.isClearInFlight)
            UserDataManager.runTrackedClear(
                kind = UserDataManager.ClearKind.CHINESE,
                onComplete = { callbackResult = it },
                start = { done -> deferredDone = done },
            )
            assertTrue(UserDataManager.isClearInFlight)
            assertEquals(listOf(true), oldStates)

            // Simulate Activity rotation: old listener detaches, recreated Activity attaches.
            UserDataManager.removeClearListener(oldListener)
            UserDataManager.addClearListener(newListener)
            assertTrue("new Activity must observe in-flight clear", UserDataManager.isClearInFlight)

            // Background Rime delete completes after rotation.
            deferredDone!!.invoke(true)
            assertFalse(UserDataManager.isClearInFlight)
            assertTrue("old listener must not receive post-detach events", oldFinishes.isEmpty())
            assertEquals(listOf(false), newStates)
            assertEquals(listOf(UserDataManager.ClearKind.CHINESE to true), newFinishes)
            assertEquals(true, callbackResult)
        } finally {
            UserDataManager.removeClearListener(oldListener)
            UserDataManager.removeClearListener(newListener)
        }
    }

    @Test
    fun trackedClearResetsInFlightFlagWhenStartThrowsSynchronously() {
        var threw = false
        try {
            UserDataManager.runTrackedClear(
                kind = UserDataManager.ClearKind.ALL,
                onComplete = {},
                start = { throw IllegalStateException("boom") },
            )
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(UserDataManager.isClearInFlight)
    }

    @Test
    fun runIoDeliversFalseAndClearsInFlightWhenTaskThrowsNonIoExceptionOrIsRejected() {
        var result: Boolean? = null
        UserDataManager.runTrackedClear(
            kind = UserDataManager.ClearKind.ENGLISH,
            onComplete = { result = it },
            start = { done ->
                UserDataManager.runIo(
                    task = { throw SecurityException("denied") },
                    ioExecute = { runnable ->
                        runnable.run()
                        true
                    },
                    postResult = { it() },
                    onComplete = done,
                )
            },
        )
        assertEquals(false, result)
        assertFalse(UserDataManager.isClearInFlight)

        result = null
        UserDataManager.runTrackedClear(
            kind = UserDataManager.ClearKind.EMOJI,
            onComplete = { result = it },
            start = { done ->
                UserDataManager.runIo(
                    task = { true },
                    ioExecute = { false },
                    postResult = { it() },
                    onComplete = done,
                )
            },
        )
        assertEquals(false, result)
        assertFalse(UserDataManager.isClearInFlight)
    }

    @Test
    fun offlineClearsDeliverFalseWhenIoSubmissionIsRejected() {
        val dummy = java.io.File("unused")
        var chineseOk: Boolean? = null
        UserDataManager.clearChineseOffline(
            historyFile = dummy,
            userDbDir = dummy,
            ioExecute = { false },
            postResult = { it() },
            onComplete = { chineseOk = it },
        )
        assertEquals(false, chineseOk)

        var allOk: Boolean? = null
        UserDataManager.clearAllOffline(
            englishFile = dummy,
            chineseHistoryFile = dummy,
            emojiFile = dummy,
            kaomojiFile = dummy,
            clipboardFile = dummy,
            userDbDir = dummy,
            ioExecute = { false },
            postResult = { it() },
            onComplete = { allOk = it },
        )
        assertEquals(false, allOk)
    }
}
