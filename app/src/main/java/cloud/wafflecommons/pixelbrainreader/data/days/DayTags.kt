package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodTagBook
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagCategories
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagIcons

/**
 * The mood tags a day keeps in Days like this (13.6, SB4, the owner's answer of 2026-12-02): the People
 * tags stay out, as the Mood pages never compare them (13.5, MD11). So the day's document, its line in
 * Daily and the reader, and the chat's context never name who the day was spent with. Pure.
 */
object DayTags {

    /**
     * [tags] (as the tag book names them) without the People ones: a tag's category as chosen, else the
     * guess from the icon it shows ([MoodTagCategories.of]); an old name no tag answers to, the guess
     * from the icon it would show.
     */
    fun withoutPeople(tags: List<String>, book: MoodTagBook): List<String> =
        tags.filterNot { name -> categoryOf(name, book) == MoodTagCategory.PEOPLE }

    private fun categoryOf(name: String, book: MoodTagBook): MoodTagCategory =
        book.tagFor(name)?.let(MoodTagCategories::of) ?: MoodTagCategories.guess(MoodTagIcons.defaultKeyFor(name))
}
