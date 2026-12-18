package cloud.wafflecommons.pixelbrainreader.domain.homeos

import cloud.wafflecommons.pixelbrainreader.data.local.entity.ChoreEntity

/**
 * A chore's name where it shows away from its room's list (15.0's TN, 14.1's H12): the Chores widget
 * and the chores reminder, on the phone and the watch. A name that a chore of another room shares
 * (case and spaces aside, archived chores left out) carries its room, "Vacuum · Kitchen"; any other
 * shows alone, as on the Chores screen, where each room lists its own.
 */
object ChoreNames {

    /** Chore id → the name to show, for every chore of [chores], with [roomNames] (room id → name). */
    fun labels(chores: List<ChoreEntity>, roomNames: Map<String, String>): Map<String, String> {
        val roomsOfName = chores.filter { !it.archived }
            .groupBy { key(it.name) }
            .mapValues { (_, same) -> same.map { it.roomId }.toSet() }
        return chores.associate { chore ->
            val name = chore.name.trim()
            val room = roomNames[chore.roomId]?.trim().orEmpty()
            val shared = (roomsOfName[key(chore.name)]?.size ?: 0) > 1
            chore.id to if (shared && room.isNotEmpty()) "$name · $room" else name
        }
    }

    private fun key(name: String): String = name.trim().lowercase()
}
