package cloud.wafflecommons.pixelbrainreader.data.mood

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.WorkManager
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/**
 * 13.7's watch mood card as 14.1 leaves it (Q8): the watch posts its own check-in now (WO7). Only the
 * card's stored state is read here, to log a face still waiting on it. Pure.
 */
object RetiredWatchCard {

    /** A face tapped on the card, with the tags picked before it was retired. */
    data class WaitingFace(val score: Int, val at: LocalDateTime, val tags: List<String>)

    private const val SEP = "\u001F"
    private const val TAG_SEP = "\u001E"

    /**
     * The face waiting in the card's stored state (13.7's `T|id|score|at|offered|picked`), as the card
     * would have logged it at its end: its face, its time, the tags picked so far. Null for anything
     * else (the faces showing, the card swiped away, an unreadable line).
     */
    fun waitingFace(raw: String?): WaitingFace? {
        val parts = raw?.split(SEP) ?: return null
        if (parts.firstOrNull() != "T" || parts.size < 6) return null
        val score = parts[2].toIntOrNull()?.takeIf { it in 1..MoodEmojiSet.SCORES } ?: return null
        val at = try {
            LocalDateTime.parse(parts[3])
        } catch (e: DateTimeParseException) {
            return null
        }
        return WaitingFace(score, at, parts[5].split(TAG_SEP).filter { it.isNotEmpty() })
    }
}

/** The card's Android side as 14.1 removes it: its jobs, its notification and its channel. */
class RetiredWatchCardPlatform @Inject constructor(@param:ApplicationContext private val context: Context) {

    /** Left queued, they would name a worker class that no longer exists. */
    fun cancelJobs() {
        val wm = WorkManager.getInstance(context)
        JOBS.forEach { wm.cancelUniqueWork(it) }
    }

    /** The card taken off the shade first, then its channel deleted (nothing creates it again). */
    fun removeNotificationAndChannel() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) manager.deleteNotificationChannel(CHANNEL)
    }

    private companion object {
        val JOBS = listOf("WatchMoodCardMorning", "WatchMoodCardEvening", "watch_mood_timeout")
        const val NOTIFICATION_ID = 2009
        const val CHANNEL = "watch_mood"
    }
}

/**
 * 13.7's watch mood card retired (14.1, Q8), at each start until nothing of it is left: its jobs, its
 * notification and channel, then a face still waiting on it logged as the card would have at its end
 * (never on a read-only device, where it never posted) and only then its settings forgotten, and its
 * Shows in choice. Each step is a no-op once done; a face that can't be written yet keeps the settings
 * for the next start.
 */
@Singleton
class WatchCardRetirement @Inject constructor(
    private val platform: RetiredWatchCardPlatform,
    private val prefs: UserPreferencesRepository,
    private val moods: MoodRepository,
    private val gamification: GamificationPreferences,
    private val grantXp: GrantXpUseCase
) {

    suspend fun run() {
        platform.cancelJobs()
        platform.removeNotificationAndChannel()
        if (prefs.hasRetiredWatchCard()) {
            if (!VaultWriteGate.readOnly) RetiredWatchCard.waitingFace(prefs.retiredWatchCardState())?.let { log(it) }
            prefs.forgetRetiredWatchCard()
        }
        prefs.forgetNotificationShownIn(NotificationModes.RETIRED_WATCH_MOOD)
    }

    /** As the card logged a check-in: the face as its label, XP when it was written. */
    private suspend fun log(face: RetiredWatchCard.WaitingFace) {
        val set = gamification.moodEmojiSetFlow.first()
        val time = String.format(Locale.ROOT, "%02d:%02d", face.at.hour, face.at.minute)
        val entry = MoodEntry(time = time, score = face.score, label = set.forScore(face.score), activities = face.tags, note = null)
        if (moods.addEntryUnlessRepeated(face.at.toLocalDate(), entry)) {
            try {
                grantXp.execute("mood_checkin", XpActionType.MOOD_LOGGED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The check-in is written: the XP alone is lost, never the face.
            }
        }
    }
}
