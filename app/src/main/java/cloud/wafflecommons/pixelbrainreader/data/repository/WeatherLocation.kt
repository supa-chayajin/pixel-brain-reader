package cloud.wafflecommons.pixelbrainreader.data.repository

import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LastLocationRequest
import com.google.android.gms.location.Priority

/**
 * The weather's location requests: an approximate fix whatever the app's grant. Before 15.0 the app
 * held the approximate location only; the day's places (15.0's EC, the owner's R38) may now hold the
 * precise one, which Play services hands to any request left at its default granularity, the cached
 * fix included. The weather never needs it: Open-Meteo and the geocoder get the coarse fix they got
 * before, at home too.
 */
internal object WeatherLocation {

    /** The cached fix, coarsened. */
    fun last(): LastLocationRequest =
        LastLocationRequest.Builder()
            .setGranularity(Granularity.GRANULARITY_COARSE)
            .build()

    /** One active balanced request, coarsened. */
    fun current(): CurrentLocationRequest =
        CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
            .setGranularity(Granularity.GRANULARITY_COARSE)
            .build()
}
