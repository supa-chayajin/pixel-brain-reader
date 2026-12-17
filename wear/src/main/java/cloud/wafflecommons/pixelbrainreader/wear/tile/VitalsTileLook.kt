package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchRecoveryKeys
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale

/**
 * What the Vitals tile shows (14.1, WO3b; the owner's Q32, Q49, Q86): last night's sleep, today's steps
 * (with the time they were read once that's over an hour ago, "at 14:20") and the phone's recovery
 * verdict, short. Never under screen-share safe (the phone sends none then) and never a day's old
 * figures. Pure, for the tests.
 */
data class VitalsTileLook(
    /** "7h12", or null when the night wasn't measured. */
    val sleep: String?,
    /** "6,430", or null when the steps weren't read. */
    val steps: String?,
    /** "at 14:20" when the steps were read over an hour ago. */
    val stepsAt: String?,
    /** "Usual", "Below usual", "Better than usual"; null without a verdict. */
    val recovery: String?,
    val notice: String?,
    val away: String?
) {
    companion object {
        const val TITLE = "Vitals"
        const val NOT_MEASURED = "--"

        /** The steps' time shows once they are older than this. */
        const val STEPS_AGE_MS = 60 * 60_000L

        fun of(glance: TileGlance): VitalsTileLook {
            val view = glance.today ?: return VitalsTileLook(null, null, null, null, TileGlance.WAITING_FOR_PHONE, glance.away)
            val state = view.state
            val vitals = state.vitals
                ?: return VitalsTileLook(null, null, null, null, WorkTileLook.SCREEN_SHARE_SAFE.takeIf { state.mode.screenShareSafe }
                    ?: TileGlance.WAITING_FOR_PHONE, glance.away)
            val sleep = vitals.sleepMinutes?.takeIf { it > 0 }?.let { "${it / 60}h" + (it % 60).toString().padStart(2, '0') }
            val steps = vitals.steps?.takeIf { it >= 0 }?.let { NumberFormat.getIntegerInstance(Locale.US).format(it) }
            val measured = vitals.measuredAt
            val stepsAt = if (steps != null && measured != null && glance.now.toEpochMilli() - measured > STEPS_AGE_MS) {
                "at " + TileGlance.time(measured, glance.zone)
            } else {
                null
            }
            return VitalsTileLook(sleep, steps, stepsAt, recoveryWords(vitals.recoveryLevel), null, glance.away)
        }

        /** The verdict's words (Q49), null for none or a key this version doesn't know. */
        fun recoveryWords(level: String?): String? = when (level) {
            WatchRecoveryKeys.BELOW -> "Below usual"
            WatchRecoveryKeys.USUAL -> "Usual"
            WatchRecoveryKeys.BETTER -> "Better than usual"
            else -> null
        }

        /** When the look changes by itself: the steps' time appearing an hour after they were read. */
        fun changesAfter(glance: TileGlance): List<Instant> {
            val measured = glance.today?.state?.vitals?.measuredAt ?: return emptyList()
            return listOf(Instant.ofEpochMilli(measured + STEPS_AGE_MS + 1)).filter { it.isAfter(glance.now) }
        }
    }
}
