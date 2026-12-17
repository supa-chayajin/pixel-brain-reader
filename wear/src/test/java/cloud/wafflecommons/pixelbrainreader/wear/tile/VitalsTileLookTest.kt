package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchVitals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class VitalsTileLookTest {

    @Test
    fun `last night's sleep, today's steps and the verdict`() {
        val look = VitalsTileLook.of(TileFixtures.glance(TileFixtures.state()))

        assertEquals(VitalsTileLook("7h12", "6,430", stepsAt = null, recovery = "Usual", notice = null, away = null), look)
    }

    @Test
    fun `steps read over an hour ago say when`() {
        val vitals = TileFixtures.vitals.copy(measuredAt = TileFixtures.at(8, 20))

        assertEquals("at 08:20", VitalsTileLook.of(TileFixtures.glance(TileFixtures.state(vitals = vitals))).stepsAt)
    }

    @Test
    fun `a night not measured and no verdict`() {
        val look = VitalsTileLook.of(TileFixtures.glance(TileFixtures.state(vitals = WatchVitals(sleepMinutes = 0, steps = 0))))

        assertNull(look.sleep)
        assertEquals("0", look.steps)
        assertNull(look.recovery)
        assertEquals("1h05", VitalsTileLook.of(TileFixtures.glance(TileFixtures.state(vitals = WatchVitals(sleepMinutes = 65)))).sleep)
    }

    @Test
    fun `the verdict's words, none for a key this version doesn't know`() {
        assertEquals("Below usual", VitalsTileLook.recoveryWords("below"))
        assertEquals("Usual", VitalsTileLook.recoveryWords("usual"))
        assertEquals("Better than usual", VitalsTileLook.recoveryWords("better"))
        assertNull(VitalsTileLook.recoveryWords("great"))
        assertNull(VitalsTileLook.recoveryWords(null))
    }

    @Test
    fun `screen-share safe, no vitals yet, and never a day's old figures`() {
        val safe = TileFixtures.state(mode = TileFixtures.modes.copy(screenShareSafe = true), vitals = null)
        assertEquals(WorkTileLook.SCREEN_SHARE_SAFE, VitalsTileLook.of(TileFixtures.glance(safe)).notice)

        assertEquals(TileGlance.WAITING_FOR_PHONE, VitalsTileLook.of(TileFixtures.glance(TileFixtures.state(vitals = null))).notice)

        val yesterday = VitalsTileLook.of(TileFixtures.glance(TileFixtures.state(day = "2026-12-16")))
        assertNull(yesterday.steps)
        assertEquals(TileGlance.WAITING_FOR_PHONE, yesterday.notice)
    }

    @Test
    fun `the steps' time appears by itself an hour after they were read`() {
        val glance = TileFixtures.glance(TileFixtures.state())

        assertEquals(listOf(Instant.ofEpochMilli(TileFixtures.at(10, 30) + 1)), VitalsTileLook.changesAfter(glance))
        val old = TileFixtures.state(vitals = TileFixtures.vitals.copy(measuredAt = TileFixtures.at(8, 0)))
        assertEquals(emptyList<Instant>(), VitalsTileLook.changesAfter(TileFixtures.glance(old)))
    }
}
