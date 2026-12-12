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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
     * From the app's start: the card is posted again after every new check-in, wherever it was made,
     * and put back as it was if the phone restarted during its hours.
     */
    fun start(scope: CoroutineScope) {
        scope.launch { moods.checkInAdded.collect { safely("check-in") { onCheckInAdded() } } }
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

    /** The card swiped away (on the phone or the watch): a face waiting is logged; the card stays away until the next check-in. */
    suspend fun onDismissed(cardId: Long) = lock.withLock {
        val state = load()
        if (state.id != cardId) return@withLock
        val step = WatchMoodCard.settle(state, state.id + 1) ?: return@withLock
        platform.cancelTimeout()
        log(step.checkIn)
        save(step.next)
    }

    /**
     * [WatchMoodCard.PICK_TIMEOUT_MINUTES] after a face: logged as it stands, then the faces again. The
     * job is replaced at each face, so it always belongs to the face waiting now; the face's own time
     * decides (a tag tap gives the card a new id, never a new time).
     */
    suspend fun onTimeout() = lock.withLock {
        val state = load()
        if (!WatchMoodCard.timedOut(state, now())) return@withLock
        val step = WatchMoodCard.settle(state, state.id + 1) ?: return@withLock
        log(step.checkIn)
        save(step.next)
        if (showsNow()) platform.show(view(step.next), alert = false) else platform.hide()
    }

    /** A new check-in, wherever it was made: the faces card again, quietly. A face waiting on the card is left alone. */
    suspend fun onCheckInAdded() = lock.withLock {
        val state = load()
        if (state !is State.Faces) return@withLock
        if (showsNow()) platform.show(view(state), alert = false) else platform.hide()
    }

    /** The switch, the times or *Shows in* changed: the card follows at once, quietly. */
    suspend fun onSettingsChanged() = lock.withLock {
        val state = load()
        if (showsNow()) {
            platform.show(view(state), alert = false)
        } else {
            settleLocked(state)
            platform.cancelTimeout()
            platform.hide()
        }
    }

    private suspend fun restore() = lock.withLock {
        var state = load()
        if (WatchMoodCard.timedOut(state, now())) state = settleLocked(state)
        if (showsNow()) platform.show(view(state), alert = false)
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

    /** As the mood sheet logs a check-in: the face as its label, XP when it was written. */
    private suspend fun log(checkIn: CheckIn?) {
        checkIn ?: return
        val set = gamification.moodEmojiSetFlow.first()
        val time = String.format(Locale.ROOT, "%02d:%02d", checkIn.at.hour, checkIn.at.minute)
        val entry = MoodEntry(time = time, score = checkIn.score, label = set.forScore(checkIn.score), activities = checkIn.tags, note = null)
        val written = moods.addEntryUnlessRepeated(checkIn.at.toLocalDate(), entry)
        if (written) safely("xp") { grantXp.execute("mood_checkin", XpActionType.MOOD_LOGGED) }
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
    }
}
