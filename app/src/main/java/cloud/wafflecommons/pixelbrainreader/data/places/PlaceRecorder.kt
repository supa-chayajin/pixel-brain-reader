package cloud.wafflecommons.pixelbrainreader.data.places

import android.os.SystemClock
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodySchedule
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext

/** What one call of [PlaceRecorder.recordIfDue] came to (logged by kind only: never a name or a spot). */
sealed interface PlaceOutcome {
    /** A rule said no; [afterLook]: only once the phone had looked (and the Geocoder had been asked). */
    data class Skipped(val why: PlaceRules.Decision, val afterLook: Boolean = false) : PlaceOutcome
    data object Busy : PlaceOutcome
    data object NoFix : PlaceOutcome
    data object AtHome : PlaceOutcome
    data object NoName : PlaceOutcome
    data class Recorded(val name: String) : PlaceOutcome
    data class AlreadyThere(val name: String) : PlaceOutcome

    /** Removed from the day on Daily: the day's looks leave it out. */
    data class RemovedToday(val name: String) : PlaceOutcome
}

/**
 * Records the day's places as the owner writes on Daily (15.0's EC, the owner's R38–R43): Daily's
 * writes call [onDailyWrite]; at most every 15 minutes, when [PlaceRules] allow it, one reading of
 * where the phone is, nothing kept when it may be home, then its name (city, and the neighbourhood
 * with the precise grant) joins today's board, which the next burn writes into the note. The spot
 * itself is never kept; a look that found nothing still waits its 15 minutes.
 */
