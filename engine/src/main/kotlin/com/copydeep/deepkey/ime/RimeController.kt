package com.copydeep.deepkey.ime

import android.content.Context
import android.os.Handler
import android.util.Log
import com.copydeep.deepkey.core.model.ChineseSchema
import com.copydeep.deepkey.core.model.ComposingState
import com.copydeep.deepkey.ime.chinese.RimeAssets
import com.copydeep.deepkey.ime.chinese.RimeChineseEngine
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns per-service librime startup, userdb reset, and ordered teardown on top
 * of the process-wide [RimeRuntimeExecutor].
 *
 * Sharing one process-wide FIFO Rime executor with worker-confined ownership
 * epochs guarantees:
 * - Chinese startup stays isolated from English lexicon and emoji loaders.
 * - A delayed [close] from an older service instance can never call
 *   `nativeStop()` or `nativeDestroySession()` against a newer service's live
 *   librime runtime.
 * - Every `userDbDir` deletion (live, shutting down, or never-prepared)
 *   serializes cleanly with `nativeStart()` and `nativeStop()`.
 */
class RimeController internal constructor(
    private val postServiceMain: (Runnable) -> Unit,
    private val postUiMain: (() -> Unit) -> Unit,
    private val isActive: () -> Boolean,
    private val onAsyncStateUpdated: (ComposingState) -> Unit,
    private val onReady: (RimeChineseEngine) -> Unit,
    private val onError: (RimeAssets.Error) -> Boolean,
    private val onRuntimeRevoked: () -> Unit = {},
    private val runtime: RimeRuntimeExecutor,
    private val ensureAssetsAction: () -> Unit,
    private val prepareEngineAction: (
        executor: Executor,
        mainExecutor: Executor,
        initialSchema: ChineseSchema,
        initialFuzzyPinyin: Boolean,
        initialPinyinCorrection: Boolean,
        initialMixedEnglish: Boolean,
        shouldContinue: () -> Boolean,
        onNativeStarted: () -> Unit,
        onNativeStopped: () -> Unit,
        onAsyncStateUpdated: (ComposingState) -> Unit,
        onReady: (RimeChineseEngine) -> Unit,
        onError: (RimeAssets.Error) -> Unit,
    ) -> Unit,
    private val logWarning: (String) -> Unit = { message -> Log.w(TAG, message) },
) {

    constructor(
        context: Context,
        handler: Handler,
        appVersionName: () -> String,
        isActive: () -> Boolean,
        onAsyncStateUpdated: (ComposingState) -> Unit = {},
        onReady: (RimeChineseEngine) -> Unit,
        /** Displays an initialization error; returns true when shown so retries can notify once visible. */
        onError: (RimeAssets.Error) -> Boolean,
        /** Invoked on service main thread when another service or offline clear tears down our live runtime. */
        onRuntimeRevoked: () -> Unit = {},
    ) : this(
        postServiceMain = handler::post,
        postUiMain = UserDataManager::postMain,
        isActive = isActive,
        onAsyncStateUpdated = onAsyncStateUpdated,
        onReady = onReady,
        onError = onError,
        onRuntimeRevoked = onRuntimeRevoked,
        runtime = RimeRuntimeExecutor.shared,
        ensureAssetsAction = context.applicationContext.let { appContext ->
            {
                RimeAssets.ensure(
                    appContext,
                    onReady = {},
                    onError = { error -> Log.w(TAG, "prebuilt rime unavailable: $error") },
                )
            }
        },
        prepareEngineAction = context.applicationContext.let { appContext ->
            {
                    executor,
                    mainExecutor,
                    initialSchema,
                    initialFuzzyPinyin,
                    initialPinyinCorrection,
                    initialMixedEnglish,
                    shouldContinue,
                    onNativeStarted,
                    onNativeStopped,
                    onAsyncUpdated,
                    readyCallback,
                    errorCallback,
                ->
                RimeChineseEngine.prepare(
                    context = appContext,
                    version = appVersionName(),
                    executor = executor,
                    mainExecutor = mainExecutor,
                    initialSchema = initialSchema,
                    initialFuzzyPinyin = initialFuzzyPinyin,
                    initialPinyinCorrection = initialPinyinCorrection,
                    initialMixedEnglish = initialMixedEnglish,
                    shouldContinue = shouldContinue,
                    onNativeStarted = onNativeStarted,
                    onNativeStopped = onNativeStopped,
                    onAsyncStateUpdated = onAsyncUpdated,
                    onReady = readyCallback,
                    onError = errorCallback,
                )
            }
        },
    )

    var engine: RimeChineseEngine? = null
        private set

    private var preparing = false
    private var errorShown = false
    private var ownedEpoch: Long = 0L
    private val generation = AtomicInteger(0)

    /** Extracts the prebuilt rime tree so the first Chinese switch is quick. */
    fun ensureAssets() {
        if (!isActive()) return
        ensureAssetsAction()
    }

    /** Starts librime if it is not running and no start is in flight. */
    fun prepare(
        initialSchema: ChineseSchema = ChineseSchema.QWERTY,
        initialFuzzyPinyin: Boolean = true,
        initialPinyinCorrection: Boolean = true,
        initialMixedEnglish: Boolean = true,
    ) {
        if (!isActive() || engine != null || preparing) return
        preparing = true
        val token = generation.get()
        val epoch = runtime.allocateEpoch()
        ownedEpoch = epoch
        prepareEngineAction(
            runtime.executor,
            Executor { runnable -> postServiceMain(runnable) },
            initialSchema,
            initialFuzzyPinyin,
            initialPinyinCorrection,
            initialMixedEnglish,
            { token == generation.get() && isActive() },
            {
                runtime.markStartedOnWorker(epoch) {
                    postServiceMain(
                        Runnable {
                            if (ownedEpoch == epoch) {
                                generation.incrementAndGet()
                                preparing = false
                                val revoked = engine
                                engine = null
                                ownedEpoch = 0L
                                revoked?.markClosedLocally()
                                if (isActive()) {
                                    onRuntimeRevoked()
                                }
                            }
                        },
                    )
                }
            },
            { runtime.markStoppedOnWorker(epoch) },
            { state ->
                if (token == generation.get() && isActive()) {
                    onAsyncStateUpdated(state)
                }
            },
            { ready ->
                postServiceMain(
                    Runnable {
                        if (token != generation.get()) {
                            // A newer generation already scheduled reset/close or
                            // cancelPending. Stop the runtime if our epoch still
                            // owns it so a failed follow-up prepare() cannot leak
                            // LevelDB handles; otherwise mark closed locally.
                            ready.markClosing()
                            if (ownedEpoch == epoch) ownedEpoch = 0L
                            runtime.stopIfOwned(epoch, ready)
                            return@Runnable
                        }
                        if (!isActive()) {
                            preparing = false
                            ready.markClosing()
                            if (ownedEpoch == epoch) ownedEpoch = 0L
                            runtime.stopIfOwned(epoch, ready)
                            return@Runnable
                        }
                        preparing = false
                        errorShown = false
                        engine = ready
                        onReady(ready)
                    },
                )
            },
            { error ->
                postServiceMain(
                    Runnable {
                        if (token != generation.get()) return@Runnable
                        preparing = false
                        if (ownedEpoch == epoch) ownedEpoch = 0L
                        logWarning("librime unavailable: $error")
                        if (isActive() && !errorShown && onError(error)) {
                            errorShown = true
                        }
                    },
                )
            },
        )
    }

    /**
     * Invalidates any in-flight [prepare] so a stale engine cannot be delivered
     * after the caller begins resetting or replacing Chinese state. Preserves
     * [ownedEpoch] so a subsequent [resetUserDb] or [close] still tears down
     * any native runtime started before cancellation took effect.
     */
    fun cancelPending() {
        generation.incrementAndGet()
        preparing = false
    }

    /**
     * Safely stops librime on the process-wide [RimeRuntimeExecutor] before
     * deleting [userDbDir], preventing LevelDB lock races with any in-flight
     * [prepare] or [close] across service instances. Restarts librime afterward
     * when [restartAfter] is true.
     */
    fun resetUserDb(
        userDbDir: File,
        restartAfter: Boolean,
        restartSchema: ChineseSchema = ChineseSchema.QWERTY,
        restartFuzzyPinyin: Boolean = true,
        restartPinyinCorrection: Boolean = true,
        restartMixedEnglish: Boolean = true,
        onComplete: (Boolean) -> Unit,
    ) {
        val token = generation.incrementAndGet()
        preparing = false
        val previous = engine
        engine = null
        val closingEpoch = ownedEpoch
        ownedEpoch = 0L
        previous?.markClosing()
        runtime.resetUserDb(
            userDbDir = userDbDir,
            closingEpoch = closingEpoch,
            previous = previous,
        ) { deleted ->
            postUiMain {
                onComplete(deleted)
                if (token == generation.get() && restartAfter && isActive()) {
                    prepare(restartSchema, restartFuzzyPinyin, restartPinyinCorrection, restartMixedEnglish)
                }
            }
        }
    }

    fun clearError() {
        errorShown = false
    }

    /**
     * Schedules idempotent, epoch-guarded teardown on the process-wide
     * [RimeRuntimeExecutor] without blocking the main thread or shutting down
     * the shared executor.
     */
    fun close() {
        generation.incrementAndGet()
        val previous = engine
        engine = null
        preparing = false
        val closingEpoch = ownedEpoch
        ownedEpoch = 0L
        previous?.markClosing()
        if (closingEpoch != 0L) {
            runtime.stopIfOwned(closingEpoch, previous)
        } else {
            previous?.markClosedLocally()
        }
    }

    private companion object {
        const val TAG = "RimeController"
    }
}
