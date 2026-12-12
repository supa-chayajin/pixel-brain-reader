package cloud.wafflecommons.pixelbrainreader.widget.ui

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.updateAll
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuickEnergy
import cloud.wafflecommons.pixelbrainreader.widget.data.MoodWidgetEnergyWorker
import cloud.wafflecommons.pixelbrainreader.widget.data.WidgetModeWorker
import cloud.wafflecommons.pixelbrainreader.widget.data.WidgetUpdateWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WidgetUpdateManager @Inject constructor(
    @param:dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    // One structured, process-lived scope instead of a fresh unmanaged CoroutineScope per
    // call — a SupervisorJob isolates failures and there is a single owner for the work.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Every widget class in the suite — re-rendered together so one refresh updates all of them. */
    private val allWidgets: List<GlanceAppWidget>
        get() = listOf(
            CompanionWidget(),
            HealthWidget(),
            MoodWidget(),
            HabitsWidget(),
            TodayWidget(),
            ChoresWidget(),
            ProjectsWidget(),
            QuickActionsWidget(),
            EchoWidget(),
            ToolkitWidget(),
            NowPlayingWidget()
        )

    /**
     * Re-renders every widget UI. Valid when the snapshot is already up to date (the live widgets
     * re-read their own data on render anyway). `updateAll` is a no-op for a widget type that isn't
     * currently placed, so this stays cheap.
     */
    fun triggerUpdate() {
        scope.launch { renderAll() }
    }

    /** [triggerUpdate], awaited: for a job that must not end before the widgets have re-rendered. */
    suspend fun renderAll() {
        allWidgets.forEach { widget ->
            try {
                widget.updateAll(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One widget's failure never holds the others back.
            }
        }
    }

    /** A read-only device runs no job (13.6): the look left from before the switch goes. */
    fun cancelModeRender() {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_MODE_WORK)
    }

    /**
     * The widgets' next look at the mode (13.6, WM2): one unique job at [atMillis], the next moment
     * the mode changes on its own (a schedule boundary, a manual choice's end, a leave's midnight),
     * so a widget hidden in one mode follows it while the app is closed. [policy]: REPLACE when the
     * mode's rules changed, KEEP from a start or a sync (a job waiting, or the one running, stays),
     * APPEND_OR_REPLACE from the job itself (replacing would cancel the running job). Null: nothing
     * ahead changes the mode; a REPLACE then cancels the job waiting.
     */
    fun scheduleModeRender(atMillis: Long?, policy: ExistingWorkPolicy) {
        val workManager = WorkManager.getInstance(context)
        if (atMillis == null) {
            if (policy == ExistingWorkPolicy.REPLACE) workManager.cancelUniqueWork(UNIQUE_MODE_WORK)
            return
        }
        val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(0L) + MODE_RENDER_MARGIN_MS
        workManager.enqueueUniqueWork(
            UNIQUE_MODE_WORK,
            policy,
            OneTimeWorkRequestBuilder<WidgetModeWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        )
    }

    /**
     * The Mood widget stops asking the energy (v14, MM4): [MoodQuickEnergy.ASK_MINUTES] after the face, one
     * unique job (REPLACE: the latest face's) ends the question it was set for and shows the faces again.
     * No margin: the row drawn until then still takes an answer, and it should go the moment the time is up.
     */
    fun scheduleMoodEnergyEnd(pending: String) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_MOOD_ENERGY_WORK,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<MoodWidgetEnergyWorker>()
                .setInitialDelay(MoodQuickEnergy.ASK_MINUTES, TimeUnit.MINUTES)
                .setInputData(workDataOf(MoodWidgetEnergyWorker.KEY_PENDING to pending))
                .build()
        )
    }

    /**
     * Schedules a background worker to rebuild the data snapshot AND then re-render the widgets.
     * Use this after a data mutation or when the app is backgrounded.
     *
     * Enqueued as UNIQUE work with [ExistingWorkPolicy.REPLACE] so a burst of mutations (e.g. a
     * sync reconciling many habits/chores, or several quick taps) coalesces into a single rebuild
     * against the latest state instead of spawning one worker per mutation.
     *
     * Expedited: a regular job enqueued from a widget tap or a backgrounded app can be deferred by
     * the system for minutes, leaving the Companion/Health widgets visibly stale. When the expedited
     * quota is exhausted it silently runs as regular work.
     */
    fun scheduleSnapshotUpdate() {
        val request = OneTimeWorkRequestBuilder<WidgetUpdateWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_SNAPSHOT_WORK,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private companion object {
        const val UNIQUE_SNAPSHOT_WORK = "widget_snapshot_update"
        const val UNIQUE_MODE_WORK = "widget_mode_render"

        /** The Mood widget's energy question's end (v14, MM4). */
        const val UNIQUE_MOOD_ENERGY_WORK = "mood_widget_energy"

        /** A few seconds past the boundary, so the mode read at render is already the new one. */
        const val MODE_RENDER_MARGIN_MS = 5_000L
    }
}
