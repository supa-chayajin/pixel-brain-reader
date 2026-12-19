package cloud.wafflecommons.pixelbrainreader.data.places

import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyChild
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodySchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlaceRulesTest {

    private val now = 1_800_000_000_000L
    private val allowed = PlaceRules.Conditions(
        switchedOn = true, writingPhone = true, permission = true, foreground = true, today = true,
        mode = ContextMode.PERSONAL, childDay = false, homeSet = true, lastLookMillis = 0L, nowMillis = now
    )

    @Test
    fun `the phone looks only when every rule allows it`() {
        assertEquals(PlaceRules.Decision.LOOK, PlaceRules.decide(allowed))
        assertEquals(PlaceRules.Decision.LOOK, PlaceRules.decide(allowed.copy(mode = ContextMode.OFF)))
        assertEquals(PlaceRules.Decision.OFF, PlaceRules.decide(allowed.copy(switchedOn = false)))
        assertEquals(PlaceRules.Decision.NOT_THE_PHONE, PlaceRules.decide(allowed.copy(writingPhone = false)))
        assertEquals(PlaceRules.Decision.NO_PERMISSION, PlaceRules.decide(allowed.copy(permission = false)))
        assertEquals(PlaceRules.Decision.NOT_ON_SCREEN, PlaceRules.decide(allowed.copy(foreground = false)))
        assertEquals(PlaceRules.Decision.NOT_TODAY, PlaceRules.decide(allowed.copy(today = false)))
        assertEquals(PlaceRules.Decision.WORK, PlaceRules.decide(allowed.copy(mode = ContextMode.WORK)))
        assertEquals(PlaceRules.Decision.CHILD_DAY, PlaceRules.decide(allowed.copy(childDay = true)))
        assertEquals(PlaceRules.Decision.NO_HOME, PlaceRules.decide(allowed.copy(homeSet = false)))
    }

    @Test
    fun `a mode that can't be read counts as Work`() {
        assertEquals(PlaceRules.Decision.WORK, PlaceRules.decide(allowed.copy(mode = null)))
    }

    @Test
    fun `a look waits 15 minutes after the last, and a clock set back doesn't hold it`() {
        val gap = PlaceRules.LOOK_GAP_MS
        assertEquals(PlaceRules.Decision.TOO_SOON, PlaceRules.decide(allowed.copy(lastLookMillis = now - gap + 1)))
        assertEquals(PlaceRules.Decision.LOOK, PlaceRules.decide(allowed.copy(lastLookMillis = now - gap)))
        assertTrue(PlaceRules.lookDue(lastLookMillis = now + 60_000, nowMillis = now))
        assertTrue(PlaceRules.lookDue(lastLookMillis = 0L, nowMillis = now))
    }

    @Test
    fun `a day with the child is one the child wakes up or sleeps at home`() {
        // Home the nights of 7 to 13 December, away the 14th to the 20th, home again from the 21st.
        val custody = CustodySchedule(
            enabled = true,
            children = listOf(CustodyChild(id = "a1b2c3d4", start = "2026-12-07", nights = "11111110000000"))
        )

        assertTrue("woke up at home", PlaceRecorder.childDay(custody, LocalDate.of(2026, 12, 14)))
        assertFalse(PlaceRecorder.childDay(custody, LocalDate.of(2026, 12, 15)))
        assertFalse(PlaceRecorder.childDay(custody, LocalDate.of(2026, 12, 20)))
        assertTrue("sleeps at home", PlaceRecorder.childDay(custody, LocalDate.of(2026, 12, 21)))
        assertFalse("the calendar off", PlaceRecorder.childDay(custody.copy(enabled = false), LocalDate.of(2026, 12, 14)))
    }

    @Test
    fun `the home zone reaches 300 m, widened by both fixes' uncertainty`() {
        val home = HomeSpot(49.4431, 1.0993)
        // About 450 m north.
        val near = PlaceFix(49.4471, 1.0993, accuracyMeters = 20f)

        assertFalse(HomeZone.mayBeHome(home, near))
        assertTrue(HomeZone.mayBeHome(home, near.copy(accuracyMeters = 200f)))
        assertTrue(HomeZone.mayBeHome(home.copy(accuracyMeters = 200f), near))
        assertTrue("an uncertainty that isn't a number is home", HomeZone.mayBeHome(home, near.copy(accuracyMeters = Float.NaN)))
        assertTrue(HomeZone.mayBeHome(home, PlaceFix(49.4440, 1.0990, 10f)))
    }

    @Test
    fun `distances are great-circle metres`() {
        // Rouen to Paris, about 112 km.
        val d = HomeZone.distanceMeters(49.4431, 1.0993, 48.8566, 2.3522)
        assertTrue(d in 110_000.0..114_000.0)
        assertEquals(0.0, HomeZone.distanceMeters(1.0, 2.0, 1.0, 2.0), 1e-6)
    }

    @Test
    fun `a name is the city, and its neighbourhood with the precise grant`() {
        val parts = PlaceParts(locality = "Rouen", subLocality = "Rive Gauche", adminArea = "Normandie", thoroughfare = "Rue Lafayette")

        assertEquals("Rouen · Rive Gauche", PlaceName.of(parts, precise = true))
        assertEquals("Rouen", PlaceName.of(parts, precise = false))
    }

    @Test
    fun `a name never carries a street, a number or a neighbourhood repeating the city`() {
        assertEquals("Paris", PlaceName.of(PlaceParts(locality = "Paris", subLocality = "Paris"), precise = true))
        assertEquals("Paris", PlaceName.of(PlaceParts(locality = "Paris", subLocality = "Rue de Rivoli", thoroughfare = "Rue de Rivoli"), precise = true))
        assertEquals("Paris", PlaceName.of(PlaceParts(locality = "Paris", subLocality = "12 bis"), precise = true))
        assertEquals("Seine-Maritime", PlaceName.of(PlaceParts(locality = "76000", subAdminArea = "Seine-Maritime"), precise = true))
    }

    @Test
    fun `without a city the name falls back to the area, then the country, then nothing`() {
        assertEquals("Seine-Maritime", PlaceName.of(PlaceParts(subAdminArea = "Seine-Maritime", adminArea = "Normandie"), precise = true))
        assertEquals("Japon", PlaceName.of(PlaceParts(countryName = "Japon"), precise = true))
        assertNull(PlaceName.of(PlaceParts(thoroughfare = "Rue Lafayette"), precise = true))
        assertNull(PlaceName.of(PlaceParts(locality = "  "), precise = true))
    }
}
