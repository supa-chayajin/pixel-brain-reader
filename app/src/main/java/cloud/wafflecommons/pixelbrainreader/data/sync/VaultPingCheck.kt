package cloud.wafflecommons.pixelbrainreader.data.sync

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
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

    /**
     * One look at a time: the 15-minute job, a pull's [afterPull] and a rebuild ([followVisibility]).
     * Never held over the network's slow part, and never the git coordinator's lock.
     */
    private val lock = Mutex()

    /** The 15-minute look. GitHub is asked before the lock: a pull's [afterPull] never waits on it. */
    suspend fun look(now: Long = System.currentTimeMillis()): Outcome {
        if (!preferences.vaultPings.first()) {
            switchedOff()
            return Outcome.OFF
        }
        val remote = try {
            jGitProvider.remoteHead()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.i(TAG, "GitHub unreachable: ${e.javaClass.simpleName}")
            lock.withLock { store.update { it.copy(lastLookAt = now, lastLookFailed = true) } }
            return Outcome.UNREACHABLE
        }
        return lock.withLock {
            if (remote == null) {
                // No clone or no token (logged out): nothing waits, and the next login starts over.
                forget()
                return@withLock Outcome.NO_CLONE
            }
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
    }

    /**
     * After any pull (the sync digest calls it) or a read-only device's reset to GitHub: what the notice
     * announced is here now. Runs inside the sync, so it never takes the git coordinator's lock (it
     * isn't reentrant).
     */
    suspend fun afterPull(now: Long = System.currentTimeMillis()) {
        lock.withLock {
            if (!preferences.vaultPings.first()) return@withLock
            evaluate(now, fetchedSince = null)
        }
    }

    /**
     * For the app's life: while the notice shows, it is rebuilt each time what may show changes (the
     * mode, screen-share safe), so a work project's lines leave it as the owner turns screen-share safe
     * on. The policy itself is read from disk, as every look reads it.
     */
    suspend fun followVisibility() {
        modes.visibility.collect {
            if (!notifier.showing()) return@collect
            try {
                lock.withLock {
                    if (preferences.vaultPings.first()) evaluate(System.currentTimeMillis(), fetchedSince = null, rebuild = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Notice not rebuilt: ${e.javaClass.simpleName}")
            }
        }
    }

    /**
     * Settings' switch turned off: the notice goes at once, and what it announced is forgotten, so
     * turning it back on announces what still waits.
     */
    suspend fun switchedOff() = lock.withLock { forget() }

    /**
     * A fresh clone ([cloud.wafflecommons.pixelbrainreader.data.device.LocalCopyReset]): nothing the old
     * copy's looks announced, read or measured is kept, so the new vault's first look starts over.
     */
    suspend fun afterCopyReset() = lock.withLock {
        notifier.cancel()
        store.update { PingState() }
    }

    /** Under [lock]: no notice, nothing announced, nothing read. */
    private suspend fun forget() {
        notifier.cancel()
        store.update { it.copy(announced = emptySet(), signature = "") }
    }

    /**
     * Under [lock]: tells what waits and keeps the notice in step. Posted for an item no notice showed
     * yet, updated while it shows when an item went or [rebuild] asks (what may show changed), cancelled
     * when nothing waits.
     */
    private suspend fun evaluate(now: Long, fetchedSince: String?, rebuild: Boolean = false): Outcome {
        val head = jGitProvider.headId() ?: return Outcome.NO_CLONE
        val tracked = jGitProvider.trackedHead() ?: return Outcome.NO_CLONE
        val signature = "$head|$tracked"
        val state = store.read()
        if (signature == state.signature && !rebuild) return Outcome.UNCHANGED
        val items = try {
            waitingItems(head, tracked)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Git couldn't say: nothing changes, and the signature isn't kept, so the next look reads again.
            Log.i(TAG, "What waits couldn't be read: ${e.javaClass.simpleName}")
            return Outcome.UNCHANGED
        }
        val keys = items.map { it.key }.toSet()
        val fresh = VaultPings.fresh(items, state.announced)
        val visibility = modes.currentVisibility()
        val notice = VaultPings.notice(items, VaultPings.name(VaultWriteGate.readOnly)) { root ->
            visibility.screenShareSafe && !visibility.isVisible(root)
        }
        // An item counts as announced only once Android could show it.
        var announced = keys
        when {
            notice == null -> notifier.cancel()
            fresh.isNotEmpty() -> if (!notifier.post(notice)) announced = keys intersect state.announced
            // Something it listed went, or what may show changed: updated only while it still shows.
            rebuild || keys != state.announced -> notifier.refresh(notice)
        }
        val delay = if (fresh.isNotEmpty() && announced == keys && fetchedSince != null) {
            jGitProvider.newestCommitTime(fetchedSince, tracked)?.let { (now - it) / MINUTE_MS }
        } else {
            null
        }
        store.update { current ->
            current.copy(
                announced = announced,
                signature = signature,
                delays = if (delay != null) VaultPings.withDelay(current.delays, delay) else current.delays
            )
        }
        return Outcome.CHECKED
    }

    /**
     * What GitHub holds that this clone doesn't, as the digest would tell it. Throws when git can't
     * say (strict reads: an unread diff or text never reads as "nothing new" or "all new").
     */
    private suspend fun waitingItems(head: String, tracked: String): List<PingItem> {
        if (head == tracked) return emptyList()
        // Two histories with nothing in common (GitHub's rewritten): nothing can be told new.
        val base = jGitProvider.mergeBase(head, tracked) ?: return emptyList()
        if (base == tracked) return emptyList()
        val changes = jGitProvider.changesBetween(base, tracked, strict = true)
        val news = readProjectNews(jGitProvider, changes, base, tracked, strict = true) { root ->
            jGitProvider.getFileContentAtCommit("$root/${DeskHandoffFormat.FILE_NAME}", tracked, strict = true) != null
        }
        return VaultPings.items(news)
    }

    private companion object {
        const val TAG = "VaultPingCheck"
        const val MINUTE_MS = 60_000L
    }
}
