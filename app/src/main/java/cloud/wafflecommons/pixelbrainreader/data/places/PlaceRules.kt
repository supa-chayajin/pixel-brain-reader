package cloud.wafflecommons.pixelbrainreader.data.places

import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * When the phone may look where the owner is writing (15.0's EC, the owner's R41–R43). Every
 * condition must hold; the first that doesn't is the answer, so Settings can say why nothing was
 * recorded. Nothing is recorded in Work mode, on a day with the child, at home, before a home is
 * set (it couldn't be told apart), on any device but the phone (#18), and at most once every
 * [LOOK_GAP_MS], a look that found nothing included.
 */
object PlaceRules {

    /** The least time between two looks (R42). */
    const val LOOK_GAP_MS: Long = 15 * 60 * 1000L

    data class Conditions(
        /** Settings › Places' switch. */
        val switchedOn: Boolean,
        /** The phone: never a read-only or second device. */
        val writingPhone: Boolean,
        val permission: Boolean,
        /** On screen: Android gives the location only to an app the owner sees. */
        val foreground: Boolean,
        /** The day written on is today: a past day's board isn't where the owner is. */
        val today: Boolean,
        /** The mode now; null when it can't be read (taken for Work). */
        val mode: ContextMode?,
        /** The child spends part of the day at home (wakes up or sleeps there). */
        val childDay: Boolean,
        val homeSet: Boolean,
        /** The last look's wall-clock time, 0 for none. */
        val lastLookMillis: Long,
        val nowMillis: Long
    )

    enum class Decision { LOOK, OFF, NOT_THE_PHONE, NO_PERMISSION, NOT_ON_SCREEN, NOT_TODAY, WORK, CHILD_DAY, NO_HOME, TOO_SOON }

    fun decide(c: Conditions): Decision = when {
        !c.switchedOn -> Decision.OFF
        !c.writingPhone -> Decision.NOT_THE_PHONE
        !c.permission -> Decision.NO_PERMISSION
        !c.foreground -> Decision.NOT_ON_SCREEN
        !c.today -> Decision.NOT_TODAY
        c.mode == null || c.mode == ContextMode.WORK -> Decision.WORK
        c.childDay -> Decision.CHILD_DAY
        !c.homeSet -> Decision.NO_HOME
        !lookDue(c.lastLookMillis, c.nowMillis) -> Decision.TOO_SOON
        else -> Decision.LOOK
    }

    /** True once [LOOK_GAP_MS] passed since [lastLookMillis]; a last look in the future (a clock set back) counts as none. */
    fun lookDue(lastLookMillis: Long, nowMillis: Long): Boolean =
        lastLookMillis <= 0L || nowMillis < lastLookMillis || nowMillis - lastLookMillis >= LOOK_GAP_MS
}

/** Where the phone found itself: degrees and the radius of its uncertainty, in metres. */
data class PlaceFix(val latitude: Double, val longitude: Double, val accuracyMeters: Float)

/**
 * The home spot Settings › Places keeps, encrypted on the phone only (R43), never in the vault, with
 * the uncertainty of the fix it was taken from (an approximate grant's is kilometres).
 */
data class HomeSpot(val latitude: Double, val longitude: Double, val accuracyMeters: Float = 0f)

/** The home zone (R43): about [RADIUS_METERS] around the spot. */
object HomeZone {

    const val RADIUS_METERS = 300.0

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /**
     * True when [fix] may be home: its uncertainty circle reaches the zone, itself widened by the
     * home fix's own uncertainty. A fix too vague to tell counts as home, so the home's
     * neighbourhood never lands in the vault's history.
     */
    fun mayBeHome(home: HomeSpot, fix: PlaceFix): Boolean {
        val slack = margin(fix.accuracyMeters) + margin(home.accuracyMeters)
        return distanceMeters(home.latitude, home.longitude, fix.latitude, fix.longitude) - slack <= RADIUS_METERS
    }

    /** An uncertainty read as metres: a negative one as none, one that isn't a number as the whole Earth. */
    private fun margin(accuracy: Float): Double = when {
        accuracy.isNaN() || accuracy.isInfinite() -> Double.MAX_VALUE / 4
        else -> accuracy.coerceAtLeast(0f).toDouble()
    }

    /** The great-circle distance (haversine), in metres. */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(a)))
    }
}

/** What Android's Geocoder said of a spot, in French: only the parts a place's name may use, and the street to keep out. */
data class PlaceParts(
    val locality: String? = null,
    val subLocality: String? = null,
    val subAdminArea: String? = null,
    val adminArea: String? = null,
    val countryName: String? = null,
    /** Read only to keep it out of the name. */
    val thoroughfare: String? = null
)

/**
 * A place's name (R38): the city, then " · " and its neighbourhood, the neighbourhood only with the
 * precise grant (the approximate one is off by a few kilometres). Never a street, a number or
 * coordinates; null when nothing names it, so nothing is recorded.
 */
object PlaceName {

    const val SEPARATOR = " · "

    fun of(parts: PlaceParts, precise: Boolean): String? {
        val city = listOf(parts.locality, parts.subAdminArea, parts.adminArea, parts.countryName)
            .map(::clean).firstOrNull { it != null && !looksLikeAnAddress(it) } ?: return null
        val street = clean(parts.thoroughfare)
        val neighbourhood = clean(parts.subLocality)?.takeIf {
            precise && !DayPlaces.same(it, city) && (street == null || !DayPlaces.same(it, street)) && !looksLikeAnAddress(it)
        }
        val name = if (neighbourhood == null) city else city + SEPARATOR + neighbourhood
        return name.take(DayPlaces.MAX_LENGTH).trim()
    }

    private val SPACES = Regex("\\s+")

    private fun clean(part: String?): String? = part?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotEmpty() }

    /** A part that starts with a number (a street number, a postcode) or is mostly digits is no place's name. */
    private fun looksLikeAnAddress(part: String): Boolean {
        if (part.first().isDigit()) return true
        val digits = part.count { it.isDigit() }
        return digits * 2 > part.count { !it.isWhitespace() }
    }
}
