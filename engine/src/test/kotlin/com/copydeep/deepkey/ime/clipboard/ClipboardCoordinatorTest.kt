package com.copydeep.deepkey.ime.clipboard

import com.copydeep.deepkey.core.model.ClipboardTab
import com.copydeep.deepkey.core.spi.ClipboardViewGateway
import com.copydeep.deepkey.core.spi.MainScheduler
import com.copydeep.deepkey.core.tuning.KeyboardStrings
import java.io.File
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        var nextResultOverride: SystemClipboardSource.ReadResult? = null
        var fullReadCount = 0
        private var listener: (() -> Unit)? = null

        override fun readPrimaryClip(): SystemClipboardSource.Clip? = current

        override fun readPrimaryClipResult(skipTimestamp: Long): SystemClipboardSource.ReadResult {
            nextResultOverride?.let { return it }
            val clip = current ?: return SystemClipboardSource.ReadResult.EmptyOrSensitive
            if (skipTimestamp > 0L && clip.timestamp > 0L && clip.timestamp == skipTimestamp) {
                return SystemClipboardSource.ReadResult.UnchangedTimestamp
            }
            fullReadCount++
            return SystemClipboardSource.ReadResult.Present(clip)
        }

        override fun setOnPrimaryClipChangedListener(listener: (() -> Unit)?) {
            this.listener = listener
        }

        fun fireClipChanged(text: String?, timestamp: Long) {
            nextResultOverride = null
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

    @Test
    fun clearedOrDeletedClipStaysSuppressedAcrossProcessRestartAndNeverWritesPlaintext() {
        val historyFile = File(tempFolder.root, "restart-clip.tsv")
        val ignoredFile = File(tempFolder.root, "restart-clip.tsv.ignored")
        val source = FakeClipboardSource()
        val view1 = FakeViewGateway().apply { isClipboardPageActive = true }

        val first = createCoordinator(file = historyFile, source = source, view = view1).apply { attach() }
        source.fireClipChanged("sensitive-token-999", timestamp = 99_500L)
        assertEquals(listOf("sensitive-token-999"), view1.recent)

        // Delete top recent clip and close (simulating process restart).
        first.deleteItem(ClipboardTab.RECENT, "sensitive-token-999")
        assertEquals(emptyList<String>(), view1.recent)
        first.close()

        // Marker file persists SHA-256 hash only, never plaintext.
        val rawMarker = ignoredFile.readText(Charsets.UTF_8)
        assertEquals(false, rawMarker.contains("sensitive-token-999"))

        // New process starts while old clip still sits on system clipboard -> must NOT resurrect.
        val view2 = FakeViewGateway().apply { isClipboardPageActive = true }
        val notified2 = mutableListOf<String>()
        val second = createCoordinator(
            file = historyFile,
            source = source,
            view = view2,
            onNewClip = { notified2 += it },
        ).apply { attach() }
        second.syncFromSystem(fromListener = false)
        assertEquals(emptyList<String>(), view2.recent)
        assertEquals(emptyList<String>(), notified2)

        // Copying a genuinely new clip clears the marker and captures normally.
        source.fireClipChanged("brand-new-clip", timestamp = 100_000L)
        assertEquals(listOf("brand-new-clip"), view2.recent)
        assertEquals(listOf("brand-new-clip"), notified2)
        second.close()
    }

    @Test
    fun transientBinderErrorPreservesDedupAndOversizedTimestampShortCircuitsFocusSync() {
        val source = FakeClipboardSource()
        val notified = mutableListOf<String>()
        var invalidated = 0
        val coordinator = createCoordinator(
            source = source,
            onNewClip = { notified += it },
            onCapsuleInvalidated = { invalidated++ },
        ).apply { attach() }

        source.fireClipChanged("keep-me", timestamp = 99_500L)
        assertEquals(1, notified.size)
        val readsBeforeFocusSync = source.fullReadCount

        // Focus sync with unchanged timestamp short-circuits without pulling full ClipData.
        coordinator.syncFromSystem(fromListener = false)
        assertEquals(readsBeforeFocusSync, source.fullReadCount)

        // Transient Binder error does NOT wipe dedup state or invalidate pending capsule.
        source.nextResultOverride = SystemClipboardSource.ReadResult.TransientError
        coordinator.syncFromSystem(fromListener = false)
        assertEquals("keep-me", coordinator.pendingCapsuleText())
        assertEquals(0, invalidated)

        // Recovering from transient error with same clip does NOT resurrect duplicate notification.
        source.nextResultOverride = null
        coordinator.syncFromSystem(fromListener = false)
        assertEquals(1, notified.size)

        // Oversized clip invalidates capsule and caches timestamp so repeated focus syncs short-circuit.
        source.nextResultOverride = SystemClipboardSource.ReadResult.OversizedOrBlank(timestamp = 123_456L)
        coordinator.syncFromSystem(fromListener = false)
        assertNull(coordinator.pendingCapsuleText())
        assertEquals(1, invalidated)

        source.nextResultOverride = null
        source.current = SystemClipboardSource.Clip("huge-placeholder", timestamp = 123_456L)
        val readsBeforeOversizedCheck = source.fullReadCount
        coordinator.syncFromSystem(fromListener = false)
        assertEquals(readsBeforeOversizedCheck, source.fullReadCount)
        coordinator.close()
    }

    @Test
    fun preHydrationAddFavoriteDefersUntilHydrationCompletesAndReportsRealLimitReached() {
        val file = File(tempFolder.root, "full-favs.tsv")
        val seed = ClipboardHistoryStore.load(file)
        for (i in 1..ClipboardHistoryStore.MAX_FAVORITES) {
            seed.addFavorite("disk-fav-$i", now = i.toLong())
        }
        seed.close()

        val source = FakeClipboardSource()
        val view = FakeViewGateway().apply {
            isClipboardPageActive = true
            chromeLanguageTag = KeyboardStrings.LANG_EN
        }
        val scheduler = ImmediateScheduler().apply { defer = true }
        val coordinator = createCoordinator(
            file = file,
            source = source,
            scheduler = scheduler,
            view = view,
        )

        // Attempt to favorite a 7th item before hydration finishes: must NOT show false "Added" toast.
        coordinator.addFavorite("seventh-item")
        assertEquals(emptyList<String>(), view.toasts)

        scheduler.defer = false
        scheduler.drain()

        assertEquals(ClipboardHistoryStore.MAX_FAVORITES, view.favorites.size)
        assertEquals(
            listOf(KeyboardStrings.ENGLISH.clipboardToastFavoritesFull(ClipboardHistoryStore.MAX_FAVORITES)),
            view.toasts,
        )
        coordinator.close()
    }

    @Test
    fun hydratedDeleteSuppressesOlderSystemClipButAllowsNewerAndZeroTimestampLiveRecopy() {
        val file = File(tempFolder.root, "hydrated-delete.tsv")
        val seed = ClipboardHistoryStore.load(file)
        seed.record("reusable-token")
        seed.close()

        val source = FakeClipboardSource()
        val view = FakeViewGateway().apply { isClipboardPageActive = true }
        val notified = mutableListOf<String>()
        var wallMs = 100_000L
        val coordinator = createCoordinator(
            file = file,
            source = source,
            view = view,
            onNewClip = { notified += it },
            nowWallMs = { wallMs },
        ).apply { attach() }

        // Delete hydrated recent item while system clipboard is transiently unreadable -> marker has clipTimestamp=0.
        source.nextResultOverride = SystemClipboardSource.ReadResult.TransientError
        coordinator.deleteItem(ClipboardTab.RECENT, "reusable-token")
        assertEquals(emptyList<String>(), view.recent)

        // Older system clip predating the delete stays suppressed on focus sync.
        source.nextResultOverride = null
        source.current = SystemClipboardSource.Clip("reusable-token", timestamp = 99_000L)
        coordinator.syncFromSystem(fromListener = false)
        assertEquals(emptyList<String>(), view.recent)
        assertEquals(emptyList<String>(), notified)

        // Explicit newer re-copy of the SAME text after delete MUST be captured.
        wallMs = 105_000L
        source.fireClipChanged("reusable-token", timestamp = 105_000L)
        assertEquals(listOf("reusable-token"), view.recent)
        assertEquals(listOf("reusable-token"), notified)
        assertEquals("reusable-token", coordinator.pendingCapsuleText())

        // OEM timestamp == 0L: delete suppresses focus-sync resurrection, but live re-copy succeeds.
        source.current = SystemClipboardSource.Clip("reusable-token", timestamp = 0L)
        coordinator.deleteItem(ClipboardTab.RECENT, "reusable-token")
        assertEquals(emptyList<String>(), view.recent)
        coordinator.syncFromSystem(fromListener = false)
        assertEquals(emptyList<String>(), view.recent)

        source.fireClipChanged("reusable-token", timestamp = 0L)
        assertEquals(listOf("reusable-token"), view.recent)
        assertEquals(2, notified.size)
        coordinator.close()
    }

    @Test
    fun preHydrationListenerDefersUntilHydrationRespectsIgnoredMarkerAndCapturesNewCopy() {
        val file1 = File(tempFolder.root, "prehydrate-ignored.tsv")
        val ignoredFile1 = File(tempFolder.root, "prehydrate-ignored.tsv.ignored")
        IgnoredClipMarker.write(
            ignoredFile1,
            IgnoredClipMarker.forClip("dismissed-clip", clipTimestamp = 99_000L, clearedAtWallMs = 99_500L),
        )
        val source1 = FakeClipboardSource()
        val view1 = FakeViewGateway().apply { isClipboardPageActive = true }
        val scheduler1 = ImmediateScheduler().apply { defer = true }
        val notified1 = mutableListOf<String>()
        val coordinator1 = createCoordinator(
            file = file1,
            source = source1,
            scheduler = scheduler1,
            view = view1,
            onNewClip = { notified1 += it },
        ).apply { attach() }

        // Listener rebroadcast before hydration drains must wait for ignored.tsv and stay suppressed.
        source1.fireClipChanged("dismissed-clip", timestamp = 99_000L)
        assertEquals(emptyList<String>(), notified1)
        scheduler1.defer = false
        scheduler1.drain()
        assertEquals(emptyList<String>(), view1.recent)
        assertEquals(emptyList<String>(), notified1)
        coordinator1.close()

        // A genuinely new clip arriving via listener before hydration drains must be captured and clear old marker.
        val file2 = File(tempFolder.root, "prehydrate-fresh.tsv")
        val ignoredFile2 = File(tempFolder.root, "prehydrate-fresh.tsv.ignored")
        IgnoredClipMarker.write(
            ignoredFile2,
            IgnoredClipMarker.forClip("old-dismissed", clipTimestamp = 98_000L, clearedAtWallMs = 98_500L),
        )
        val source2 = FakeClipboardSource()
        val view2 = FakeViewGateway().apply { isClipboardPageActive = true }
        val scheduler2 = ImmediateScheduler().apply { defer = true }
        val notified2 = mutableListOf<String>()
        val coordinator2 = createCoordinator(
            file = file2,
            source = source2,
            scheduler = scheduler2,
            view = view2,
            onNewClip = { notified2 += it },
        ).apply { attach() }

        source2.fireClipChanged("fresh-boot-clip", timestamp = 100_000L)
        assertEquals(emptyList<String>(), notified2)
        scheduler2.defer = false
        scheduler2.drain()

        assertEquals(listOf("fresh-boot-clip"), view2.recent)
        assertEquals(listOf("fresh-boot-clip"), notified2)
        assertFalse("new clip must clear stale ignored marker on disk", ignoredFile2.exists())
        coordinator2.close()
    }
}
