package cloud.wafflecommons.pixelbrainreader.data.mood

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard.CheckIn
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard.State
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard.Step
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.notifications.WatchMoodCardPlatform
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.workers.DailySchedule
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDateTime
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** What the card shows: its state, and the device's faces and score words, worst first. */
data class WatchMoodCardView(val state: State, val faces: List<String>, val words: List<String>)

/**
 * The watch mood card's moves (13.7, WC; the rules are [WatchMoodCard]): the state kept on the
 * phone, the card posted or taken away through [WatchMoodCardPlatform], and the check-ins logged as
 * the mood sheet logs them (the face as the label, XP for a new one). One lock orders every move,
 * so two taps racing apply one after the other and the second finds the card already changed.
 *
 * Nothing shows on a read-only device, while the switch is off, outside the card's hours, or in a
 * mode its *Shows in* leaves out; a face already picked is still logged when the card goes away.
 * The card follows the mode as it changes, and a card swiped away stays away (13.7 review).
 */
@Singleton
class WatchMoodCardController @Inject constructor(
    private val prefs: UserPreferencesRepository,
    private val modes: ModesRepository,
    private val moods: MoodRepository,
    private val tagRepository: MoodTagRepository,
    private val gamification: GamificationPreferences,
    private val grantXp: GrantXpUseCase,
    private val platform: WatchMoodCardPlatform,
) {
    /** The moment a move happens at; tests set it. */
    internal var now: () -> LocalDateTime = { LocalDateTime.now() }

    private val lock = Mutex()

    /**
     * When the card's own swipe logged a face (13.7 review): that check-in signals like any other,
     * and the card ignores that one signal, or it would come straight back. Kept a minute at most,
     * in case the signal went before the app listened.
     */
    private var ownSignalAt: LocalDateTime? = null

    /**
     * From the app's start: the card is posted again after every new check-in, wherever it was made,
     * follows the mode as it changes, and is put back as it was if the phone restarted during its hours.
     */
    fun start(scope: CoroutineScope) {
        // Listening before anything else runs here, so a check-in made right after the start isn't missed.
        scope.launch(start = CoroutineStart.UNDISPATCHED) { moods.checkInAdded.collect { safely("check-in") { onCheckInAdded() } } }
        scope.launch {
            // The mode as it changes while the app runs; WidgetModeWorker covers it while the app is closed.
            modes.visibility.map { it.mode }.distinctUntilChanged().drop(1).collect { safely("mode") { onModeChanged() } }
        }
        scope.launch { safely("restore") { restore() } }
    }

    /** The morning time: a fresh faces card, with its one alert. A face left from the day before is logged first. */
    suspend fun onMorning() = lock.withLock {
        val settled = settleLocked(load())
        if (!showsNow()) {
            platform.hide()
            return@withLock
        }
        val next = State.Faces(settled.id + 1)
        save(next)
        platform.show(view(next), alert = true)
    }

    /** The evening time: a face still waiting is logged, then the card goes. */
    suspend fun onEvening() = lock.withLock {
        settleLocked(load())
        platform.cancelTimeout()
        platform.hide()
    }

    suspend fun onFace(cardId: Long, score: Int) = lock.withLock {
        val state = load()
        val step = WatchMoodCard.onFace(state, cardId, score, now(), offeredTags(), state.id + 1) ?: return@withLock
        apply(step)
        if (step.next is State.Tags) platform.scheduleTimeout(WatchMoodCard.PICK_TIMEOUT_MINUTES)
    }

    /** A tag button: [index] is its place among the tags the card offered (no tag name travels in an intent). */
    suspend fun onTag(cardId: Long, index: Int, on: Boolean) = lock.withLock {
        val state = load()
        val tag = (state as? State.Tags)?.offered?.getOrNull(index) ?: return@withLock
        WatchMoodCard.onTag(state, cardId, tag, on, state.id + 1)?.let { apply(it) }
    }

    suspend fun onSave(cardId: Long) = lock.withLock {
        val state = load()
        WatchMoodCard.onSave(state, cardId, state.id + 1)?.let {
            platform.cancelTimeout()
            apply(it)
        }
    }

    suspend fun onSkip(cardId: Long) = lock.withLock {
        val state = load()
        WatchMoodCard.onSkip(state, cardId, state.id + 1)?.let {
            platform.cancelTimeout()
            apply(it)
        }
    }

    /**
     * The card swiped away (on the phone or the watch, or with Clear all): a face waiting is logged,
     * and the card stays away until a check-in made elsewhere, the next morning or a settings change.
     */
    suspend fun onDismissed(cardId: Long) = lock.withLock {
        val state = load()
        if (state.id != cardId) return@withLock
        val step = WatchMoodCard.dismiss(state, state.id + 1, now().toLocalDate()) ?: return@withLock
        platform.cancelTimeout()
        if (log(step.checkIn)) ownSignalAt = now()
        save(step.next)
        // A start-up may have posted it again just before the swipe arrived: no copy stays behind.
        platform.hide()
    }

    /**
     * [WatchMoodCard.PICK_TIMEOUT_MINUTES] after a face: logged as it stands, then the faces again. The
     * job is replaced at each face, so it always belongs to the face waiting now; the face's own time
     * decides (a tag tap gives the card a new id, never a new time).
     */
    suspend fun onTimeout() = lock.withLock {
        val state = load()
        if (!WatchMoodCard.timedOut(state, now())) {
            // Early by the clock (set back a little since the face): wait the rest, never leave the face waiting.
            WatchMoodCard.minutesLeft(state, now())?.let { platform.scheduleTimeout(it) }
            return@withLock
        }
        val step = WatchMoodCard.settle(state, state.id + 1) ?: return@withLock
        log(step.checkIn)
        save(step.next)
        if (showsNow()) platform.show(view(step.next), alert = false) else platform.hide()
    }

    /**
     * A new check-in, wherever it was made: the faces card again, quietly, a card swiped away
     * included. A face waiting on the card is left alone, and the check-in the card's own swipe
     * logged changes nothing.
     */
    suspend fun onCheckInAdded() = lock.withLock {
        val own = ownSignalAt
        ownSignalAt = null
        if (own != null && Duration.between(own, now()).abs() < OWN_SIGNAL_WINDOW) return@withLock
        val state = load()
        if (state is State.Tags) return@withLock
        // A card swiped away comes back at a check-in made elsewhere, even one made where it doesn't show.
        val shown = back(state)
        if (showsNow()) platform.show(view(shown), alert = false) else platform.hide()
    }

    /** The switch, the times or *Shows in* changed: the card follows at once, quietly, a card swiped away included. */
    suspend fun onSettingsChanged() = lock.withLock {
        val state = load()
        if (showsNow()) {
            platform.show(view(back(state)), alert = false)
        } else {
            settleLocked(state)
            platform.cancelTimeout()
            platform.hide()
        }
    }

    /**
     * The mode changed (a schedule boundary, a manual choice, a leave; while the app runs, or through
     * WidgetModeWorker while it is closed): the card follows its *Shows in* at once, quietly. Taken
     * away, a face waiting is logged first; a card swiped away today stays away.
     */
    suspend fun onModeChanged() = lock.withLock { followLocked(settleWhenHidden = true) }

    /** At the app's start: a face past its timeout is logged, then the card is as it should be now. */
    private suspend fun restore() = lock.withLock {
        val state = load()
        if (WatchMoodCard.timedOut(state, now())) settleLocked(state)
        followLocked(settleWhenHidden = false)
    }

    /**
     * The card as it stands, posted quietly when it shows now, else taken away ([settleWhenHidden]:
     * a face waiting is logged first). A card swiped away today stays away; one from an earlier day
     * comes back as a fresh faces card.
     */
    private suspend fun followLocked(settleWhenHidden: Boolean) {
        val state = load()
        if (!showsNow()) {
            if (settleWhenHidden && state is State.Tags) {
                settleLocked(state)
                platform.cancelTimeout()
            }
            platform.hide()
            return
        }
        if (WatchMoodCard.staysAway(state, now().toLocalDate())) {
            platform.hide()
            return
        }
        platform.show(view(back(state)), alert = false)
    }

    /** A card swiped away comes back as a fresh faces card (saved); any other state stays as it is. */
    private suspend fun back(state: State): State {
        if (state !is State.Away) return state
        return State.Faces(state.id + 1).also { save(it) }
    }

    private suspend fun apply(step: Step) {
        log(step.checkIn)
        save(step.next)
        if (showsNow()) platform.show(view(step.next), alert = false) else platform.hide()
    }

    /** A face waiting is logged; returns the state after it (the same one when none waited). */
    private suspend fun settleLocked(state: State): State {
        val step = WatchMoodCard.settle(state, state.id + 1) ?: return state
        log(step.checkIn)
        save(step.next)
        return step.next
    }

    private suspend fun showsNow(): Boolean {
        if (VaultWriteGate.readOnly || !prefs.watchMoodCardEnabled.first()) return false
        val morning = DailySchedule.parseTime(prefs.watchMoodCardMorning.first())
        val evening = DailySchedule.parseTime(prefs.watchMoodCardEvening.first())
        if (!WatchMoodCard.inHours(now().toLocalTime(), morning, evening)) return false
        return prefs.notificationShows(NotificationModes.WATCH_MOOD, modes.modeAtPostTime())
    }

    private suspend fun view(state: State): WatchMoodCardView {
        val set = gamification.moodEmojiSetFlow.first()
        val words = gamification.moodScoreWordsFlow.first()
        val scores = 1..MoodEmojiSet.SCORES
        return WatchMoodCardView(state, scores.map { set.forScore(it) }, scores.map { words.of(it) })
    }

    private suspend fun offeredTags(): List<String> {
        tagRepository.ensureLoaded()
        val book = MoodTagBook(tagRepository.tags.value, tagRepository.aliases.value)
        val usage = MoodTagUsage.of(moods.getMoodFlow().first(), book)
        return WatchMoodCard.topTags(book.tags.map { it.name }, usage.byTag.mapValues { it.value.uses })
    }

    /** As the mood sheet logs a check-in: the face as its label, XP when it was written. True when it was. */
    private suspend fun log(checkIn: CheckIn?): Boolean {
        checkIn ?: return false
        val set = gamification.moodEmojiSetFlow.first()
        val time = String.format(Locale.ROOT, "%02d:%02d", checkIn.at.hour, checkIn.at.minute)
        val entry = MoodEntry(time = time, score = checkIn.score, label = set.forScore(checkIn.score), activities = checkIn.tags, note = null)
        val written = moods.addEntryUnlessRepeated(checkIn.at.toLocalDate(), entry)
        if (written) safely("xp") { grantXp.execute("mood_checkin", XpActionType.MOOD_LOGGED) }
        return written
    }

    private suspend fun load(): State = WatchMoodCard.decode(prefs.watchMoodCardState.first())

    private suspend fun save(state: State) = prefs.setWatchMoodCardState(WatchMoodCard.encode(state))

    private suspend fun safely(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Watch mood card ($what) failed: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "WatchMoodCard"

        /** How long the card's own swipe check-in may take to signal. */
        val OWN_SIGNAL_WINDOW: Duration = Duration.ofMinutes(1)
    }
}
