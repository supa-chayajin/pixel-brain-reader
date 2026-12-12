package cloud.wafflecommons.pixelbrainreader.di

import cloud.wafflecommons.pixelbrainreader.data.gamification.GamificationRepository
import cloud.wafflecommons.pixelbrainreader.data.health.HealthConnectManager
import cloud.wafflecommons.pixelbrainreader.data.local.dao.HabitDao
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.ChoreRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.ScratchRepository
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.widget.manager.WidgetSnapshotManager
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetUpdateManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * The bridge from the non-injectable Glance layer (`GlanceAppWidget` / `ActionCallback`) into the
 * Hilt graph. Widgets and their action callbacks reach dependencies via
 * `EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)`.
 *
 * Read-side: the interactive widgets read live domain state here (habits, chores, tasks, mood…)
 * instead of a pre-rendered snapshot, so a tap reflects instantly on the next `updateAll`.
 * Write-side: the callbacks mutate through the same repositories the in-app screens use, so a
 * widget action and an in-app action are indistinguishable to the vault/Room source of truth.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun gamificationRepository(): GamificationRepository
    fun habitRepository(): HabitRepository
    fun moodRepository(): MoodRepository
    /** v14 (MM4): the Mood widget's energy question lives in the device's preferences. */
    fun userPreferencesRepository(): cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
    fun healthConnectManager(): HealthConnectManager
    fun habitDao(): HabitDao // For direct log access if needed

    // Added for the interactive widget suite (quick-log habits/chores/mood/tasks + capture).
    fun choreRepository(): ChoreRepository
    fun dailyDashboardRepository(): DailyDashboardRepository
    fun scratchRepository(): ScratchRepository
    fun grantXpUseCase(): GrantXpUseCase
    fun widgetSnapshotManager(): WidgetSnapshotManager
    fun widgetUpdateManager(): WidgetUpdateManager
    fun modesRepository(): ModesRepository
    fun projectRepository(): cloud.wafflecommons.pixelbrainreader.data.work.ProjectRepository
    fun projectArrangementRepository(): cloud.wafflecommons.pixelbrainreader.data.work.ProjectArrangementRepository

    /** The mood emoji set the Mood widget draws its buttons with. */
    fun gamificationPreferences(): GamificationPreferences

    /** Today's echo for the Echo widget (K6, 12.20). */
    fun memoryEchoRepository(): cloud.wafflecommons.pixelbrainreader.data.repository.MemoryEchoRepository

    /** The Toolkit widget's day (E17, 12.20): the log, today's meetings, the load signal. */
    fun missionLogRepository(): cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
    fun dailyDashboardDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyDashboardDao
    fun loadRecoveryRepository(): cloud.wafflecommons.pixelbrainreader.data.work.LoadRecoveryRepository

    /** The Now playing widget (13.6, GV4): what it shows, and its Stop / Keep playing / Start. */
    fun nowPlayingReader(): cloud.wafflecommons.pixelbrainreader.data.games.NowPlayingReader
    fun gameSessionController(): cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController

    /** The Habits and Today widgets' toggles, shared with the watch (v14, WO2). */
    fun dayToggles(): cloud.wafflecommons.pixelbrainreader.data.daily.DayToggles
}
