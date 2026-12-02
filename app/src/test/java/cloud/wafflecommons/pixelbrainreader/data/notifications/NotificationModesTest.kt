package cloud.wafflecommons.pixelbrainreader.data.notifications

import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 13.6 (WM3): the notifications each mode shows. */
class NotificationModesTest {

    private val every = ContextMode.entries.toSet()

    @Test
    fun `every notification shows in every mode by default, but Focus done in Off`() {
        NotificationModes.KEYS.filterNot { it == NotificationModes.FOCUS_DONE }.forEach { key ->
            assertEquals(key, every, NotificationModes.shownIn(emptyMap(), key))
        }
        assertEquals(setOf(ContextMode.WORK, ContextMode.PERSONAL), NotificationModes.shownIn(emptyMap(), NotificationModes.FOCUS_DONE))
        assertFalse(NotificationModes.shows(emptyMap(), NotificationModes.FOCUS_DONE, ContextMode.OFF))
        assertTrue(NotificationModes.shows(emptyMap(), NotificationModes.STILL_PLAYING, ContextMode.OFF))
    }

    @Test
    fun `a choice is kept until it equals the default again`() {
        var stored = NotificationModes.withShownIn(emptyMap(), NotificationModes.CHECK_IN, setOf(ContextMode.PERSONAL))
        assertEquals(setOf(ContextMode.PERSONAL), NotificationModes.shownIn(stored, NotificationModes.CHECK_IN))
        assertFalse(NotificationModes.shows(stored, NotificationModes.CHECK_IN, ContextMode.WORK))

        stored = NotificationModes.withShownIn(stored, NotificationModes.FOCUS_DONE, every)
        assertTrue(NotificationModes.shows(stored, NotificationModes.FOCUS_DONE, ContextMode.OFF))

        stored = NotificationModes.withShownIn(stored, NotificationModes.CHECK_IN, every)
        stored = NotificationModes.withShownIn(stored, NotificationModes.FOCUS_DONE, setOf(ContextMode.WORK, ContextMode.PERSONAL))
        assertTrue(stored.isEmpty())
    }

    @Test
    fun `the stored choices round-trip, and what can't be read falls back to the defaults`() {
        val stored = NotificationModes.withShownIn(emptyMap(), NotificationModes.REVIEWS, setOf(ContextMode.WORK, ContextMode.OFF))

        assertEquals(stored, NotificationModes.decode(NotificationModes.encode(stored)))
        assertTrue(NotificationModes.decode(null).isEmpty())
        assertTrue(NotificationModes.decode("not json").isEmpty())
        // A mode this version doesn't know is dropped; a key it doesn't know is kept.
        assertEquals(
            mapOf("chores" to setOf(ContextMode.WORK), "later_key" to setOf(ContextMode.OFF)),
            NotificationModes.decode("""{"chores":["WORK","HOLIDAY"],"later_key":["OFF"]}""")
        )
        // Hidden in every mode is a choice too.
        assertEquals(mapOf("chores" to emptySet<ContextMode>()), NotificationModes.decode("""{"chores":[]}"""))
    }
}
