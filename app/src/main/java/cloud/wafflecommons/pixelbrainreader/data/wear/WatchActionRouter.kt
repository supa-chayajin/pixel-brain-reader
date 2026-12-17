package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionGuard
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.data.daily.DayToggles
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusRepository
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeBlocks
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEntryIds
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.notifications.EveningCheckIn
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the watch's actions on the phone (v14, WO2; RFC-010 §4: the phone is the hub), through the
 * repositories and controllers the widgets and tiles use: [DayToggles] (the Habits and Today
 * widgets'), the Mood widget's quick check-in, the Mode tile's cycle, Focus and the game session.
 *
 * One action at a time, in the order they arrive (the watch sends its queue in order, W10). Each is
 * applied once: an id already applied answers [AckStatus.DUPLICATE] ([WatchBridgeStore]); a read-only
 * phone applies nothing (settled decision #18). A moment is the tap's ([WatchAction.at], never later
 * than the phone's clock), read in the phone's zone. A check-in's ledger line keeps the check-in it
 * wrote, which its details ([WatchAction.MoodDetails], the owner's Q33) complete.
 */
@Singleton
class WatchActionRouter @Inject constructor(
    private val store: WatchBridgeStore,
    private val toggles: DayToggles,
    private val moods: MoodRepository,
    private val gamification: GamificationPreferences,
    private val grantXp: GrantXpUseCase,
    private val modes: ModesRepository,
    private val focus: FocusRepository,
    private val games: GameSessionController,
    private val gamesRepository: GamesRepository,
    private val copies: WatchCopies,
    private val checkIn: EveningCheckIn
) {
    private val lock = Mutex()

    /** What became of [action]; never throws but for cancellation. */
    suspend fun handle(
        action: WatchAction,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): AckStatus = lock.withLock {
        try {
            when {
                !WatchActions.isWellFormed(action) -> AckStatus.REJECTED
                // Never refuses(): its toast says so on the phone, and the answer says so on the watch.
                VaultWriteGate.readOnly -> AckStatus.READ_ONLY
                // Older than the ledger keeps an id (a watch clock far behind, a resend past it): never applied.
                action.at < now - AppliedIds.MAX_AGE_MS -> AckStatus.REJECTED
                store.isApplied(action.id) -> AckStatus.DUPLICATE
                else -> apply(action, now, zone).let { outcome ->
                    when {
                        outcome.status != AckStatus.APPLIED -> outcome.status
                        remember(action.id, now, outcome.ref) -> AckStatus.APPLIED
                        // Not kept, and another action will name it (a check-in's details, a session's
                        // stop): failed, so its resend, which finds what it wrote, keeps it.
                        outcome.ref.isNotEmpty() -> AckStatus.FAILED
                        // Kept or not, applied: only an answer lost too would apply it twice.
                        else -> AckStatus.APPLIED
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "A watch action failed: ${e.javaClass.simpleName}")
            AckStatus.FAILED
        }
    }

    /**
     * What an action did, and what another action may name it by ([AppliedIds]): a check-in's
     * `yyyy-MM-dd/<its id>`, a session start's `start:<millis>`.
     */
    private data class Outcome(val status: AckStatus, val ref: String = "")

    private suspend fun apply(action: WatchAction, now: Long, zone: ZoneId): Outcome {
        val at = minOf(action.at, now)
        val moment = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), zone)
        return when (action) {
            is WatchAction.LogMood -> logMood(action, moment)
            is WatchAction.MoodDetails -> Outcome(moodDetails(action))
            is WatchAction.ToggleTask -> Outcome(
                // Today's board only: an earlier day's note is burned, and its rollover offers what stayed open.
                if (moment.toLocalDate() != LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone).toLocalDate()) {
                    AckStatus.REJECTED
                } else {
                    toggles.toggleTask(moment.toLocalDate(), action.taskId, action.done, knownOnly = true).status()
                }
            )
            is WatchAction.ToggleHabit -> Outcome(toggles.toggleHabit(moment.toLocalDate(), action.habitId, action.done, knownOnly = true).status())
            // The tap's day, as a tick: the number itself, so a resend writes the same.
            is WatchAction.SetHabitValue -> Outcome(toggles.setHabitValue(moment.toLocalDate(), action.habitId, action.value).status())
            is WatchAction.CycleMode -> Outcome(cycleMode(action, moment, LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)))
            is WatchAction.StartFocus -> startFocus(action.minutes, at, now)
            is WatchAction.StopFocus -> Outcome(stopFocus(action))
            is WatchAction.StartGame -> startGame(action.page, at, now, zone)
            is WatchAction.StopGame -> Outcome(stopGame(action, at, now, zone))
            is WatchAction.KeepPlaying -> Outcome(keepPlaying(action, now))
            is WatchAction.Prompt -> Outcome(answerPrompt(action, at, moment))
        }
    }

    /** As the Mood widget logs: the face as its label (as the sheet), a repeated tap written once, XP when written. */
    private suspend fun logMood(action: WatchAction.LogMood, moment: LocalDateTime): Outcome {
        val set = gamification.moodEmojiSetFlow.first()
        // ROOT: a persisted key, ASCII digits whatever the phone's language.
        val time = String.format(Locale.ROOT, "%02d:%02d", moment.hour, moment.minute)
        val entry = MoodEntry(
            time = time,
            score = action.score,
            label = set.forScore(action.score),
            activities = cleanTags(action.tags),
            note = null,
            // The Mood Meter's part as the watch picked it; the writer keeps what the rules allow (MM1).
            energy = action.energy,
            quadrant = action.quadrant,
            feelings = action.feelings
        )
        val checkIn = moods.addQuickCheckIn(moment.toLocalDate(), entry)
        if (checkIn.written) {
            try {
                grantXp.execute(XP_SOURCE_MOOD, XpActionType.MOOD_LOGGED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "XP not granted for a watch check-in: ${e.javaClass.simpleName}")
            }
        }
        // The check-in as its day file holds it (the one written, or the one a repeated tap found).
        val written = checkIn.entry.id
        val ref = if (MoodEntryIds.isValid(written)) "${moment.toLocalDate()}/$written" else ""
        return Outcome(AckStatus.APPLIED, ref)
    }

    /**
     * The rest of a check-in the watch logged (Q33), through the app's own fix ([MoodRepository.updateEntry]:
     * the Mood Meter's rules, its time, face and note kept): a part the watch left null, or named with a
     * key this version doesn't know, keeps the check-in's. Rejected when its check-in can't be named
     * here: one this ledger doesn't hold ([WatchAction]: the watch sends the details only once their
     * check-in was answered, so it was lost on one side, this ledger cleared or the watch's outbox set
     * aside, and failed would hold every tap queued behind it for the ledger's 14 days), one applied
     * without a check-in to name (a repeated tap on an entry without an id), one deleted on the phone
     * since.
     */
    private suspend fun moodDetails(action: WatchAction.MoodDetails): AckStatus {
        val ref = store.refOf(action.checkIn) ?: return AckStatus.REJECTED
        val date = try {
            LocalDate.parse(ref.substringBefore('/'))
        } catch (e: DateTimeParseException) {
            return AckStatus.REJECTED
        }
        val entryId = ref.substringAfter('/')
        val current = moods.getDailyMood(date).first()?.entries?.firstOrNull { it.id == entryId } ?: return AckStatus.REJECTED
        // Its face changed on the phone since: no longer the check-in the watch logged.
        if (action.score != null && current.score != action.score) return AckStatus.REJECTED
        val meter = MoodMeterChoice(
            energy = part(action.energy, current.energy, MoodEnergy::fromKey),
            quadrant = part(action.quadrant, current.quadrant, MoodQuadrant::fromKey),
            feelings = action.feelings ?: current.feelings
        )
        val tags = action.tags?.let(::cleanTags) ?: current.activities
        return when (moods.updateEntry(date, current, current.score, tags, current.note, meter)) {
            is MoodWrite.Done -> AckStatus.APPLIED
            MoodWrite.Changed -> AckStatus.REJECTED
            MoodWrite.ReadOnly -> AckStatus.READ_ONLY
            MoodWrite.Failed -> AckStatus.FAILED
        }
    }

    /** A part the watch left null keeps the check-in's; `""` clears it; a key this version doesn't know keeps it. */
    private fun <T> part(sent: String?, kept: String?, parse: (String?) -> T?): T? = when (sent) {
        null -> parse(kept)
        "" -> null
        else -> parse(sent) ?: parse(kept)
    }

    private fun cleanTags(tags: List<String>): List<String> = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * The Mode tile's cycle (W11), from the mode the watch showed when it says, else from the phone's,
     * chosen at the tap ([moment]): it ends when a choice made then would end, so one that arrives
     * after that changes nothing (a queued tap never overrides the schedule for hours).
     */
    private suspend fun cycleMode(action: WatchAction.CycleMode, moment: LocalDateTime, now: LocalDateTime): AckStatus {
        val from = WearModes.modeOf(action.from) ?: modes.currentVisibility().mode
        val next = WearModes.modeOf(WatchModeKeys.next(WearModes.keyOf(from))) ?: return AckStatus.REJECTED
        return if (modes.setManualModeChosenAt(next, moment, now)) AckStatus.APPLIED else AckStatus.REJECTED
    }

    /**
     * A session of [minutes] from [at], as Daily's Focus starts one: refused while Focus is hidden in
     * this mode (13.7, OH), while a session runs, or when it would already be over.
     */
    private suspend fun startFocus(minutes: Int, at: Long, now: Long): Outcome {
        var running = focus.current()
        // 14.1 review: a session over by time, whose last step hasn't run yet, ends first as that step
        // would (its XP and "Focus done"); the watch shows Start as soon as the end has passed.
        if (running != null && running.isOver(at) && !(running.startMillis == at && running.minutes == minutes)) {
            focus.step(now)
            running = focus.current()
        }
        // Its own session, sent again (the answer, or the ledger's line, lost): applied as the first time.
        if (running != null && running.startMillis == at && running.minutes == minutes) {
            return Outcome(AckStatus.APPLIED, startRef(at))
        }
        if (ModeBlocks.FOCUS in modes.currentVisibility().hiddenBlocks) return Outcome(AckStatus.REJECTED)
        if (running != null) return Outcome(AckStatus.REJECTED)
        if (at + minutes * MINUTE_MS <= now) return Outcome(AckStatus.REJECTED)
        val session = focus.start(minutes, at) ?: return Outcome(AckStatus.READ_ONLY)
        // Started in the past: the bar and its next step follow the phone's clock at once.
        if (now - at >= MINUTE_MS) focus.step(now)
        return Outcome(AckStatus.APPLIED, startRef(session.startMillis))
    }

    /** The session started at [startMillis] was asked "Still playing?" and its answer was overdue at [at]. */
    private suspend fun overdue(startMillis: Long, at: Long): Boolean {
        val check = games.runningCheck.firstOrNull() ?: return false
        val askedAt = check.askedAt ?: return false
        return check.sessionStart == startMillis && at >= askedAt + GameSessionGuard.ANSWER_MS
    }

    private suspend fun stopFocus(action: WatchAction.StopFocus): AckStatus {
        val named = named(action.startId, action.startedAt)
        named.unresolved?.let { return it }
        val running = focus.current()
        if (named.start != null && running?.startMillis != named.start) return AckStatus.REJECTED
        if (running != null) focus.stop()
        return AckStatus.APPLIED
    }

    /**
     * The game played last, as the Game tile and the Now playing widget start it: only while nothing
     * runs (never a switch), from the tap exactly, so a start the watch queued keeps its real time and
     * the stop queued behind it names it ([GAME_START_MAX_AGE_MS] at most).
     */
    private suspend fun startGame(pageKey: String?, at: Long, now: Long, zone: ZoneId): Outcome {
        var running = games.current()
        // 14.1 review: a "Still playing?" left unanswered past its time ends the session first, as the
        // check would (at the time the answer was due); the watch offers Play again from that moment.
        if (running != null && running.startMillis != at && overdue(running.startMillis, at)) {
            games.check(now, zone)
            running = games.current()
        }
        // Its own session, sent again (the answer, or the ledger's line, lost): applied as the first time.
        if (running != null) {
            return if (running.startMillis == at) Outcome(AckStatus.APPLIED, startRef(at)) else Outcome(AckStatus.REJECTED)
        }
        if (now - at > GAME_START_MAX_AGE_MS) return Outcome(AckStatus.REJECTED)
        // The game the watch showed (14.1, Q50), refused once no page answers to its key; without one
        // (a 14.0 watch), the phone's own pick, as the Game tile's.
        val page = if (pageKey != null) {
            gamesRepository.pages().firstOrNull { WatchGameKeys.of(it.path) == pageKey }
        } else {
            games.defaultPage(zone)
        } ?: return Outcome(AckStatus.REJECTED)
        games.start(page, now = now, zone = zone, onlyWhenIdle = true, exactStart = at) ?: return Outcome(AckStatus.REJECTED)
        val started = games.current()?.startMillis ?: return Outcome(AckStatus.FAILED)
        return Outcome(AckStatus.APPLIED, startRef(started))
    }

    /**
     * Stops and keeps the named session (or whatever runs) at the tap; a stop tapped before that
     * session began named another one; one that couldn't be saved keeps running: try again.
     */
    private suspend fun stopGame(action: WatchAction.StopGame, at: Long, now: Long, zone: ZoneId): AckStatus {
        val named = named(action.startId, action.startedAt)
        named.unresolved?.let { return it }
        val running = games.current() ?: return if (named.start == null) AckStatus.APPLIED else AckStatus.REJECTED
        if (named.start != null && running.startMillis != named.start) return AckStatus.REJECTED
        if (at < running.startMillis) return AckStatus.REJECTED
        games.stop(now = now, zone = zone, endAt = at)
        return if (games.current()?.startMillis == running.startMillis) AckStatus.FAILED else AckStatus.APPLIED
    }

    private suspend fun keepPlaying(action: WatchAction.KeepPlaying, now: Long): AckStatus {
        val named = named(action.startId, action.startedAt)
        named.unresolved?.let { return it }
        if (named.start != null && games.current()?.startMillis != named.start) return AckStatus.REJECTED
        games.keepPlaying(now)
        return AckStatus.APPLIED
    }

    /**
     * A prompt answered or cleared on the watch (14.1, WO7). Rejected once the prompt went (answered,
     * cleared or ended on the phone) or the phone moved past the step it answers: the watch drops it,
     * and the next state shows where things stand. Cleared, the phone's copy goes too; a choice of the
     * step is run as the phone's own notification runs it (Focus done's "Log it" at the tap).
     */
    private suspend fun answerPrompt(action: WatchAction.Prompt, at: Long, moment: LocalDateTime): AckStatus {
        val kept = copies.kept(action.prompt) ?: return AckStatus.REJECTED
        // Tapped once it ended (Q55: an answer tapped before then counts, even when it arrives later).
        if (kept.prompt.endsAt?.let { at >= it } == true) return AckStatus.REJECTED
        // The evening check-in walks its steps on the watch: its own rules (a step answered on the phone meanwhile).
        if (kept.prompt.kind == WatchPromptKinds.CHECK_IN && action.choice != null) return checkIn.answer(kept, action, moment)
        val step = kept.prompt.steps.firstOrNull() ?: return AckStatus.REJECTED
        if (action.step != step.key) return AckStatus.REJECTED
        val choice = action.choice
        if (choice == null) {
            copies.cancelPhoneCopy(kept.prompt)
            copies.withdraw(kept.prompt.id)
            return AckStatus.APPLIED
        }
        // A choice of that step; one that sends a 14.0 kind never comes as an answer.
        if (step.choices.none { it.key == choice && it.sends.isEmpty() }) return AckStatus.REJECTED
        return when {
            kept.prompt.kind == WatchPromptKinds.FOCUS_DONE && choice == SessionPrompts.CHOICE_LOG -> {
                val minutes = kept.extras[SessionPrompts.EXTRA_MINUTES]?.toIntOrNull() ?: return AckStatus.REJECTED
                // As the phone's "Log it": its notification goes, and a mode that hides work logs nothing.
                focus.log(minutes, SessionPrompts.notesOf(kept), now = moment)
                AckStatus.APPLIED
            }
            else -> AckStatus.REJECTED
        }
    }

    /** The start a stop or a keep names ([start], null = whatever runs), or the answer when it can't be told yet. */
    private class Named(val start: Long?, val unresolved: AckStatus? = null)

    /**
     * By the watch's own start action when given ([startId]: its ledger line), else by the start the
     * watch showed. A start action this ledger doesn't hold (lost on one side, as for a check-in's
     * details) or one applied with no start kept: rejected.
     */
    private suspend fun named(startId: String?, startedAt: Long?): Named {
        if (startId == null) return Named(startedAt)
        val start = store.refOf(startId)?.let(::startOf) ?: return Named(null, AckStatus.REJECTED)
        return Named(start)
    }

    private fun startRef(millis: Long): String = "$START_REF$millis"

    private fun startOf(ref: String): Long? = if (ref.startsWith(START_REF)) ref.removePrefix(START_REF).toLongOrNull() else null

    /** Keeps [id] in the ledger; false when the disk refused it. */
    private suspend fun remember(id: String, now: Long, ref: String): Boolean = try {
        store.markApplied(id, now, ref)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "A watch action's id not kept: ${e.javaClass.simpleName}")
        false
    }

    private fun DayToggles.Outcome.status(): AckStatus = when (this) {
        DayToggles.Outcome.DONE -> AckStatus.APPLIED
        DayToggles.Outcome.AUTOMATIC, DayToggles.Outcome.UNKNOWN -> AckStatus.REJECTED
    }

    companion object {
        private const val TAG = "WatchActionRouter"
        private const val MINUTE_MS = 60_000L

        /** A game start the watch queued longer than this is stale: "Still playing?" would have asked four times. */
        private const val GAME_START_MAX_AGE_MS = 12 * 60 * MINUTE_MS

        /** A session start's ledger line: what a stop or a keep naming its start action finds. */
        private const val START_REF = "start:"

        /** The XP history's source for a check-in from the watch, as "mood_widget" for the widget's. */
        const val XP_SOURCE_MOOD = "mood_watch"
    }
}
