package cloud.wafflecommons.pixelbrainreader.data.daily

import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.HabitRepository
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchHabitRow
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchStateBuilder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** What [day] asks the owner to tick (15.1's QT): the habits due then and the board's tasks. */
data class DayChecklist(val day: LocalDate, val habits: List<WatchHabitRow>, val tasks: List<DailyTaskEntity>) {

    /** Health Connect's habits tick themselves: there is nothing to do about them here. */
    val toTick: List<WatchHabitRow> = habits.filterNot { it.automatic }

    val habitsLeft: Int = toTick.count { !it.done }
    val tasksLeft: Int = tasks.count { !it.isDone }
    val any: Boolean = toTick.isNotEmpty() || tasks.isNotEmpty()
}

/** Reads a [DayChecklist] as it changes: the habits as the watch and the Habits widget list them ([WatchStateBuilder.habitRows]). */
@Singleton
class DayChecklistSource @Inject constructor(
    private val habits: HabitRepository,
    private val dashboard: DailyDashboardRepository,
    private val modes: ModesRepository
) {
    fun of(day: LocalDate): Flow<DayChecklist> =
        combine(
            habits.getHabitConfigsFlow(),
            habits.getLogsForYearFlow(day.year),
            // An interval habit counts from its last completion, last December's too.
            habits.getLogsForYearFlow(day.year - 1),
            dashboard.getLiveTasks(day),
            modes.config
        ) { configs, logs, lastYear, tasks, _ ->
            // The custody calendar from disk: a process the shade started still holds the defaults.
            val custody = modes.currentConfig().custody
            DayChecklist(day, WatchStateBuilder.habitRows(configs, logs, lastYear, custody, day, habits::calculateCompletion), tasks)
        }.distinctUntilChanged()
}
