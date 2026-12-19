package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.local.security.SecretManager
import cloud.wafflecommons.pixelbrainreader.data.places.HomeSpot
import cloud.wafflecommons.pixelbrainreader.data.places.HomeZone
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.places.PlaceLocator
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.ceil

/** What the location grant allows: the neighbourhood too, the city only, or nothing. */
enum class PlaceGrant { PRECISE, APPROXIMATE, NONE }

/**
 * Whether the system stopped asking for the location the Places page still lacks, read after an answer:
 * Android tells it only through the rationale. Refused once, the rationale shows and the system asks
 * again; refused once more, it shows no longer. A dialog dismissed (Back, a tap outside) refuses nothing
 * and leaves the rationale as it was, as a request the system no longer shows does: with no refusal seen
 * before, only a second such answer in a row opens the app's page. Pure.
 */
internal object PlaceAsking {

    /** [lacking]: a location still missing; the rationales are those of the permissions it needs. */
    fun stopsAsking(lacking: Boolean, rationaleBefore: Boolean, rationaleNow: Boolean, unchangedBefore: Boolean): Boolean =
        lacking && !rationaleNow && (rationaleBefore || unchangedBefore)

    /** An answer that changed nothing Android tells: carried to the next answer as its unchangedBefore. */
    fun unchanged(lacking: Boolean, rationaleBefore: Boolean, rationaleNow: Boolean): Boolean =
        lacking && !rationaleNow && !rationaleBefore
}

/**
 * Settings › Your day › Places (15.0's EC): the switch, the location grant, and the home spot,
 * kept encrypted on the phone (R43). Everything here is this phone's own; the page shows nothing to
 * change on another device.
 */
@HiltViewModel
class PlacesSettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val secretManager: SecretManager,
    private val locator: PlaceLocator,
    modesRepository: ModesRepository
) : ViewModel() {

    /** The modes' names, for the rules' words. */
    val appearance: StateFlow<ModeAppearance> = modesRepository.visibility.map { it.appearance }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), modesRepository.visibility.value.appearance)

    val placesOn: StateFlow<Boolean> = preferences.places
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _grant = MutableStateFlow(PlaceGrant.NONE)
    val grant: StateFlow<PlaceGrant> = _grant.asStateFlow()

    /** The home zone's reach in metres, null while no home is set. */
    private val _homeReach = MutableStateFlow<Int?>(null)
    val homeReach: StateFlow<Int?> = _homeReach.asStateFlow()

    private val _finding = MutableStateFlow(false)
    val finding: StateFlow<Boolean> = _finding.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        refresh()
    }

    /** Read again each time the page comes back: the grant may have changed in the system's settings. */
    fun refresh() {
        _grant.value = grantNow()
        viewModelScope.launch {
            _homeReach.value = withContext(Dispatchers.IO) { secretManager.homeSpot() }?.let(::reachOf)
        }
    }

    fun setPlaces(on: Boolean) {
        if (VaultWriteGate.readOnly) return
        viewModelScope.launch { preferences.setPlaces(on) }
    }

    /** The answer to the system's dialog: on with either grant, off without. */
    fun onPermissionAnswer() {
        val grant = grantNow()
        _grant.value = grant
        setPlaces(grant != PlaceGrant.NONE)
    }

    /** "Home is here": one reading of where the phone is, kept as the home spot. */
    fun setHomeHere() {
        if (VaultWriteGate.readOnly || _finding.value) return
        _finding.value = true
        viewModelScope.launch {
            _message.value = try {
                val fix = locator.currentFix()
                when {
                    fix == null -> "Couldn't find where you are. Check that location is on, then try again."
                    fix.accuracyMeters.isNaN() -> "Couldn't tell how precise the location was. Try again."
                    else -> {
                        val home = HomeSpot(fix.latitude, fix.longitude, fix.accuracyMeters.coerceAtLeast(0f))
                        withContext(Dispatchers.IO) { secretManager.saveHomeSpot(home) }
                        _homeReach.value = reachOf(home)
                        "Home is set"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't keep your home: ${e.javaClass.simpleName}"
            } finally {
                _finding.value = false
            }
        }
    }

    fun forgetHome() {
        if (VaultWriteGate.readOnly) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { secretManager.clearHomeSpot() }
            _homeReach.value = null
            _message.value = "Home forgotten: nothing is recorded until you set it again"
        }
    }

    fun messageShown() {
        _message.value = null
    }

    private fun grantNow(): PlaceGrant = when {
        locator.hasPrecisePermission() -> PlaceGrant.PRECISE
        locator.hasPermission() -> PlaceGrant.APPROXIMATE
        else -> PlaceGrant.NONE
    }

    companion object {
        /** The zone's reach around [home]: its radius widened by the home fix's own uncertainty, up to the next 50 m. */
        fun reachOf(home: HomeSpot): Int {
            val metres = HomeZone.RADIUS_METERS + home.accuracyMeters.coerceAtLeast(0f)
            return ceil(metres / 50.0).toInt().coerceAtLeast(1) * 50
        }

        /** "300 m", "2.4 km". */
        fun reachText(metres: Int): String =
            if (metres < 1_000) "$metres m" else "${(metres / 100) / 10.0} km".replace(".0 km", " km")
    }
}
