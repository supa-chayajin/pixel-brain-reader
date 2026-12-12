package cloud.wafflecommons.pixelbrainreader.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingReminderScheduler
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCardController
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderScheduler
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RemindersViewModel @Inject constructor(
    private val userPrefs: UserPreferencesRepository,
    private val reminderScheduler: ReminderScheduler,
    private val watchMoodCard: WatchMoodCardController,
    private val meetingReminderScheduler: MeetingReminderScheduler,
    modesRepository: ModesRepository
) : ViewModel() {

    /** Meeting prep notifications (12.12, D4): off until switched on. */
    val meetingPrepEnabled: StateFlow<Boolean> =
        userPrefs.meetingPrepReminders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** The 1:1 reminder (12.19, D6): on until switched off. */
    val oneOnOneEnabled: StateFlow<Boolean> =
        userPrefs.oneOnOneReminders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    fun setOneOnOneEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPrefs.setOneOnOneReminders(enabled)
            meetingReminderScheduler.reschedule()
        }
    }

    /** The owner's names and icons for the modes, for "Shows in" (13.6, WM3). */
    val appearance: StateFlow<ModeAppearance> = modesRepository.visibility.map { it.appearance }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), modesRepository.visibility.value.appearance)

    /** Notifications per mode (13.6, WM3): each [NotificationModes] key → the modes it shows in. */
    val shownIn: StateFlow<Map<String, Set<ContextMode>>> = userPrefs.notificationModes
        .map { stored -> NotificationModes.KEYS.associateWith { NotificationModes.shownIn(stored, it) } }
        .stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5000),
            NotificationModes.KEYS.associateWith { NotificationModes.defaultFor(it) }
        )

    /** A device setting: usable on any device, each poster reads it at post time. */
    fun setShownIn(key: String, shown: Set<ContextMode>) {
        viewModelScope.launch {
            userPrefs.setNotificationShownIn(key, shown)
            if (key == NotificationModes.WATCH_MOOD) cardFollows()
        }
    }

    /** The watch mood card (13.7): off until switched on, shown from a morning time to an evening time. */
    val watchMoodEnabled: StateFlow<Boolean> =
        userPrefs.watchMoodCardEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val watchMoodMorning: StateFlow<String> =
        userPrefs.watchMoodCardMorning.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WatchMoodCard.DEFAULT_MORNING)
    val watchMoodEvening: StateFlow<String> =
        userPrefs.watchMoodCardEvening.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WatchMoodCard.DEFAULT_EVENING)

    fun setWatchMoodEnabled(enabled: Boolean) = updateWatchMood { userPrefs.setWatchMoodCardEnabled(enabled) }
    fun setWatchMoodMorning(hhmm: String) = updateWatchMood { userPrefs.setWatchMoodCardMorning(hhmm) }
    fun setWatchMoodEvening(hhmm: String) = updateWatchMood { userPrefs.setWatchMoodCardEvening(hhmm) }

    /** Persist, reschedule the card's two times, then the card follows at once. */
    private fun updateWatchMood(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            reminderScheduler.reschedule(force = true)
            cardFollows()
        }
    }

    /**
     * The card follows a settings change. A face waiting is logged when the card goes; a failure
     * there (the day's mood file unreadable) is logged here, never the crash screen (13.7 review).
     */
    private suspend fun cardFollows() {
        try {
            watchMoodCard.onSettingsChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RemindersViewModel", "Watch mood card didn't follow the settings: ${e.javaClass.simpleName}")
        }
    }

    /** The owner's name for Work mode, for the copy. */
    val workLabel: StateFlow<String> = modesRepository.visibility.map { it.workLabel }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), modesRepository.visibility.value.workLabel)

    /** Today's meetings still to come get their notification at once, or every one is cancelled. */
    fun setMeetingPrepEnabled(enabled: Boolean) {
        viewModelScope.launch {
            userPrefs.setMeetingPrepReminders(enabled)
            meetingReminderScheduler.reschedule()
        }
    }

    /** A notification when the weekly review or a monthly report is written (12.13): off until switched on. */
    val reviewNotificationsEnabled: StateFlow<Boolean> =
        userPrefs.reviewNotifications.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** Nothing to schedule: the nightly burn writes the notes and posts when this is on. */
    fun setReviewNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { userPrefs.setReviewNotifications(enabled) }
    }

    val vaultEnabled: StateFlow<Boolean> =
        userPrefs.vaultReminderEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val vaultTime: StateFlow<String> =
        userPrefs.vaultReminderTime.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "20:00")
    val choresEnabled: StateFlow<Boolean> =
        userPrefs.choresReminderEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val choresWindows: StateFlow<List<String>> =
        userPrefs.choresReminderWindows.stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5000), listOf("09:00", "14:00", "20:00")
        )

    val checkInEnabled: StateFlow<Boolean> =
        userPrefs.eveningCheckInEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val checkInTime: StateFlow<String> =
        userPrefs.eveningCheckInTime.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "21:00")

    fun setCheckInEnabled(enabled: Boolean) = update { userPrefs.setEveningCheckInEnabled(enabled) }
    fun setCheckInTime(hhmm: String) = update { userPrefs.setEveningCheckInTime(hhmm) }

    fun setVaultEnabled(enabled: Boolean) = update { userPrefs.setVaultReminderEnabled(enabled) }
    fun setVaultTime(hhmm: String) = update { userPrefs.setVaultReminderTime(hhmm) }
    fun setChoresEnabled(enabled: Boolean) = update { userPrefs.setChoresReminderEnabled(enabled) }

    fun addChoresWindow(hhmm: String) = update {
        userPrefs.setChoresReminderWindows(userPrefs.choresReminderWindows.first() + hhmm)
    }

    fun removeChoresWindow(hhmm: String) = update {
        userPrefs.setChoresReminderWindows(userPrefs.choresReminderWindows.first() - hhmm)
    }

    /** Persist the change, then force a reschedule so WorkManager reflects the new time. */
    private fun update(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            reminderScheduler.reschedule(force = true)
        }
    }
}
