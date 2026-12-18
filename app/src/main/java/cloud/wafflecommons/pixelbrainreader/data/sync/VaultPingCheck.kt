package cloud.wafflecommons.pixelbrainreader.data.sync

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.work.DeskHandoffFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The vault pings' look (15.0's VP; settled decisions 6 and 18 as amended on 2026-12-18): asks GitHub
 * for the branch's head, fetches only when it moved and no sync holds the lock, then tells from git
 * alone what the desktop left (the sync digest's three events between this clone's last pull and
 * GitHub) and keeps ONE notice listing it. It never pulls, rebases or touches the vault's files, Room or
 * the board, on any device; the owner's tap on the notice runs the sync, and any pull clears it.
 */
@Singleton
class VaultPingCheck @Inject constructor(
    private val jGitProvider: JGitProvider,
    private val coordinator: GitSyncCoordinator,
    private val preferences: UserPreferencesRepository,
    private val store: VaultPingStore,
    private val modes: ModesRepository,
    private val notifier: VaultPingNotifier
) {
    enum class Outcome { OFF, NO_CLONE, UNREACHABLE, BUSY, UNCHANGED, CHECKED }

    /** One look at a time: the 15-minute job and a pull's [afterPull]. Never the git coordinator's lock. */
    private val lock = Mutex()

    /** The 15-minute look. */
    suspend fun look(now: Long = System.currentTimeMillis()): Outcome = lock.withLock {
        if (!preferences.vaultPings.first()) {
            notifier.cancel()
            return@withLock Outcome.OFF
        }
        val remote = try {
            jGitProvider.remoteHead()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "GitHub unreachable: ${e.javaClass.simpleName}")
            store.update { it.copy(lastLookAt = now, lastLookFailed = true) }
            return@withLock Outcome.UNREACHABLE
        } ?: return@withLock Outcome.NO_CLONE
        val tracked = jGitProvider.trackedHead()
        var fetchedSince: String? = null
        if (remote != tracked) {
            // A sync under way pulls it anyway: no second fetch beside it.
            if (!coordinator.mutex.tryLock()) {
                store.update { it.copy(lastLookAt = now, lastLookFailed = false) }
                return@withLock Outcome.BUSY
            }
            val fetched = try {
                jGitProvider.fetchOnly()
            } finally {
                coordinator.mutex.unlock()
            }
            if (fetched.isFailure) {
                Log.i(TAG, "Fetch failed: ${fetched.exceptionOrNull()?.javaClass?.simpleName}")
                store.update { it.copy(lastLookAt = now, lastLookFailed = true) }
                return@withLock Outcome.UNREACHABLE
            }
            fetchedSince = tracked
        }
        store.update { it.copy(lastLookAt = now, lastLookFailed = false) }
        evaluate(now, fetchedSince)
    }

    /**
     * After any pull (the sync digest calls it): what the notice announced is here now. Runs inside
     * the sync, so it never takes the git coordinator's lock (it isn't reentrant).
     */
    suspend fun afterPull(now: Long = System.currentTimeMillis()) {
        lock.withLock {
            if (!preferences.vaultPings.first()) return@withLock
            evaluate(now, fetchedSince = null)
        }
    }

    /** Settings' switch turned off: the notice goes at once. */
    fun clearNotice() = notifier.cancel()

    private suspend fun evaluate(now: Long, fetchedSince: String?): Outcome {
        val head = jGitProvider.headId() ?: return Outcome.NO_CLONE
        val tracked = jGitProvider.trackedHead() ?: return Outcome.NO_CLONE
        val signature = "$head|$tracked"
        val state = store.read()
        if (signature == state.signature) return Outcome.UNCHANGED
        // Unreadable: the signature isn't kept, so the next look reads again.
        val items = waitingItems(head, tracked) ?: return Outcome.UNCHANGED
        val keys = items.map { it.key }.toSet()
        val fresh = VaultPings.fresh(items, state.announced)
        val visibility = modes.currentVisibility()
        val notice = VaultPings.notice(items) { root -> visibility.screenShareSafe && !visibility.isVisible(root) }
        when {
            notice == null -> notifier.cancel()
            fresh.isNotEmpty() -> notifier.post(notice)
            // Something it listed is gone: updated only while it still shows, never brought back.
            keys != state.announced -> notifier.refresh(notice)
        }
        val delay = if (fresh.isNotEmpty() && fetchedSince != null) {
            jGitProvider.earliestCommitTime(fetchedSince, tracked)?.let { (now - it) / MINUTE_MS }
        } else {
            null
        }
        store.update { current ->
            current.copy(
                announced = keys,
                signature = signature,
                delays = if (delay != null) VaultPings.withDelay(current.delays, delay) else current.delays
            )
        }
        return Outcome.CHECKED
    }

    /** What GitHub holds that this clone doesn't, as the digest would tell it; null when git can't say. */
    private suspend fun waitingItems(head: String, tracked: String): List<PingItem>? {
        if (head == tracked) return emptyList()
        val base = jGitProvider.mergeBase(head, tracked) ?: return null
        if (base == tracked) return emptyList()
        val changes = jGitProvider.changesBetween(base, tracked)
        val news = readProjectNews(jGitProvider, changes, base, tracked) { root ->
            jGitProvider.getFileContentAtCommit("$root/${DeskHandoffFormat.FILE_NAME}", tracked) != null
        }
        return VaultPings.items(news)
    }

    private companion object {
        const val TAG = "VaultPingCheck"
        const val MINUTE_MS = 60_000L
    }
}
