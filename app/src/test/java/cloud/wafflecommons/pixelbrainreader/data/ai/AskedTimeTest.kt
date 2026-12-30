package cloud.wafflecommons.pixelbrainreader.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The month a question about a place names (15.1's CM): read in both languages, and never where none is asked. */
class AskedTimeTest {

    private val today = LocalDate.of(2026, 12, 29)

    private fun read(question: String, on: LocalDate = today) = AskedTime.of(question, on)

    @Test
    fun `a month, wherever the question says it, is the latest one begun`() {
        val march = AskedTime(2026, 3)
        listOf(
            "What did I do in Lyon in March?", "What did I do in March in Lyon?", "In March, what did I do in Lyon?",
            "How did I feel in Lyon at the end of March?", "How did I feel in Lyon in early March?", "What did I do in Lyon last March?",
            "What did I do in Lyon on March 3rd?", "What did I do in Lyon on March 3?", "What did I do in Lyon on the 3rd of March?",
            "Qu'est-ce que j'ai fait à Lyon en mars ?", "En mars, j'ai fait quoi à Lyon ?", "Mes journées à Lyon au mois de mars",
            "J'ai fait quoi à Lyon en mars dernier ?", "J'ai fait quoi à Lyon à la mi-mars ?", "J'ai fait quoi à Lyon fin mars ?",
            "J'ai fait quoi à Lyon le 3 mars ?", "J'ai fait quoi à Lyon du 3 au 10 mars ?", "Mes journées à Lyon, mars 2026",
            "What did I do in Lyon the first week of March?", "What did I do in Lyon on the last weekend of March?",
            "J'ai fait quoi à Lyon la première semaine de mars ?", "J'ai fait quoi à Lyon le dernier week-end de mars ?",
            "Les premiers jours de mars à Lyon"
        ).forEach { assertEquals(it, march, read(it)) }

        assertEquals("accents aside", AskedTime(2026, 8), read("J'ai fait quoi à Lyon début août ?"))
        assertEquals("d'avril", AskedTime(2026, 4), read("Mes journées à Lyon au mois d'avril"))
        assertEquals("this month's own name", AskedTime(2026, 12), read("J'ai fait quoi à Lyon en décembre ?"))
        assertEquals("not begun this year", AskedTime(2026, 3), read("What did I do in Lyon in March?", LocalDate.of(2027, 1, 4)))
        assertEquals("last, asked in its own month", AskedTime(2025, 12), read("What did I do in Lyon last December?"))
        assertEquals("dernier, asked in its own month", AskedTime(2025, 12), read("J'ai fait quoi à Lyon en décembre dernier ?"))
    }

    @Test
    fun `its year when the question says one`() {
        listOf(
            "What did I do in Lyon in March 2025?", "What did I do in Lyon in March of 2025?", "What did I do in Lyon in March last year?",
            "J'ai fait quoi à Lyon en mars 2025 ?", "J'ai fait quoi à Lyon en mars l'an dernier ?", "J'ai fait quoi à Lyon en mars de l'année dernière ?"
        ).forEach { assertEquals(it, AskedTime(2025, 3), read(it)) }

        listOf("What did I do in Lyon in 2025?", "What did I do in Lyon last year?", "J'ai fait quoi à Lyon en 2025 ?", "J'ai fait quoi à Lyon l'année dernière ?")
            .forEach { assertEquals(it, AskedTime(2025), read(it)) }
        assertEquals(AskedTime(2026), read("J'ai fait quoi à Lyon cette année ?"))

        assertEquals(AskedTime(2024, 3), read("J'ai fait quoi à Lyon en mars il y a deux ans ?"))
        assertEquals(AskedTime(2024, 3), read("What did I do in Lyon in March, two years ago?"))
        assertEquals(AskedTime(2025), read("What did I do in Lyon a year ago?"))
        assertEquals(AskedTime(2023), read("J'étais où à Lyon il y a 3 ans ?"))
    }

    @Test
    fun `the last month and this one, by the calendar`() {
        for (question in listOf("What did I do in Lyon last month?", "J'ai fait quoi à Lyon le mois dernier ?", "J'étais où à Lyon le mois passé ?")) {
            assertEquals(question, AskedTime(2026, 11), read(question))
            assertEquals(question, AskedTime(2025, 12), read(question, LocalDate.of(2026, 1, 15)))
        }
        for (question in listOf("What did I do in Lyon this month?", "J'ai fait quoi à Lyon ce mois-ci ?")) assertEquals(question, AskedTime(2026, 12), read(question))
    }

    @Test
    fun `a span, two months or two years name no single month`() {
        listOf(
            "What did I do in Lyon since March?", "J'ai fait quoi à Lyon depuis la première semaine de mars ?", "What did I do in Lyon before March?",
            "What did I do in Lyon between March and May?", "What did I do in Lyon between the second half of March and May?",
            "What did I do in Lyon in March and the first week of April?", "J'ai fait quoi à Lyon avant les premiers jours de mars ?",
            "What did I do in Lyon from March to May?", "What did I do in Lyon in March and April?", "What did I do in Lyon in March, April and May?",
            "What did I do in Lyon in March 2025 and 2026?", "J'ai fait quoi à Lyon depuis mars ?", "J'ai fait quoi à Lyon dès mars ?",
            "J'ai fait quoi à Lyon à partir du 3 mars ?", "J'ai fait quoi à Lyon de mars à mai ?", "J'ai fait quoi à Lyon en mars ou en avril ?"
        ).forEach { assertNull(it, read(it)) }
    }

    @Test
    fun `a verb, a name, a stay or no time at all is no month`() {
        listOf(
            "What did I do in Lyon?", "J'ai fait quoi à Lyon ?", "What did I do in Lyon last night?", "J'ai fait quoi à Lyon il y a deux jours ?",
            "What did I eat in Lyon that may have made me sick?", "What did I eat in Lyon, this may have been bad", "What did I think of the march in Lyon?",
            "What did I do in June's flat in Lyon?", "What did I do with April in Lyon?", "J'ai mangé un Mars à Lyon ?",
            "How was my last month in Lyon?", "C'était comment mon dernier mois à Lyon ?", "How was my last year in Lyon?"
        ).forEach { assertNull(it, read(it)) }
    }

    @Test
    fun `it holds its days, and is said in both languages`() {
        val march = AskedTime(2026, 3)
        assertTrue(LocalDate.of(2026, 3, 1) in march && LocalDate.of(2026, 3, 31) in march)
        assertFalse(LocalDate.of(2025, 3, 1) in march || LocalDate.of(2026, 4, 1) in march)
        assertEquals(LocalDate.of(2026, 3, 1), march.first)
        assertEquals("en mars 2026", march.inFrench())
        assertEquals("March 2026", march.inEnglish())

        val year = AskedTime(2025)
        assertTrue(LocalDate.of(2025, 1, 1) in year && LocalDate.of(2025, 12, 31) in year)
        assertFalse(LocalDate.of(2026, 1, 1) in year)
        assertEquals(LocalDate.of(2025, 1, 1), year.first)
        assertEquals("en 2025", year.inFrench())
        assertEquals("2025", year.inEnglish())
    }
}
