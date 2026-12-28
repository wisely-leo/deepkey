package com.copydeep.deepkey.ime

import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.ime.chinese.RimeChineseEngine
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RimeControllerTest {

    private class ManualExecutor : Executor {
        private val queue = ArrayDeque<Runnable>()

        override fun execute(command: Runnable) {
            queue.addLast(command)
        }

        val pendingCount: Int get() = queue.size

        fun runNext(): Boolean {
            val next = queue.removeFirstOrNull() ?: return false
            next.run()
            return true
        }

        fun drain() {
            while (runNext()) {
                // Drain in FIFO order.
            }
        }
    }

    private class RecordingBridge(
        private val events: MutableList<String>,
    ) : RimeChineseEngine.NativeBridge {
        override fun selectSchema(session: Long, schemaId: String): Boolean = true
        override fun setOption(session: Long, option: String, value: Boolean) {}
        override fun setInput(session: Long, input: String): Boolean = true
        override fun menu(
            session: Long,
            limit: Int,
            spans: IntArray,
            comments: Array<String?>?,
        ): Array<String> = emptyArray()

        override fun select(session: Long, index: Int): String? = null
        override fun clear(session: Long) {}
        override fun destroySession(session: Long) {
            events += "destroySession($session)"
        }
    }

    private fun createController(
        runtime: RimeRuntimeExecutor,
        serviceMain: ManualExecutor,
        uiMain: ManualExecutor,
        events: MutableList<String>,
        sessionIdProvider: () -> Long,
        active: () -> Boolean = { true },
        onReady: (RimeChineseEngine) -> Unit = {},
        onRuntimeRevoked: () -> Unit = {},
    ): RimeController {
        val bridge = RecordingBridge(events)
        return RimeController(
            postServiceMain = { serviceMain.execute(it) },
            postUiMain = { action -> uiMain.execute(Runnable { action() }) },
            isActive = active,
            onAsyncStateUpdated = {},
            onReady = onReady,
            onError = { true },
            onRuntimeRevoked = onRuntimeRevoked,
            runtime = runtime,
            ensureAssetsAction = {},
            prepareEngineAction = {
                    executor,
                    mainExecutor,
                    initialSchema,
                    initialFuzzyPinyin,
                    initialPinyinCorrection,
                    initialMixedEnglish,
                    shouldContinue,
                    onNativeStarted,
                    _,
                    onAsyncUpdated,
                    readyCallback,
                    _,
                ->
                executor.execute {
                    if (!shouldContinue()) return@execute
                    val sid = sessionIdProvider()
                    events += "nativeStart($sid)"
                    onNativeStarted()
                    readyCallback(
                        RimeChineseEngine(
                            session = sid,
                            initialSchema = initialSchema,
                            initialFuzzyPinyin = initialFuzzyPinyin,
                            initialPinyinCorrection = initialPinyinCorrection,
                            initialMixedEnglish = initialMixedEnglish,
                            queryExecutor = executor,
                            mainExecutor = mainExecutor,
                            onAsyncStateUpdated = onAsyncUpdated,
                            bridge = bridge,
                        ),
                    )
                }
            },
            logWarning = {},
        )
    }

    @Test
    fun olderServiceCloseCannotStopNewerServiceRuntime() {
        val worker = ManualExecutor()
        val service1Main = ManualExecutor()
        val service2Main = ManualExecutor()
        val uiMain = ManualExecutor()
        val events = mutableListOf<String>()
        val runtime = RimeRuntimeExecutor(
            executor = worker,
            stopNative = { events += "nativeStop" },
        )
        var nextSession = 100L

        val service1 = createController(runtime, service1Main, uiMain, events, { ++nextSession })
        val service2 = createController(runtime, service2Main, uiMain, events, { ++nextSession })

        service1.prepare()
        worker.drain()
        service1Main.drain()
        assertNotNull(service1.engine)

        // Newer service starts on the same process-wide runtime before old service closes.
        service2.prepare()
        worker.drain()
        service2Main.drain()
        assertNotNull(service2.engine)

        // Delayed close() from the older service must NOT call nativeStop() or destroySession().
        service1.close()
        worker.drain()

        assertEquals(listOf("nativeStart(101)", "nativeStart(102)"), events)
        assertNull(service1.engine)
        assertNotNull(service2.engine)

        // Closing the active newer service cleanly tears down its own runtime.
        service2.close()
        worker.drain()
        assertEquals(
            listOf("nativeStart(101)", "nativeStart(102)", "destroySession(102)", "nativeStop"),
            events,
        )
    }

    @Test
    fun closeWhilePrepareInFlightStopsNativeAfterStartCompletesAndDropsStaleEngine() {
        val worker = ManualExecutor()
        val serviceMain = ManualExecutor()
        val uiMain = ManualExecutor()
        val events = mutableListOf<String>()
        val runtime = RimeRuntimeExecutor(
            executor = worker,
            stopNative = { events += "nativeStop" },
        )
        var readyDelivered = 0
        val controller = createController(
            runtime = runtime,
            serviceMain = serviceMain,
            uiMain = uiMain,
            events = events,
            sessionIdProvider = { 101L },
            onReady = { readyDelivered++ },
        )

        // Start executes on worker, posting onReady to serviceMain.
        controller.prepare()
        assertTrue(worker.runNext())
        assertEquals(1, serviceMain.pendingCount)

        // Service closes before serviceMain dispatches onReady.
        controller.close()
        worker.drain()
        serviceMain.drain()

        assertEquals(0, readyDelivered)
        assertNull(controller.engine)
        assertEquals(listOf("nativeStart(101)", "nativeStop"), events)
    }

    @Test
    fun closeIsIdempotentAndOnlyStopsNativeOnce() {
        val worker = ManualExecutor()
        val serviceMain = ManualExecutor()
        val uiMain = ManualExecutor()
        val events = mutableListOf<String>()
        val runtime = RimeRuntimeExecutor(
            executor = worker,
            stopNative = { events += "nativeStop" },
        )
        val controller = createController(runtime, serviceMain, uiMain, events, { 101L })

        controller.prepare()
        worker.drain()
        serviceMain.drain()

        controller.close()
        controller.close()
        worker.drain()

        assertEquals(listOf("nativeStart(101)", "destroySession(101)", "nativeStop"), events)
    }

    @Test
    fun resetUserDbSerializesOnRimeExecutorAcrossNeverPreparedLiveAndPostCloseStates() {
        val dir = Files.createTempDirectory("rime-reset-test").toFile()
        try {
            val worker = ManualExecutor()
            val serviceMain = ManualExecutor()
            val uiMain = ManualExecutor()
            val events = mutableListOf<String>()
            val runtime = RimeRuntimeExecutor(
                executor = worker,
                stopNative = { events += "nativeStop" },
            )
            var nextSession = 200L
            val controller = createController(runtime, serviceMain, uiMain, events, { ++nextSession })

            // 1. Never prepared: still runs on shared Rime executor (never offloaded elsewhere).
            val userDb = File(dir, "rime_ice.userdb").apply {
                mkdirs()
                File(this, "CURRENT").writeText("manifest")
            }
            var done1: Boolean? = null
            controller.resetUserDb(userDb, restartAfter = false) { done1 = it }
            assertTrue("userDbDir must not be deleted synchronously", userDb.exists())
            assertEquals(1, worker.pendingCount)
            worker.drain()
            uiMain.drain()
            assertEquals(true, done1)
            assertFalse(userDb.exists())
            assertEquals(emptyList<String>(), events)

            // 2. Live engine: stops native BEFORE deleting userDbDir, then restarts on request.
            controller.prepare()
            worker.drain()
            serviceMain.drain()
            userDb.mkdirs()
            File(userDb, "LOCK").writeText("locked")

            var done2: Boolean? = null
            controller.resetUserDb(
                userDbDir = userDb,
                restartAfter = true,
                restartSchema = ChineseSchema.T9,
            ) { done2 = it }
            worker.drain()
            assertFalse(userDb.exists())
            uiMain.drain()
            assertEquals(true, done2)
            // Restart queued a fresh prepare() on the same worker.
            worker.drain()
            serviceMain.drain()
            assertEquals(
                listOf("nativeStart(201)", "destroySession(201)", "nativeStop", "nativeStart(202)"),
                events,
            )
            assertEquals(ChineseSchema.T9, controller.engine?.schema)

            // 3. After close(): resetUserDb still serializes behind close() on the same worker.
            userDb.mkdirs()
            File(userDb, "LOG").writeText("log")
            controller.close()
            var done3: Boolean? = null
            controller.resetUserDb(userDb, restartAfter = false) { done3 = it }
            assertEquals(2, worker.pendingCount)
            worker.drain()
            uiMain.drain()
            assertEquals(true, done3)
            assertFalse(userDb.exists())
            assertEquals(
                listOf(
                    "nativeStart(201)",
                    "destroySession(201)",
                    "nativeStop",
                    "nativeStart(202)",
                    "destroySession(202)",
                    "nativeStop",
                ),
                events,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun offlineUserDataManagerClearsSerializeUserDbOnRimeExecutor() {
        val dir = Files.createTempDirectory("offline-clear-test").toFile()
        try {
            val ioQueue = ManualExecutor()
            val rimeWorker = ManualExecutor()
            val uiMain = ManualExecutor()
            val events = mutableListOf<String>()
            val runtime = RimeRuntimeExecutor(
                executor = rimeWorker,
                stopNative = { events += "nativeStop" },
            )

            // Simulate a leftover native runtime active on the shared Rime worker.
            val epoch = runtime.allocateEpoch()
            rimeWorker.execute { runtime.markStartedOnWorker(epoch) }
            rimeWorker.drain()

            val zhHistory = File(dir, "zh_history.tsv").apply { writeText("v1\n") }
            val userDb = File(dir, "rime_ice.userdb").apply {
                mkdirs()
                File(this, "CURRENT").writeText("db")
            }

            var clearChineseOk: Boolean? = null
            UserDataManager.clearChineseOffline(
                historyFile = zhHistory,
                userDbDir = userDb,
                rimeRuntime = runtime,
                ioExecute = { runnable ->
                    ioQueue.execute(runnable)
                    true
                },
                postResult = { action -> uiMain.execute(Runnable { action() }) },
                onComplete = { clearChineseOk = it },
            )

            // Draining HistorySaveScheduler deletes only the TSV file; userDb waits on rimeWorker.
            ioQueue.drain()
            assertFalse(zhHistory.exists())
            assertTrue("userDbDir must wait for Rime executor", userDb.exists())
            assertNull(clearChineseOk)

            // Draining rimeWorker stops native first, then deletes userDbDir.
            rimeWorker.drain()
            uiMain.drain()
            assertEquals(listOf("nativeStop"), events)
            assertFalse(userDb.exists())
            assertEquals(true, clearChineseOk)

            // Same serialization invariant for clearAllOffline.
            val enFile = File(dir, "en.tsv").apply { writeText("v1\n") }
            val emojiFile = File(dir, "emoji.tsv").apply { writeText("v1\n") }
            val kaomojiFile = File(dir, "kaomoji.tsv").apply { writeText("v1\n") }
            val clipFile = File(dir, "clip.tsv").apply { writeText("v2\n") }
            zhHistory.writeText("v1\n")
            userDb.mkdirs()
            File(userDb, "CURRENT").writeText("db2")

            var clearAllOk: Boolean? = null
            UserDataManager.clearAllOffline(
                englishFile = enFile,
                chineseHistoryFile = zhHistory,
                emojiFile = emojiFile,
                kaomojiFile = kaomojiFile,
                clipboardFile = clipFile,
                userDbDir = userDb,
                rimeRuntime = runtime,
                ioExecute = { runnable ->
                    ioQueue.execute(runnable)
                    true
                },
                postResult = { action -> uiMain.execute(Runnable { action() }) },
                onComplete = { clearAllOk = it },
            )

            ioQueue.drain()
            assertFalse(enFile.exists())
            assertFalse(zhHistory.exists())
            assertFalse(emojiFile.exists())
            assertFalse(kaomojiFile.exists())
            assertFalse(clipFile.exists())
            assertTrue("userDbDir must still wait for Rime executor in clearAll", userDb.exists())
            assertNull(clearAllOk)

            rimeWorker.drain()
            uiMain.drain()
            assertFalse(userDb.exists())
            assertEquals(true, clearAllOk)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun crossServiceResetRevokesNewerServiceRuntimeAndAllowsRecovery() {
        val dir = Files.createTempDirectory("rime-revoke-test").toFile()
        try {
            val worker = ManualExecutor()
            val service1Main = ManualExecutor()
            val service2Main = ManualExecutor()
            val uiMain = ManualExecutor()
            val events = mutableListOf<String>()
            val runtime = RimeRuntimeExecutor(
                executor = worker,
                stopNative = { events += "nativeStop" },
            )
            var nextSession = 300L
            var revokedCount = 0

            val service1 = createController(runtime, service1Main, uiMain, events, { ++nextSession })
            val service2 = createController(
                runtime = runtime,
                serviceMain = service2Main,
                uiMain = uiMain,
                events = events,
                sessionIdProvider = { ++nextSession },
                onRuntimeRevoked = { revokedCount++ },
            )

            // Service 1 closes, Service 2 starts live librime.
            service1.prepare()
            worker.drain()
            service1Main.drain()
            service1.close()
            worker.drain()

            service2.prepare()
            worker.drain()
            service2Main.drain()
            assertNotNull(service2.engine)

            // Delayed resetUserDb from dying Service 1 stops native -> must notify live Service 2.
            val userDb = File(dir, "rime_ice.userdb").apply { mkdirs() }
            var resetOk: Boolean? = null
            service1.resetUserDb(userDb, restartAfter = false) { resetOk = it }
            worker.drain()
            uiMain.drain()
            service2Main.drain()

            assertEquals(true, resetOk)
            assertEquals(1, revokedCount)
            assertNull("Revoked service must clear stale engine reference", service2.engine)
            assertTrue("nativeStop must have been called", events.last() == "nativeStop")
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun cancelPendingFollowedByFailedPrepareStillStopsEarlierNativeRuntime() {
        val worker = ManualExecutor()
        val serviceMain = ManualExecutor()
        val uiMain = ManualExecutor()
        val events = mutableListOf<String>()
        val runtime = RimeRuntimeExecutor(
            executor = worker,
            stopNative = { events += "nativeStop" },
        )
        var attempt = 0
        val bridge = RecordingBridge(events)
        val controller = RimeController(
            postServiceMain = { serviceMain.execute(it) },
            postUiMain = { action -> uiMain.execute(Runnable { action() }) },
            isActive = { true },
            onAsyncStateUpdated = {},
            onReady = {},
            onError = { true },
            runtime = runtime,
            ensureAssetsAction = {},
            prepareEngineAction = {
                    executor,
                    mainExecutor,
                    initialSchema,
                    initialFuzzyPinyin,
                    initialPinyinCorrection,
                    initialMixedEnglish,
                    shouldContinue,
                    onNativeStarted,
                    _,
                    onAsyncUpdated,
                    readyCallback,
                    errorCallback,
                ->
                val currentAttempt = ++attempt
                executor.execute {
                    if (currentAttempt == 2) {
                        errorCallback(com.copydeep.deepkey.ime.chinese.RimeAssets.Error.EXTRACT_FAILED)
                        return@execute
                    }
                    if (!shouldContinue()) return@execute
                    val sid = 400L + currentAttempt
                    events += "nativeStart($sid)"
                    onNativeStarted()
                    readyCallback(
                        RimeChineseEngine(
                            session = sid,
                            initialSchema = initialSchema,
                            initialFuzzyPinyin = initialFuzzyPinyin,
                            initialPinyinCorrection = initialPinyinCorrection,
                            initialMixedEnglish = initialMixedEnglish,
                            queryExecutor = executor,
                            mainExecutor = mainExecutor,
                            onAsyncStateUpdated = onAsyncUpdated,
                            bridge = bridge,
                        ),
                    )
                }
            },
            logWarning = {},
        )

        // Attempt 1 runs nativeStart on worker, posting onReady to serviceMain.
        controller.prepare()
        assertTrue(worker.runNext())
        assertEquals(1, serviceMain.pendingCount)

        // cancelPending() followed immediately by Attempt 2 which fails before nativeStart().
        controller.cancelPending()
        controller.prepare()
        worker.drain()
        serviceMain.drain()
        worker.drain()

        assertNull(controller.engine)
        assertEquals(listOf("nativeStart(401)", "destroySession(401)", "nativeStop"), events)
    }

    @Test
    fun overlappingPrepareRevokesPreviousServiceRuntimeOnSuccessAndFailedStart() {
        val worker = ManualExecutor()
        val service1Main = ManualExecutor()
        val service2Main = ManualExecutor()
        val service3Main = ManualExecutor()
        val uiMain = ManualExecutor()
        val events = mutableListOf<String>()
        val runtime = RimeRuntimeExecutor(
            executor = worker,
            stopNative = { events += "nativeStop" },
        )
        var nextSession = 500L
        var service1Revoked = 0
        var service2Revoked = 0
        var service3Errors = 0

        val service1 = createController(
            runtime = runtime,
            serviceMain = service1Main,
            uiMain = uiMain,
            events = events,
            sessionIdProvider = { ++nextSession },
            onRuntimeRevoked = { service1Revoked++ },
        )
        val service2 = createController(
            runtime = runtime,
            serviceMain = service2Main,
            uiMain = uiMain,
            events = events,
            sessionIdProvider = { ++nextSession },
            onRuntimeRevoked = { service2Revoked++ },
        )

        // Service 1 starts normally.
        service1.prepare()
        worker.drain()
        service1Main.drain()
        assertNotNull(service1.engine)

        // Overlapping Service 2 nativeStart() supersedes Service 1 -> Service 1 must be revoked.
        service2.prepare()
        worker.drain()
        service1Main.drain()
        service2Main.drain()
        assertEquals(1, service1Revoked)
        assertNull(service1.engine)
        assertNotNull(service2.engine)

        // Service 3 nativeStart() fails after tearing down Service 2 -> Service 2 must be revoked,
        // while Service 3 itself still receives onError (not self-revoked).
        val service3 = RimeController(
            postServiceMain = { service3Main.execute(it) },
            postUiMain = { action -> uiMain.execute(Runnable { action() }) },
            isActive = { true },
            onAsyncStateUpdated = {},
            onReady = {},
            onError = {
                service3Errors++
                true
            },
            runtime = runtime,
            ensureAssetsAction = {},
            prepareEngineAction = {
                    executor,
                    _,
                    _,
                    _,
                    _,
                    _,
                    shouldContinue,
                    _,
                    onNativeStopped,
                    _,
                    _,
                    errorCallback,
                ->
                executor.execute {
                    if (!shouldContinue()) return@execute
                    onNativeStopped()
                    errorCallback(com.copydeep.deepkey.ime.chinese.RimeAssets.Error.EXTRACT_FAILED)
                }
            },
            logWarning = {},
        )
        service3.prepare()
        worker.drain()
        service2Main.drain()
        service3Main.drain()

        assertEquals(1, service2Revoked)
        assertNull(service2.engine)
        assertEquals(1, service3Errors)
    }
}
