package cloud.wafflecommons.pixelbrainreader.domain.homeos

import cloud.wafflecommons.pixelbrainreader.data.local.entity.ChoreEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** 15.0's TN: a chore's room beside its name only where another room has a chore of that name. */
class ChoreNamesTest {

    private val rooms = mapOf("kitchen" to "Kitchen", "bath" to "Bathroom", "hall" to " Hall ")

    private fun chore(id: String, name: String, room: String, archived: Boolean = false) = ChoreEntity(
        id = id, name = name, roomId = room, baseEffort = 10, frequencyDays = 7, lastDoneDate = "", archived = archived
    )

    @Test
    fun `a name two rooms share carries each room, a name of its own shows alone`() {
        val labels = ChoreNames.labels(
            listOf(chore("a", "Vacuum", "kitchen"), chore("b", "Vacuum", "bath"), chore("c", "Dishes", "kitchen")),
            rooms
        )
        assertEquals(mapOf("a" to "Vacuum · Kitchen", "b" to "Vacuum · Bathroom", "c" to "Dishes"), labels)
    }

    @Test
    fun `names match whatever their case and the spaces around them`() {
        val labels = ChoreNames.labels(listOf(chore("a", "vacuum ", "kitchen"), chore("b", " Vacuum", "hall")), rooms)
        assertEquals(mapOf("a" to "vacuum · Kitchen", "b" to "Vacuum · Hall"), labels)
    }

    @Test
    fun `twice in one room, an archived twin or a room without a name adds nothing`() {
        val labels = ChoreNames.labels(
            listOf(
                chore("a", "Plants", "kitchen"), chore("b", "Plants", "kitchen"),
                chore("c", "Windows", "kitchen"), chore("d", "Windows", "bath", archived = true),
                chore("e", "Bins", "gone"), chore("f", "Bins", "bath")
            ),
            rooms
        )
        assertEquals("Plants", labels["a"])
        assertEquals("Plants", labels["b"])
        assertEquals("Windows", labels["c"])
        assertEquals("Bins", labels["e"])
        assertEquals("Bins · Bathroom", labels["f"])
    }
}
