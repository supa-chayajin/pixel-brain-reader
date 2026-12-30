package cloud.wafflecommons.pixelbrainreader.data.games

import android.graphics.Bitmap
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.data.daily.Shutdown
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GameNotificationPicture
import cloud.wafflecommons.pixelbrainreader.data.games.pictures.GamePictureSource
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeResolver
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.wear.SessionPrompts
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchCopies
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import cloud.wafflecommons.pixelbrainreader.data.vault.MovedPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import kotlin.math.abs
import javax.inject.Singleton

/** When a game night guards a session (D7, D13), pure. */
object GameNight {

    /** In Perso, outside work hours: never in Off (custody evenings), never in Work or work hours. */
    fun guards(mode: ContextMode, inWorkHours: Boolean): Boolean = mode == ContextMode.PERSONAL && !inWorkHours

    /**
     * The day whose shutdown banner a game night started at [moment] keeps away (13.4): that day's,
     * once its banner has begun ([Shutdown.startOf]); null after midnight or before work, when the
     * day's banner is still hours away. D7 and D13 meant the evening's banner, hidden until morning,
     * never the next evening's.
     */
    fun dayToHide(config: ModesConfig, moment: LocalDateTime): LocalDate? =
        moment.toLocalDate().takeIf { !moment.isBefore(Shutdown.startOf(config, it)) }

    /** The shutdown banner stays away the rest of a day a game night started on. */
    fun hidesShutdown(gameNightDay: String?, today: LocalDate): Boolean = gameNightDay == today.toString()
}

/** What starting a session did about the game night. */
enum class GameNightOutcome {
    /** Not a Perso evening: no guard. */
    NONE,
    /** The "Game night" mode is on. */
    ON,
    /** It would be on, but the owner hasn't granted Do Not Disturb access yet. */
    NEEDS_ACCESS
}

/**
 * The manual game session (RFC-009 §4.3, D3): one at a time, kept on the phone, shown as a Live
 * Update; its stop writes a `manual` session. Starting one on a Perso evening starts a game night
 * (§4.5). Nothing on a read-only device.
 *
 * 13.4 (the audit's critical finding): [start], [stop], [check], [keepPlaying] and [restore] take
 * one lock, so none of them interleaves with another (a Stop landing mid-check can't leave the
 * notification posted again), and each runs to its end whatever cancels its caller: a tile or a page
 * going away, or the check's own job being replaced. A stop saves the session before it clears
 * anything and keeps it running when the save fails, so a later Stop or check saves it under the
 * same id; the game night ends with every stop; and the check's own end never cancels the job it
 * runs in (its next look is appended to that job, never a replacement of it).
 */
