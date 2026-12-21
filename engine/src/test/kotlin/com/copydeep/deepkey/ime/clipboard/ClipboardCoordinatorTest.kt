package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.spi.ClipboardViewGateway
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import java.io.File
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClipboardCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class ImmediateScheduler : MainScheduler {
        val queue = ArrayDeque<Runnable>()
        var defer = false

        override fun post(runnable: Runnable) {
            if (defer) queue.addLast(runnable) else runnable.run()
        }

        override fun postDelayed(runnable: Runnable, delayMs: Long) {
            post(runnable)
        }

        override fun removeCallbacks(runnable: Runnable) {
            queue.remove(runnable)
        }

        fun drain() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    private class FakeClipboardSource : SystemClipboardSource {
        var current: SystemClipboardSource.Clip? = null
        private var listener: (() -> Unit)? = null

        override fun readPrimaryClip(): SystemClipboardSource.Clip? = current

        override fun setOnPrimaryClipChangedListener(listener: (() -> Unit)?) {
            this.listener = listener
        }

        fun fireClipChanged(text: String?, timestamp: Long) {
            current = if (text != null) SystemClipboardSource.Clip(text, timestamp) else null
            listener?.invoke()
        }
    }

    private class FakeViewGateway : ClipboardViewGateway {
        override var isClipboardPageActive: Boolean = false
        override var chromeLanguageTag: String = KeyboardStrings.LANG_EN
        var recent: List<String> = emptyList()
        var favorites: List<String> = emptyList()
        val toasts = mutableListOf<String>()

        override fun setClipboardEntries(recent: List<String>, favorites: List<String>) {
            this.recent = recent
            this.favorites = favorites
        }

        override fun showToast(message: String) {
            toasts += message
        }
    }

    private fun createCoordinator(
        file: File = File(tempFolder.root, "clipboard.tsv"),
        source: FakeClipboardSource = FakeClipboardSource(),
        scheduler: ImmediateScheduler = ImmediateScheduler(),
        view: FakeViewGateway = FakeViewGateway(),
        keyboardShown: () -> Boolean = { true },
        capsuleEnabled: () -> Boolean = { true },
        onNewClip: (String) -> Unit = {},
        onCapsuleInvalidated: () -> Unit = {},
        nowElapsedMs: () -> Long = { 10_000L },
        nowWallMs: () -> Long = { 100_000L },
    ): ClipboardCoordinator = ClipboardCoordinator(
        clipboardSource = source,
        scheduler = scheduler,
        ioExecutor = Executor { it.run() },
        historyFile = file,
        viewProvider = { view },
        isKeyboardShown = keyboardShown,
        isCapsuleEnabled = capsuleEnabled,
        onNewClip = onNewClip,
        onCapsuleInvalidated = onCapsuleInvalidated,
        nowElapsedMs = nowElapsedMs,
        nowWallMs = nowWallMs,
    )

    @Test
    fun listenerCapturesFreshClipNotifiesCapsuleAndUpdatesActiveClipboardPage() {
        val source = FakeClipboardSource()
        val view = FakeViewGateway().apply { isClipboardPageActive = true }
        val notified = mutableListOf<String>()
        var invalidated = 0
        val coordinator = createCoordinator(
            source = source,
            view = view,
            onNewClip = { notified += it },
            onCapsuleInvalidated = { invalidated++ },
        ).apply { attach() }

        source.fireClipChanged("OTP 482910", timestamp = 99_500L)

        assertEquals(listOf("OTP 482910"), notified)
        assertEquals("OTP 482910", coordinator.pendingCapsuleText())
        assertEquals(listOf("OTP 482910"), view.recent)

        // Duplicate notification with same text and timestamp is ignored.
        source.fireClipChanged("OTP 482910", timestamp = 99_500L)
        assertEquals(1, notified.size)

        // Sensitive / cleared system clip drops dedup and invalidates pending capsule.
        source.fireClipChanged(null, timestamp = 0L)
        assertNull(coordinator.pendingCapsuleText())
        assertEquals(1, invalidated)

        // Re-copying the earlier text after a sensitive clip is captured again.
        source.fireClipChanged("OTP 482910", timestamp = 100_000L)
        assertEquals(listOf("OTP 482910", "OTP 482910"), notified)
        coordinator.close()
    }

    @Test
    fun coldStartHydrationDefersInitialSyncAndSkipsAlreadyPersistedClip() {
        val file = File(tempFolder.root, "clipboard.tsv")
        val seed = ClipboardHistoryStore.load(file)
        seed.record("old-clip")
        seed.close()

        val source = FakeClipboardSource().apply {
            current = SystemClipboardSource.Clip("old-clip", timestamp = 99_000L)
        }
        val scheduler = ImmediateScheduler().apply { defer = true }
        val notified = mutableListOf<String>()
        val coordinator = createCoordinator(
            file = file,
            source = source,
            scheduler = scheduler,
            onNewClip = { notified += it },
        )

        // Invoked before disk hydration completes: deferred until hydration drains.
        coordinator.syncFromSystem(fromListener = false)
        assertEquals(emptyList<String>(), notified)

        scheduler.defer = false
        scheduler.drain()

        // Persisted clip matches system clipboard -> must NOT fire a spurious capsule.
        assertEquals(emptyList<String>(), notified)
        assertNull(coordinator.pendingCapsuleText())
        coordinator.close()
    }

    @Test
    fun favoriteDeleteAndClearActionsUpdateViewAndShowLocalizedToasts() {
        val source = FakeClipboardSource()
        val view = FakeViewGateway().apply {
            isClipboardPageActive = true
            chromeLanguageTag = KeyboardStrings.LANG_ZH
        }
        var invalidated = 0
        val coordinator = createCoordinator(
            source = source,
            view = view,
            onCapsuleInvalidated = { invalidated++ },
        ).apply { attach() }

        source.fireClipChanged("item-1", timestamp = 99_000L)
        source.fireClipChanged("item-2", timestamp = 99_500L)
        assertEquals("item-2", coordinator.pendingCapsuleText())

        coordinator.addFavorite("item-1")
        assertEquals(listOf("item-1"), view.favorites)
        assertEquals(KeyboardStrings.CHINESE.clipboardToastFavorited, view.toasts.last())

        coordinator.addFavorite("item-1")
        assertEquals(KeyboardStrings.CHINESE.clipboardToastAlreadyFavorited, view.toasts.last())

        coordinator.addFavorite("item-2")
        coordinator.moveFavorite("item-2", delta = -1)
        assertEquals(listOf("item-2", "item-1"), view.favorites)

        // Deleting recent item matching pending capsule consumes & invalidates capsule.
        coordinator.deleteItem(ClipboardTab.RECENT, "item-2")
        assertNull(coordinator.pendingCapsuleText())
        assertEquals(1, invalidated)
        assertEquals(listOf("item-1"), view.recent)
        assertEquals(KeyboardStrings.CHINESE.clipboardToastDeleted, view.toasts.last())

        coordinator.clearTab(ClipboardTab.RECENT)
        assertEquals(emptyList<String>(), view.recent)
        assertEquals(KeyboardStrings.CHINESE.clipboardToastCleared, view.toasts.last())
        coordinator.close()
    }

    @Test
    fun clearAllKeepsCurrentSystemClipSuppressedUntilNewCopyArrives() {
        val source = FakeClipboardSource()
        val view = FakeViewGateway().apply { isClipboardPageActive = true }
        val notified = mutableListOf<String>()
        val coordinator = createCoordinator(
            source = source,
            view = view,
            onNewClip = { notified += it },
        ).apply { attach() }

        source.fireClipChanged("persist-me", timestamp = 99_500L)
        assertEquals(1, notified.size)

        coordinator.clearAllSync()
        coordinator.onClearedAllOnMain()
        assertEquals(emptyList<String>(), view.recent)
        assertNull(coordinator.pendingCapsuleText())

        // Re-syncing while the same clip is still on the system clipboard does not resurrect it.
        coordinator.syncFromSystem(fromListener = false)
        assertEquals(emptyList<String>(), view.recent)
        assertEquals(1, notified.size)
        coordinator.close()
    }

    @Test
    fun replacingClipThatFailsFreshnessInvalidatesPriorPendingCapsule() {
        val source = FakeClipboardSource()
        var invalidated = 0
        val coordinator = createCoordinator(
            source = source,
            onCapsuleInvalidated = { invalidated++ },
            nowWallMs = { 1_000_000L },
        ).apply { attach() }

        source.fireClipChanged("fresh-first", timestamp = 999_000L)
        assertEquals("fresh-first", coordinator.pendingCapsuleText())
        assertEquals(0, invalidated)

        // Focus sync observes a different system clip with no valid fresh timestamp.
        source.current = SystemClipboardSource.Clip("newer-stale-clip", timestamp = 0L)
        coordinator.syncFromSystem(fromListener = false)

        assertNull(coordinator.pendingCapsuleText())
        assertEquals(1, invalidated)
        coordinator.close()
    }
}
