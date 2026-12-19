package cloud.wafflecommons.pixelbrainreader.data.brainmap

/**
 * Find a note on the brain map (15.0's BM): the titles holding every word typed, accents and case
 * aside, best first.
 */
object MapSearch {

    /** The matches offered as chips under the search field. */
    const val CHIPS = 5

    /**
     * The indices of [titles] (folded by [ClusterNames.fold]) holding every word of [query]: a title
     * starting with the query first, then one with a word starting with its first word, then the
     * rest; shorter titles first, then A to Z.
     */
    fun find(query: String, titles: List<String>): List<Int> {
        val words = ClusterNames.fold(query).split(' ', '\t', '\n').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val phrase = words.joinToString(" ")
        val found = titles.indices.filter { i -> words.all { titles[i].contains(it) } }
        // Each title ranked once, not at every comparison the sort makes (typed into, on the main thread).
        val ranks = IntArray(titles.size)
        for (i in found) ranks[i] = rank(titles[i], phrase, words[0])
        return found.sortedWith(compareBy<Int>({ ranks[it] }, { titles[it].length }, { titles[it] }, { it }))
    }

    private fun rank(title: String, phrase: String, first: String): Int = when {
        title.startsWith(phrase) -> 0
        startsAWord(title, first) -> 1
        else -> 2
    }

    private fun startsAWord(title: String, word: String): Boolean {
        var from = 0
        while (true) {
            val at = title.indexOf(word, from)
            if (at < 0) return false
            if (at == 0 || !Character.isLetterOrDigit(title.codePointBefore(at))) return true
            from = at + 1
        }
    }
}
