package cloud.wafflecommons.pixelbrainreader.data.ai

import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * The month a question about a place names (15.1's CM, the owner's answer of 2026-12-29), or the year when it
 * names no month: only its days answer then.
 */
data class AskedTime(val year: Int, val month: Int? = null) {

    /** Its first day. */
    val first: LocalDate get() = LocalDate.of(year, month ?: 1, 1)

    operator fun contains(day: LocalDate): Boolean = day.year == year && (month == null || day.monthValue == month)

    /** As a French sentence says it: "en mars 2026", "en 2025". */
    fun inFrench(): String = "en " + words(Locale.FRENCH)

    /** As the screen says it: "March 2026", "2025". */
    fun inEnglish(): String = words(Locale.ENGLISH)

    private fun words(locale: Locale): String =
        if (month == null) "$year" else Month.of(month).getDisplayName(TextStyle.FULL, locale) + " $year"

    /**
     * Reads the time off a question, in French or in English, on its folded text ([PlaceQuestion.fold]): "en
     * mars", "au mois d'avril", "fin mai 2025", "le 3 mars" (its month), "mars dernier", "le mois dernier", "in
     * March", "last May", "on March 3rd", "this month", "en 2025", "last year". A month alone is the latest one
     * already begun. "March" and "may" are verbs too, so a month counts only after a word that dates it, or
     * before a day or a year. A span ("since March", "de mars à mai", "in April or May") is no month: null, as
     * when nothing is named. Boundaries are explicit, so the JVM's tests and Android's ICU engine agree. Pure.
     */
    companion object {

        private val MONTHS = mapOf(
            "janvier" to 1, "fevrier" to 2, "mars" to 3, "avril" to 4, "mai" to 5, "juin" to 6, "juillet" to 7,
            "aout" to 8, "septembre" to 9, "octobre" to 10, "novembre" to 11, "decembre" to 12,
            "january" to 1, "february" to 2, "march" to 3, "april" to 4, "may" to 5, "june" to 6, "july" to 7,
            "august" to 8, "september" to 9, "october" to 10, "november" to 11, "december" to 12
        )

        private const val B = "(?<![\\p{L}\\p{N}])"
        private const val E = "(?![\\p{L}\\p{N}])"

        /** A month's name: never someone's ("in June's flat"), nor the verb ("this may have been"). */
        private val MONTH = "(" + MONTHS.keys.sortedByDescending { it.length }
            .joinToString("|") { if (it == "may") "may(?! (?:be|have|not|well)$E)" else it } + ")$E(?!'s$E)"
        private const val YEAR = "((?:19|20)[0-9]{2})$E"
        private const val DAY = "[0-3]?[0-9]"
        private const val TH = "(?:st|nd|rd|th|er)"
        private const val PART_EN = "(?:month|start|beginning|middle|end|rest|(?:first|second) half) of"
        private const val PART_FR = "(?:mois|debut|milieu|fin|courant|moitie) (?:de |d')"

        /** Each way to name one month; its name is each pattern's one group. */
        private val NAMED = listOf(
            "$B(?:(?:in|during|throughout|this|last|early|late|mid|$PART_EN|en|pendant|durant|courant|debut|milieu|fin|mi) |$PART_FR)$MONTH",
            "$B$DAY$TH?(?: of| de)? $MONTH",
            "$B(?:on )$MONTH (?:the )?$DAY$TH?$E",
            "$B$MONTH (?:the )?$DAY$TH$E",
            "$B$MONTH,? (?:of |de )?(?:$YEAR|dernier$E|passe$E|last year$E|(?:de )?l'(?:an|annee) (?:derniere?|passee?)$E)"
        ).map(::Regex)

        /** A span around a month: since, before, until, from… */
        private val AROUND = Regex(
            "$B(?:since|before|after|until|till|from|between|by|depuis|avant|apres|jusqu'en|jusqu'a|jusqu'au|entre|des|a partir d[eu]) " +
                "(?:(?:the|early|late|mid|last|this|le|la|debut|milieu|fin|mi) ){0,2}(?:$PART_EN |$PART_FR)?(?:$DAY$TH?(?: of)? )?$MONTH"
        )

        /** Two months in a row: "from March to May", "en avril ou en mai". */
        private val SEVERAL = Regex(
            "$B$MONTH(?:,? $YEAR)?(?:,|,? (?:to|through|until|till|and|or|then|et|ou|a|au|jusqu'en|jusqu'a|jusqu'au|puis)) " +
                "(?:(?:in|the|early|late|mid|en|le|la|debut|milieu|fin|mi) ){0,2}(?:$DAY$TH?(?: of)? )?$MONTH"
        )

        private val ANY_YEAR = Regex("$B$YEAR")
        private val IN_YEAR = Regex("$B(?:in|during|throughout|en|pendant|durant|courant|annee|year) $YEAR")
        private val LAST_YEAR = Regex("$B(?<!(?:my|our|the|that|past) )last year$E|${B}l'(?:an|annee) (?:derniere?|passee?)$E")
        private val THIS_YEAR = Regex("$B(?:this year|cette annee)$E")
        private val LAST_MONTH = Regex("$B(?<!(?:my|our|the|that|past) )last month$E|$B(?:le|du|au) mois (?:dernier|passe)$E")
        private val THIS_MONTH = Regex("$B(?:this month|ce mois(?: ci)?)$E(?! d(?:e |'))")

        /** "Last March", asked in March, is the year before's. */
        private val LAST_ONE = Regex("$B(?:last $MONTH|$MONTH (?:dernier|passe)$E)")

        /** The time [question] names on [today], or null: none, or no single month. */
        fun of(question: String, today: LocalDate): AskedTime? {
            val text = PlaceQuestion.fold(question)
            if (AROUND.containsMatchIn(text) || SEVERAL.containsMatchIn(text)) return null
            val years = ANY_YEAR.findAll(text).map { it.groupValues[1].toInt() }.toSet()
            if (years.size > 1) return null
            val year = years.firstOrNull() ?: when {
                LAST_YEAR.containsMatchIn(text) -> today.year - 1
                THIS_YEAR.containsMatchIn(text) -> today.year
                else -> null
            }
            val months = NAMED.flatMap { it.findAll(text) }.mapNotNull { MONTHS[it.groupValues[1]] }.toSet()
            return when {
                months.size > 1 -> null
                months.isNotEmpty() -> {
                    val month = months.first()
                    val begun = if (LAST_ONE.containsMatchIn(text)) month < today.monthValue else month <= today.monthValue
                    AskedTime(year ?: if (begun) today.year else today.year - 1, month)
                }
                LAST_MONTH.containsMatchIn(text) -> YearMonth.from(today).minusMonths(1).let { AskedTime(it.year, it.monthValue) }
                THIS_MONTH.containsMatchIn(text) -> AskedTime(today.year, today.monthValue)
                years.isNotEmpty() -> year?.takeIf { IN_YEAR.containsMatchIn(text) }?.let { AskedTime(it) }
                else -> year?.let { AskedTime(it) }
            }
        }
    }
}
