package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry

/**
 * What a set of check-ins says on the Mood Meter (v14, MM5): how many fall in each quadrant and at each
 * energy, a day's quadrant (the owner's Q19) and the words a day named most. Pure: the day card, Daily's
 * face, Days like this and Wrapped all count through it, so they agree.
 *
 * A check-in's quadrant is the one the screens show ([MoodMeter.quadrantOf]): derived from its face and
 * energy, else its pick while that is still a candidate; a key this version doesn't know counts as none.
 */
object MoodMix {

    /**
     * How many of [checkIns] check-ins fall in each quadrant and at each energy. A quadrant or an energy
     * no check-in holds is absent from its map; a check-in without one counts only in [checkIns].
     */
    data class Mix(
        val quadrants: Map<MoodQuadrant, Int>,
        val energies: Map<MoodEnergy, Int>,
        val checkIns: Int
    ) {
        /** Check-ins that have a quadrant. */
        val placed: Int get() = quadrants.values.sum()

        /** Check-ins that have an energy. */
        val withEnergy: Int get() = energies.values.sum()

        /** The quadrants at least one check-in falls in, most first; a tie in the Meter's order (Charged, Calm, Tense, Drained). */
        val ranked: List<Pair<MoodQuadrant, Int>>
            get() = MoodQuadrant.entries.mapNotNull { q -> quadrants[q]?.let { q to it } }.sortedByDescending { it.second }

        /** The energies at least one check-in has, low to high. */
        val energyRanked: List<Pair<MoodEnergy, Int>>
            get() = MoodEnergy.entries.mapNotNull { e -> energies[e]?.let { e to it } }

        companion object {
            val EMPTY = Mix(emptyMap(), emptyMap(), 0)
        }
    }

    /** The mix of [entries], whatever their order or days. */
    fun of(entries: List<MoodEntry>): Mix {
        if (entries.isEmpty()) return Mix.EMPTY
        val quadrants = entries.mapNotNull { MoodMeter.quadrantOf(it) }.groupingBy { it }.eachCount()
        val energies = entries.mapNotNull { MoodEnergy.fromKey(it.energy) }.groupingBy { it }.eachCount()
        return Mix(quadrants, energies, entries.size)
    }

    /**
     * A day's quadrant (Q19): the one most of its check-ins fall in; a tie goes to the one the latest of
     * the tied check-ins holds. Null when none has a quadrant. [entries] are one day's, in any order: the
     * latest is the last by time, then by place in the day file ([chronological]).
     */
    fun dominant(entries: List<MoodEntry>): MoodQuadrant? {
        val placed = chronological(entries).mapNotNull { entry -> MoodMeter.quadrantOf(entry) }
        if (placed.isEmpty()) return null
        val counts = placed.groupingBy { it }.eachCount()
        val most = counts.values.max()
        return placed.last { counts[it] == most }
    }

    /**
     * The words a day's check-ins named most (Q19: beside the day's top tags), as keys (every word named,
     * a typed one's included: 15.0's MW), each counted once per check-in; most first, a tie going to the word named latest, and two named
     * last by the same check-in in that check-in's order. At most [max].
     */
    fun topWords(entries: List<MoodEntry>, max: Int = TOP_WORDS): List<String> {
        if (max <= 0) return emptyList()
        val counts = HashMap<String, Int>()
        // Where each word was named last: the check-in's place oldest first, then the word's place in it.
        val lastNamed = HashMap<String, Pair<Int, Int>>()
        chronological(entries).forEachIndexed { order, entry ->
            entry.feelings.mapNotNull { MeterWords.key(it).takeIf(String::isNotEmpty) }.distinct().forEachIndexed { place, key ->
                counts[key] = (counts[key] ?: 0) + 1
                lastNamed[key] = order to place
            }
        }
        return counts.keys
            .sortedWith(
                compareByDescending<String> { counts.getValue(it) }
                    .thenByDescending { lastNamed.getValue(it).first }
                    .thenBy { lastNamed.getValue(it).second }
            )
            .take(max)
    }

    /** One day's check-ins oldest first: by time ("HH:mm"), then by place in the day file (a new one, -1, last). */
    fun chronological(entries: List<MoodEntry>): List<MoodEntry> =
        entries.withIndex()
            .sortedWith(
                compareBy<IndexedValue<MoodEntry>> { it.value.time }
                    .thenBy { if (it.value.position < 0) Int.MAX_VALUE else it.value.position }
                    .thenBy { it.index }
            )
            .map { it.value }

    /** How many words Daily's and the reader's header show beside the top tags (Q19). */
    const val TOP_WORDS = 3
}