@Singleton
class GameSessionController @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val games: GamesRepository,
    private val platform: GamePlatform,
    private val modesRepository: ModesRepository,
    private val dashboardRepository: DailyDashboardRepository,
    private val pictureSource: GamePictureSource,
    private val notificationPicture: GameNotificationPicture,
    private val watchCopies: WatchCopies
) {
    /**
     * Orders start, stop, check, Keep playing and restore (13.4). Not reentrant: under it only the
     * private helpers run, never one of those five.
     */
    private val lock = Mutex()

    val running: Flow<RunningGame?> = preferences.gameSession.map(RunningGame::decode)

    /** The running session, read as stored (it takes no lock). */
    suspend fun current(): RunningGame? = RunningGame.decode(preferences.gameSession.first())

    /**
     * Starts [page]. [startedMinutesAgo] backdates the start for a session started once already
     * playing (13.1: 10, 20 or 30 minutes, at most [MAX_EARLIER_MINUTES]). A running session is
     * stopped and kept first, ending where this one begins (13.4: the overlap never counts for both
     * games; one that began after that leaves no record). When that session can't be saved it keeps
     * running and nothing new starts: null, as on a read-only device. The game night follows the
     * moment of the tap; the notification goes out at once and gets the game's picture and its pinned
     * build after. 13.6 (GV5): a start at once that switched nothing keeps the tap, and its
     * notification offers "Started earlier" for [EarlierStart.WINDOW_MS] (the first look comes then).
     */
    suspend fun start(
        page: GamePage,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        startedMinutesAgo: Int = 0,
        /** A start that only stands while nothing runs (the widget's Start, which may be stale): never a switch. */
        onlyWhenIdle: Boolean = false,
        /** An exact start, never later than [now], instead of [startedMinutesAgo] (v14: the watch's tap). */
        exactStart: Long? = null
    ): GameNightOutcome? {
        if (VaultWriteGate.refuses()) return null
        return withContext(NonCancellable) {
            lock.withLock {
                if (onlyWhenIdle && current() != null) return@withLock null
                val earlier = startedMinutesAgo.coerceIn(0, MAX_EARLIER_MINUTES)
                val startAt = exactStart?.coerceAtMost(now) ?: (now - earlier * 60_000L)
                // A switch starts where the previous session ends: nothing to move back.
                val switched = current() != null
                if (switched && stopLocked(now, zone, endAt = startAt, fromCheck = false) == StopOutcome.Kept) {
                    return@withLock null
                }
                val session = RunningGame(startAt, page.path)
                val hasMap = page.maps.isNotEmpty()
                // The tap "Started earlier" counts from: the watch's own, else now for a start at once.
                val tap = when {
                    switched -> null
                    exactStart != null -> startAt
                    earlier == 0 -> now
                    else -> null
                }
                preferences.setGameSession(session.encode())
                preferences.setGameSessionTap(tap)
                val notice = RunningNotice(earlier = EarlierStart.actionsAt(session, tap, now), tapMillis = tap)
                postRunning(session, page.title, hasMap, notice = notice)
                val check = SessionCheck.first(session)
                preferences.setGameSessionCheck(check.encode())
                platform.scheduleCheck(EarlierStart.nextLook(check.nextAskAt, tap, now) - now)
                val outcome = gameNightLocked(now, zone)
                // The picture and the build never hold the notification back: they follow, once read.
                val icon = largeIconOf(page, session)
                val build = buildOf(page)
                if (icon != null || build != null) {
                    postRunning(session, page.title, hasMap, largeIcon = icon, notice = notice.copy(build = build))
                }
                platform.refreshWidgets()
                outcome
            }
        }
    }

    /**
     * Stops the running session and keeps it. It is recorded as ending at the earlier of [endAt] and
     * the time an unanswered "Still playing?" was due (13.4, E4: a Stop after the answer's deadline
     * ends at the deadline, not when someone notices), or now when neither applies; the game night
     * ends with it in every case. Saved before anything is cleared: a session that can't be saved
     * keeps running, its notification too, and a later Stop or check saves it under the same id.
     * The record; null when nothing ran, it lasted under a minute, or it was kept running.
     */
    suspend fun stop(
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        endAt: Long? = null
    ): GameSessionRecord? = withContext(NonCancellable) {
        lock.withLock { (stopLocked(now, zone, endAt, fromCheck = false) as? StopOutcome.Stopped)?.record }
    }

    /**
     * The running session's check (13.1, the check worker): asks "Still playing?" once it is due,
     * ends a session nobody answered for at the time the question was due, and otherwise waits.
     * Each look also puts the session's notification back (gone after a reboot or a swipe). 13.4:
     * the next look is appended to the job running this one, never a replacement of it, so the job
     * ends by returning; an end that can't be saved is tried again [RETRY_MS] later.
     */
    suspend fun check(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()) {
        if (VaultWriteGate.readOnly) return
        // 13.4 review: a job cancelled while it waited for the lock still runs its look but schedules
        // none: start, restore or Keep playing replaced it and set the next one (a stop left no
        // session), and a job the system stopped is run again by WorkManager.
        val job = currentCoroutineContext()[Job]
        withContext(NonCancellable) {
            lock.withLock { checkLocked(now, zone, superseded = { job?.isCancelled == true }) }
        }
    }

    /** "Keep playing" (13.1): the question goes away and comes back in an hour; with no session, it just goes. */
    suspend fun keepPlaying(now: Long = System.currentTimeMillis()) {
        withContext(NonCancellable) {
            lock.withLock {
                val session = current() ?: run {
                    cancelAsk()
                    return@withLock
                }
                val next = GameSessionGuard.keep(checkOf(session), now)
                preferences.setGameSessionCheck(next.encode())
                cancelAsk()
                platform.scheduleCheck(next.nextAskAt - now)
                platform.refreshWidgets()
            }
        }
    }

    /**
     * Puts a running session back when the app comes to the foreground (13.1): its notification
     * (gone after a reboot or a swipe) and its next check (a session started before 13.1 has none).
     * An unanswered question isn't posted again: the Games tab shows it. With no session (13.4),
     * whatever a stop left behind goes: the notifications, the check and the game night (each safe
     * to repeat, and the app owns that mode, which nobody can turn on by hand).
     */
    suspend fun restore(now: Long = System.currentTimeMillis()) {
        if (VaultWriteGate.readOnly) return
        withContext(NonCancellable) {
            lock.withLock {
                val session = current() ?: run {
                    platform.cancelRunning()
                    cancelAsk()
                    preferences.setGameSessionCheck(null)
                    preferences.setGameSessionTap(null)
                    platform.endGameNight(preferences.gameNightRule.first())
                    return@withLock
                }
                val check = checkOf(session)
                val tap = tapOf()
                val shown = shownFor(session)
                postRunning(session, shown.title, shown.hasMap, shown.icon, shown.notice(session, tap, now))
                preferences.setGameSessionCheck(check.encode())
                val at = check.askedAt?.plus(GameSessionGuard.ANSWER_MS) ?: check.nextAskAt
                platform.scheduleCheck(EarlierStart.nextLook(at, tap, now) - now)
            }
        }
    }

    /** The running session's check, for the Games tab's "Still playing?" line. */
    val runningCheck: Flow<SessionCheck?> = preferences.gameSessionCheck.map(SessionCheck::decode)

    // --- "Started earlier" (13.6, GV5) ---------------------------------------------------------

    /**
     * The notification's "Started earlier": its actions swapped for the three choices while the
     * window is open; past it, the notification goes back without them. With no session, the
     * running notification goes.
     */
    suspend fun showEarlierChoices(now: Long = System.currentTimeMillis()) {
        if (VaultWriteGate.readOnly) return
        withContext(NonCancellable) {
            lock.withLock {
                val session = current() ?: run {
                    platform.cancelRunning()
                    return@withLock
                }
                val tap = tapOf()
                val shown = shownFor(session)
                val earlier = if (EarlierStart.offered(session, tap, now)) EarlierActions.CHOICES else EarlierActions.NONE
                postRunning(session, shown.title, shown.hasMap, shown.icon, RunningNotice(shown.build, earlier, tap))
            }
        }
    }

    /**
     * A choice: the session started [minutes] before the tap, never before the end of the play
     * recorded before the tap (any game, any source, the tap's day and the day before), so it never
     * overlaps it; a later choice replaces an earlier one. The question is set again from the new
     * start, the notification goes back to the offer, and the next look comes at the window's end or
     * at the question; the game night stays as the tap decided it. False, with the notification posted
     * back as it applies: a read-only device, a choice not offered, no session, outside the window, or
     * a move under a minute.
     */
    suspend fun startedEarlier(
        minutes: Int,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (VaultWriteGate.refuses()) return false
        return withContext(NonCancellable) {
            lock.withLock {
                val session = current() ?: run {
                    platform.cancelRunning()
                    return@withLock false
                }
                val tap = tapOf()
                val moved = if (tap != null && minutes in EarlierStart.CHOICES && EarlierStart.offered(session, tap, now)) {
                    val tapDay = Instant.ofEpochMilli(tap).atZone(zone).toLocalDate()
                    val floor = EarlierStart.floor(games.sessionsBetween(tapDay.minusDays(1), tapDay), tap, zone)
                    val start = EarlierStart.newStart(tap, minutes, floor)
                    session.copy(startMillis = start).takeIf { abs(start - session.startMillis) >= 60_000L }
                } else {
                    null
                }
                val shown = shownFor(moved ?: session)
                if (moved == null) {
                    postRunning(session, shown.title, shown.hasMap, shown.icon, shown.notice(session, tap, now))
                    return@withLock false
                }
                preferences.setGameSession(moved.encode())
                val check = SessionCheck.first(moved)
                preferences.setGameSessionCheck(check.encode())
                postRunning(moved, shown.title, shown.hasMap, shown.icon, shown.notice(moved, tap, now))
                platform.scheduleCheck(EarlierStart.nextLook(check.nextAskAt, tap, now) - now)
                platform.refreshWidgets()
                true
            }
        }
    }

    // --- Sessions fixed by hand (13.1, the owner's interview of 2026-11-16) ------------------

    /** A session the owner forgot to start; null when it couldn't be saved. */
    suspend fun addPastSession(
        page: GamePage,
        date: LocalDate,
        start: java.time.LocalTime,
        minutes: Int,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): GameSessionRecord? {
        if (VaultWriteGate.refuses()) return null
        val record = ManualSessions.record(page.path, date, start, minutes, zone) ?: return null
        games.addSessions(listOf(record)) ?: return null
        refreshDay(date, Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        return record
    }

    /** [old] with a new start and length (same day); null when it couldn't be saved. */
    suspend fun editSession(
        old: GameSessionRecord,
        start: java.time.LocalTime,
        minutes: Int,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): GameSessionRecord? {
        if (VaultWriteGate.refuses()) return null
        if (old.source != GameSessionRecord.SOURCE_MANUAL) return null
        val next = ManualSessions.edited(old, start, minutes, zone) ?: return null
        if (!games.replaceSession(old, next)) return null
        refreshDay(LocalDate.parse(next.date), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        return next
    }

    /** Removes [record]; true when it was there. */
    suspend fun deleteSession(
        record: GameSessionRecord,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (VaultWriteGate.refuses()) return false
        val day = runCatching { LocalDate.parse(record.date) }.getOrNull() ?: return false
        if (!games.removeSession(record.id, day)) return false
        refreshDay(day, Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        return true
    }

    /**
     * The notes of [days] follow their sessions again (13.4: the Games tab, once typed sessions of a
     * page that's gone are linked to another), each the way a stop refreshes its day. Runs to its end
     * once asked, whatever cancels the caller. [replacingKeys] (13.4 review): a gone page's key whose
     * sessions were just linked to another page; its old lines go as the new page's come in.
     */
    suspend fun refreshDays(
        days: Set<LocalDate>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        replacingKeys: Set<String> = emptySet()
    ) {
        if (days.isEmpty() || VaultWriteGate.readOnly) return
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        withContext(NonCancellable) { days.sorted().forEach { refreshDay(it, today, replacingKeys) } }
    }

    /** A moved game page (15.0's MV, R36): the session running on it follows, under the lock. */
    suspend fun followMove(from: String, to: String) {
        if (VaultWriteGate.readOnly) return
        lock.withLock {
            val running = RunningGame.decode(preferences.gameSession.first()) ?: return@withLock
            val page = MovedPaths.follow(running.page, from, to)
            if (page != running.page) preferences.setGameSession(running.copy(page = page).encode())
        }
    }

    // --- Under the lock (13.4) ---------------------------------------------------------------

    /**
     * What a stop did: [Stopped] with the record it saved (none under a minute or on a read-only
     * device), [NotRunning], or [Kept] running because its record couldn't be saved.
     */
    private sealed interface StopOutcome {
        data class Stopped(val record: GameSessionRecord?) : StopOutcome
        data object NotRunning : StopOutcome
        data object Kept : StopOutcome
    }

    /**
     * The stop itself, under the lock (13.4, the audit's check-worker-cancels-own-stop): the record
     * is saved first; only then are the session, its check and its notifications cleared, and the
     * check's job cancelled unless the check runs this ([fromCheck]: a job never cancels itself).
     * The game night ends in every case, the save refused included.
     */
    private suspend fun stopLocked(now: Long, zone: ZoneId, endAt: Long?, fromCheck: Boolean): StopOutcome {
        val rule = preferences.gameNightRule.first()
        try {
            val session = current() ?: run {
                clearLocked(fromCheck)
                return StopOutcome.NotRunning
            }
            if (VaultWriteGate.readOnly) {
                clearLocked(fromCheck)
                return StopOutcome.Stopped(null)
            }
            // E4: an unanswered question ends the session when it was due, whoever stops it.
            val due = (GameSessionGuard.step(checkOf(session), now) as? GameSessionGuard.Step.End)?.at
            val end = listOfNotNull(endAt, due).minOrNull() ?: now
            val record = session.record(minOf(end, now), zone)
            if (record != null && games.addSessions(listOf(record)) == null) return StopOutcome.Kept
            clearLocked(fromCheck)
            if (record != null) refreshDay(LocalDate.parse(record.date), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
            return StopOutcome.Stopped(record)
        } finally {
            platform.endGameNight(rule)
        }
    }

    /** The running session's Live Update, off the wrist while the watch shows the session itself (14.1, WO7). */
    private suspend fun postRunning(
        session: RunningGame,
        title: String,
        hasMap: Boolean,
        largeIcon: Bitmap? = null,
        notice: RunningNotice = RunningNotice.NONE
    ) = platform.postRunning(session, title, hasMap, largeIcon, notice, localOnly = watchCopies.watchPosts())

    /** "Still playing?" goes, from the phone and the watch (14.1, WO7). */
    private suspend fun cancelAsk() {
        platform.cancelAsk()
        watchCopies.withdrawKind(WatchPromptKinds.STILL_PLAYING)
    }

    /** No session any more: its prefs and notifications go, and its check's job unless [fromCheck]. */
    private suspend fun clearLocked(fromCheck: Boolean) {
        preferences.setGameSession(null)
        preferences.setGameSessionCheck(null)
        preferences.setGameSessionTap(null)
        platform.cancelRunning()
        cancelAsk()
        if (!fromCheck) platform.cancelCheck()
        platform.refreshWidgets()
    }

    private suspend fun checkLocked(now: Long, zone: ZoneId, superseded: () -> Boolean) {
        fun next(delayMs: Long) {
            if (!superseded()) platform.scheduleCheck(delayMs, fromCheck = true)
        }
        val session = current() ?: run {
            // A stop that went before: nothing of the session stays on screen (the ghost notification).
            preferences.setGameSessionCheck(null)
            cancelAsk()
            platform.cancelRunning()
            return
        }
        val check = checkOf(session)
        val tap = tapOf()
        when (val step = GameSessionGuard.step(check, now)) {
            is GameSessionGuard.Step.Wait -> {
                // 13.6 (GV5): the window's end is a look too, and takes "Started earlier" away.
                val shown = shownFor(session)
                postRunning(session, shown.title, shown.hasMap, shown.icon, shown.notice(session, tap, now))
                preferences.setGameSessionCheck(check.encode())
                next(EarlierStart.nextLook(step.at, tap, now) - now)
            }
            is GameSessionGuard.Step.Ask -> {
                val shown = shownFor(session)
                postRunning(session, shown.title, shown.hasMap, shown.icon, shown.notice(session, tap, now))
                if (!stillPlayingShows()) {
                    // 13.6 (WM3): hidden in this mode, the question isn't asked and the session runs on.
                    val later = GameSessionGuard.unasked(check, now)
                    preferences.setGameSessionCheck(later.encode())
                    next(EarlierStart.nextLook(later.nextAskAt, tap, now) - now)
                    return
                }
                preferences.setGameSessionCheck(check.copy(askedAt = now).encode())
                // 14.1 (WO7, Q56): the watch asks too, with Keep playing and Stop; the phone's then stays off the wrist.
                val copy = watchCopies.offer(
                    SessionPrompts.stillPlaying(shown.title, session.startMillis, check.nextAskAt, step.answerBy, now, zone)
                )
                platform.postAsk(shown.title, session.startMillis, endsAt = check.nextAskAt, answerBy = step.answerBy, largeIcon = shown.icon, copy = copy)
                next(step.answerBy - now)
                platform.refreshWidgets()
            }
            is GameSessionGuard.Step.End -> {
                val outcome = try {
                    stopLocked(now, zone, endAt = step.at, fromCheck = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Tried again later, as a refused save is; the worker logs the failure.
                    next(RETRY_MS)
                    throw e
                }
                if (outcome == StopOutcome.Kept) next(RETRY_MS)
            }
        }
    }

    /**
     * Whether the current mode, read from disk, shows "Still playing?" (13.6, WM3: Settings ›
     * Reminders, every mode by default). A failure reads as shown: the guard works as before.
     */
    private suspend fun stillPlayingShows(): Boolean = try {
        preferences.notificationShows(NotificationModes.STILL_PLAYING, modesRepository.modeAtPostTime())
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        true
    }

    /**
     * The game night of a session started at [now]: on in Perso outside work hours, with the day
     * whose shutdown banner it keeps away ([GameNight.dayToHide]).
     */
    private suspend fun gameNightLocked(now: Long, zone: ZoneId): GameNightOutcome {
        val moment = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
        val config = modesRepository.currentConfig()
        if (!GameNight.guards(modesRepository.currentVisibility().mode, ModeResolver.inWorkHours(config, moment))) return GameNightOutcome.NONE
        GameNight.dayToHide(config, moment)?.let { preferences.setGameNightDay(it) }
        if (!platform.canGuard()) return GameNightOutcome.NEEDS_ACCESS
        val rule = platform.startGameNight(preferences.gameNightRule.first())
        preferences.setGameNightRule(rule)
        return if (rule != null) GameNightOutcome.ON else GameNightOutcome.NEEDS_ACCESS
    }

    /**
     * What the session's notifications show: its page's title (the file name once the page is gone),
     * its maps, its picture, and its pinned build's label (13.6, GV1).
     */
    private class Shown(val title: String, val hasMap: Boolean, val icon: Bitmap?, val build: String?) {
        /** The running notification's notice at [now]: the build, and "Started earlier" while the window is open. */
        fun notice(session: RunningGame, tap: Long?, now: Long) = RunningNotice(build, EarlierStart.actionsAt(session, tap, now), tap)
    }

    private suspend fun shownFor(session: RunningGame): Shown {
        val page = games.page(session.page)
        return Shown(page?.title ?: fallbackTitle(session), page?.maps?.isNotEmpty() == true, largeIconOf(page, session), buildOf(page))
    }

    /** The pinned build's label (13.6, GV1); null without one, or on any failure (it is a hint). */
    private suspend fun buildOf(page: GamePage?): String? = try {
        page?.let { games.pinnedBuild(it) }?.label?.takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** The running session's at-once start (13.6, GV5); null for a backdated or switched start. */
    private suspend fun tapOf(): Long? = preferences.gameSessionTap.first()

    /**
     * The session notification's large icon (13.4, P1): the page's picture, or the initials of the
     * file name once the page is gone; null on any failure (a picture is decoration).
     */
    private suspend fun largeIconOf(page: GamePage?, session: RunningGame): Bitmap? = try {
        val art = page?.let { pictureSource.artFor(it) } ?: GameArtRules.initialsOnly(fallbackTitle(session))
        notificationPicture.largeIcon(art)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * The day's Timeline line follows its sessions: today's note is burned (made if the day has no
     * board yet); an earlier day within a week gets its marked lines edited (D11), never a re-burn;
     * older days keep their sessions in the data file only. A note that can't follow is left for its
     * next burn (13.4): the session is already saved, and the stop doesn't fail for it.
     */
    private suspend fun refreshDay(day: LocalDate, today: LocalDate, replacingKeys: Set<String> = emptySet()) {
        try {
            if (day.isBefore(today)) {
                games.applyPastDay(day, today, replacingKeys)
            } else if (day == today) {
                dashboardRepository.ensureDay(day)
                dashboardRepository.burnToDisk(day)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The type and frames only: a message can hold a note's path.
            Log.w(TAG, "A game day's note couldn't follow its sessions: " + AppScopeErrors.describe(e))
        }
    }

    private suspend fun checkOf(session: RunningGame): SessionCheck =
        SessionCheck.decode(preferences.gameSessionCheck.first())?.takeIf { it.sessionStart == session.startMillis }
            ?: SessionCheck.first(session)

    private fun fallbackTitle(session: RunningGame): String =
        session.page.substringAfterLast('/').removeSuffix(".md").replace('_', ' ')

    /**
     * The game played last (RFC-009 §4.3: the session picker's default and the tile's game): the
     * latest of the sessions kept here and the platforms' last-played times (PSN's, Xbox's since 13.3,
     * Steam's since 15.1), else the first game being played; the choice is [LastPlayed]'s (13.4).
     */
    suspend fun defaultPage(zone: ZoneId = ZoneId.systemDefault()): GamePage? {
        val pages = games.pages()
        if (pages.isEmpty()) return null
        val links = games.links()
        val today = LocalDate.now(zone)
        return LastPlayed.page(
            pages = pages,
            links = links,
            sessions = games.sessionsBetween(today.minusDays(60), today),
            psn = games.snapshot(),
            xbox = games.xboxSnapshot(),
            zone = zone,
            steam = games.steamSnapshot(),
            resolve = games.resolver(pages, links)
        )
    }

    companion object {
        private const val TAG = "GameSession"

        /** "Started earlier" goes back at most an hour; longer is a past session. */
        const val MAX_EARLIER_MINUTES = 60

        /** An end the check couldn't save is tried again a quarter of an hour later (13.4). */
        const val RETRY_MS = 15 * 60_000L
    }
}