@Singleton
class PlaceRecorder @Inject constructor(
    private val locator: PlaceLocator,
    private val secretManager: SecretManager,
    private val preferences: UserPreferencesRepository,
    private val modesRepository: ModesRepository,
    private val dashboardRepository: DailyDashboardRepository,
    private val appClock: AppClock,
    @param:ApplicationScope private val appScope: CoroutineScope
) {
    private val lock = Mutex()

    /** Held while a look adds its place and while one is removed: a look never adds back a place being removed. */
    private val dayLock = Mutex()

    /** No look before this `elapsedRealtime`: Daily's fields call [onDailyWrite] at each keystroke. */
    @Volatile
    private var quietUntil = 0L

    internal var elapsed: () -> Long = SystemClock::elapsedRealtime
    internal var now: () -> Long = System::currentTimeMillis

    /** Where the encrypted home spot is read (tests run it in place). */
    internal var io: CoroutineContext = Dispatchers.IO

    /** Daily's writes on [date]: cheap when nothing is due, never waits for the look. */
    fun onDailyWrite(date: LocalDate) {
        if (VaultWriteGate.readOnly) return
        if (date != appClock.today.value) return
        if (elapsed() < quietUntil) return
        appScope.launch { recordIfDue(date) }
    }

    suspend fun recordIfDue(date: LocalDate): PlaceOutcome {
        if (!lock.tryLock()) return PlaceOutcome.Busy.also { Log.d(TAG, "Place look: busy") }
        return try {
            val outcome = look(date)
            // A rule's "no" before a look comes back every half minute while the owner types: logged at debug
            // level, which release builds drop; every look the phone made, even one stopped after it, at info.
            val line = "Place look: ${outcome.kind()}"
            if (outcome is PlaceOutcome.Skipped && !outcome.afterLook) Log.d(TAG, line) else Log.i(TAG, line)
            outcome
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failure waits too, so Daily's next keystrokes don't start another look at once.
            quietUntil = maxOf(quietUntil, elapsed() + QUIET_MS)
            Log.w(TAG, "Place look failed: ${e.javaClass.simpleName}")
            PlaceOutcome.NoFix
        } finally {
            lock.unlock()
        }
    }

    private suspend fun look(date: LocalDate): PlaceOutcome {
        // The switch off or another device: said before the mode (read from disk) or the home spot (encrypted) is read.
        if (!preferences.places.first()) {
            quietUntil = elapsed() + QUIET_MS
            return PlaceOutcome.Skipped(PlaceRules.Decision.OFF)
        }
        if (VaultWriteGate.readOnly) return PlaceOutcome.Skipped(PlaceRules.Decision.NOT_THE_PHONE)
        val decision = PlaceRules.decide(conditions(date))
        if (decision != PlaceRules.Decision.LOOK) {
            quietUntil = elapsed() + if (decision == PlaceRules.Decision.TOO_SOON) WAIT_SOON_MS else QUIET_MS
            return PlaceOutcome.Skipped(decision)
        }
        // The look counts from now: one that finds nothing waits its 15 minutes too, and no keystroke starts
        // another while the time is written.
        quietUntil = elapsed() + PlaceRules.LOOK_GAP_MS
        preferences.setPlacesLastLook(now())
        val home = withContext(io) { secretManager.homeSpot() } ?: return PlaceOutcome.Skipped(PlaceRules.Decision.NO_HOME)
        val fix = locator.currentFix() ?: return PlaceOutcome.NoFix
        if (HomeZone.mayBeHome(home, fix)) return PlaceOutcome.AtHome
        val parts = locator.partsAt(fix) ?: return PlaceOutcome.NoName
        val name = PlaceName.of(parts, locator.hasPrecisePermission()) ?: return PlaceOutcome.NoName
        // The day, the mode or the switch may have moved while the phone looked.
        val after = PlaceRules.decide(conditions(date).copy(lastLookMillis = 0L))
        if (after != PlaceRules.Decision.LOOK) return PlaceOutcome.Skipped(after, afterLook = true)
        return dayLock.withLock {
            when {
                DayPlaces.removedKey(date, name) in preferences.placesRemoved.first() -> PlaceOutcome.RemovedToday(name)
                dashboardRepository.addPlace(date, name) -> PlaceOutcome.Recorded(name)
                else -> PlaceOutcome.AlreadyThere(name)
            }
        }
    }

    /**
     * A wrong place taken out of [date]'s (a long-press on Daily's header), and remembered so the
     * day's next looks leave it out. True when the day had it.
     */
    suspend fun removeFromDay(date: LocalDate, name: String): Boolean {
        if (VaultWriteGate.readOnly) return false
        return dayLock.withLock {
            preferences.rememberPlaceRemoved(date, DayPlaces.removedKey(date, name))
            dashboardRepository.removePlace(date, name)
        }
    }

    private suspend fun conditions(date: LocalDate): PlaceRules.Conditions {
        val today = appClock.today.value
        val custody = modesRepository.currentConfig().custody
        return PlaceRules.Conditions(
            switchedOn = preferences.places.first(),
            writingPhone = !VaultWriteGate.readOnly,
            permission = locator.hasPermission(),
            foreground = appClock.isInForeground.value,
            today = date == today,
            mode = modesRepository.modeAtPostTime(),
            childDay = childDay(custody, today),
            homeSet = withContext(io) { secretManager.homeSpot() } != null,
            lastLookMillis = preferences.placesLastLook.first(),
            nowMillis = now()
        )
    }

    private fun PlaceOutcome.kind(): String = when (this) {
        is PlaceOutcome.Skipped -> (if (afterLook) "stopped after the look" else "skipped") + " (${why.name.lowercase()})"
        PlaceOutcome.Busy -> "busy"
        PlaceOutcome.NoFix -> "no fix"
        PlaceOutcome.AtHome -> "may be home"
        PlaceOutcome.NoName -> "no name"
        is PlaceOutcome.Recorded -> "recorded"
        is PlaceOutcome.AlreadyThere -> "already there"
        is PlaceOutcome.RemovedToday -> "removed today"
    }

    companion object {
        private const val TAG = "Places"

        /** After a "no" that isn't the 15 minutes (the switch, the mode…): asked again after this. */
        internal const val QUIET_MS = 30_000L

        /** After "too soon": a minute, so a look waits at most that past its 15 minutes. */
        internal const val WAIT_SOON_MS = 60_000L

        /**
         * A day with the child (the plan's rule): any day the child spends part of at home, waking
         * up there ([CustodySchedule.withChildOn]) or sleeping there (waking up there the next day).
         */
        fun childDay(custody: CustodySchedule, day: LocalDate): Boolean =
            custody.isActive && (custody.withChildOn(day) || custody.withChildOn(day.plusDays(1)))
    }
}
