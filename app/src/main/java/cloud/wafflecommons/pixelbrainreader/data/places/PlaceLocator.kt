package cloud.wafflecommons.pixelbrainreader.data.places

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Where the phone is and what the spot is called (15.0's EC); faked in tests. */
interface PlaceLocator {

    /** Whether the app may ask where it is (the precise or the approximate grant). */
    fun hasPermission(): Boolean

    /** Whether the grant is the precise one: only then does a name carry a neighbourhood. */
    fun hasPrecisePermission(): Boolean

    /** Where the phone is now; null without a grant, a provider or an answer in time. */
    suspend fun currentFix(): PlaceFix?

    /** The spot's parts, named in French; null without a Geocoder, offline, or nothing there. */
    suspend fun partsAt(fix: PlaceFix): PlaceParts?
}

/**
 * Android's own fused location (no Play services library: minSdk 36 has `FUSED_PROVIDER`), one
 * balanced reading (about 100 m) asked only when the owner writes, never a subscription; then the
 * platform Geocoder in French ("Londres"), which hands the coordinates to Google's geocoding in Play
 * services, outside the privacy ledger's sight (its page says so).
 */
@Singleton
class AndroidPlaceLocator @Inject constructor(
    @param:ApplicationContext private val context: Context
) : PlaceLocator {

    override fun hasPermission(): Boolean =
        granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    override fun hasPrecisePermission(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun granted(permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override suspend fun currentFix(): PlaceFix? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = PROVIDERS.firstOrNull { manager.hasProvider(it) && manager.isProviderEnabled(it) } ?: return null
        return withTimeoutOrNull(FIX_TIMEOUT_MS + GRACE_MS) {
            suspendCancellableCoroutine { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                val request = LocationRequest.Builder(0L)
                    .setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                    .setDurationMillis(FIX_TIMEOUT_MS)
                    .build()
                val fine = granted(Manifest.permission.ACCESS_FINE_LOCATION)
                if (!fine && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                    continuation.resume(null)
                    return@suspendCancellableCoroutine
                }
                try {
                    manager.getCurrentLocation(provider, request, signal, context.mainExecutor) { location ->
                        val fix = location?.let {
                            PlaceFix(it.latitude, it.longitude, if (it.hasAccuracy()) it.accuracy else Float.NaN)
                        }
                        if (continuation.isActive) continuation.resume(fix)
                    }
                } catch (_: SecurityException) {
                    // The grant went between the check and the call.
                    if (continuation.isActive) continuation.resume(null)
                } catch (_: IllegalArgumentException) {
                    // The provider went (a GPS-only fallback without the precise grant).
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }
    }

    override suspend fun partsAt(fix: PlaceFix): PlaceParts? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.FRANCE)
        return withTimeoutOrNull(GEOCODE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                try {
                    geocoder.getFromLocation(fix.latitude, fix.longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (continuation.isActive) continuation.resume(addresses.firstOrNull()?.let(::partsOf))
                        }

                        override fun onError(errorMessage: String?) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    })
                } catch (_: IllegalArgumentException) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }
    }

    private fun partsOf(address: Address): PlaceParts = PlaceParts(
        locality = address.locality,
        subLocality = address.subLocality,
        subAdminArea = address.subAdminArea,
        adminArea = address.adminArea,
        countryName = address.countryName,
        thoroughfare = address.thoroughfare
    )

    private companion object {
        /** Fused first; network and GPS only where a phone has no fused provider. */
        val PROVIDERS = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        const val FIX_TIMEOUT_MS = 10_000L
        const val GRACE_MS = 2_000L
        const val GEOCODE_TIMEOUT_MS = 10_000L
    }
}
