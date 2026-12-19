package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Chat's place questions (15.0's EC, the owner's R44): which questions name a place, and what Nano reads. */
class PlaceQuestionTest {

    private val d1 = LocalDate.of(2026, 3, 1)
    private val d2 = LocalDate.of(2026, 4, 2)
    private val d3 = LocalDate.of(2026, 5, 3)
    private val known = mapOf(
        d1 to listOf("Tokyo · Shibuya"),
        d2 to listOf("Lyon · Saint-Jean", "Le Mans"),
        d3 to listOf("Tokyo", "Montréal", "Paris · Le Marais")
    )

    @Test
    fun `a place the notes list, after a word that puts someone there, in English or French`() {
        assertEquals(PlaceQuestion.Match("Tokyo", listOf(d3, d1), mapOf(d3 to known.getValue(d3), d1 to known.getValue(d1))),
            PlaceQuestion.match("What was I thinking in Tokyo?", known))
        assertEquals("Lyon", PlaceQuestion.match("Qu'est-ce que j'ai fait à Lyon ?", known)?.place)
        // "à" typed without its accent, a city typed in lower case.
        assertEquals("Lyon", PlaceQuestion.match("qu'ai-je pensé a lyon", known)?.place)
        assertEquals("Montréal", PlaceQuestion.match("what did I eat in Montreal?", known)?.place)
        assertEquals(listOf(d2), PlaceQuestion.match("je suis allé où, à Lyon ?", known)?.days)
    }

    @Test
    fun `an article between, a neighbourhood, a hyphen typed as a space`() {
        assertEquals("Le Mans", PlaceQuestion.match("Mes journées au Mans ?", known)?.place)
        assertEquals("Le Mans", PlaceQuestion.match("what did I do at Le Mans?", known)?.place)
        assertEquals("Le Marais", PlaceQuestion.match("What did I do in the Marais?", known)?.place)
        assertEquals("Saint-Jean", PlaceQuestion.match("j'ai fait quoi à saint jean ?", known)?.place)
        assertEquals("Shibuya", PlaceQuestion.match("j'ai eu une idée vers Shibuya", known)?.place)
    }

    @Test
    fun `no cue, an unknown place, or a name inside a longer word is no place question`() {
        assertNull(PlaceQuestion.match("Tokyo is big", known))
        // About my own time, but with no word putting me in Tokyo: the notes.
        assertTrue(PlaceQuestion.aboutOwnTime("What did I think of Tokyo?"))
        assertNull(PlaceQuestion.match("What did I think of Tokyo?", known))
        assertNull(PlaceQuestion.match("What did I do in Berlin?", known))
        assertNull(PlaceQuestion.match("what did I think in Tokyoites' words", known))
        assertNull(PlaceQuestion.match("what was I thinking?", emptyMap()))
        // A name too short to stand for a place.
        assertNull(PlaceQuestion.match("I was in a meeting", mapOf(d1 to listOf("A"))))
    }

    @Test
    fun `only a question about my own time there reads the days, any other asks the notes (R46)`() {
        listOf(
            "What did I do in Tokyo?", "when I was in Tokyo", "Have I been happy in Tokyo?", "What I've seen in Tokyo",
            "my days in Tokyo", "What did we eat in Tokyo?", "How was our trip to Tokyo?",
            "Qu'est-ce que j'ai fait à Tokyo ?", "Qu'ai-je pensé à Tokyo ?", "Quand j'étais à Tokyo",
            "Je suis allée où, à Tokyo ?", "Comment je me sentais à Tokyo ?", "Mes journées à Tokyo",
            "Mon séjour à Tokyo, c'était comment ?",
            "Qu'est-ce qu'on a mangé à Tokyo ?", "Nos dernières vacances à Tokyo", "Qu'avons-nous vu à Tokyo ?"
        ).forEach { assertEquals(it, "Tokyo", PlaceQuestion.match(it, known)?.place) }

        listOf(
            "Who's my dentist in Tokyo?", "Should I book a hotel in Tokyo?", "Where can I eat in Tokyo?",
            "What's on in Tokyo this weekend?", "Should I read the guide in Tokyo?",
            "Quel est mon dentiste à Tokyo ?", "Où manger à Tokyo ?", "Quel temps fait-il à Tokyo ?"
        ).forEach {
            assertFalse(it, PlaceQuestion.aboutOwnTime(it))
            assertNull(it, PlaceQuestion.match(it, known))
        }
    }

    @Test
    fun `the place must be where my own time was, never a fact, a note about it or a stay to come (R46)`() {
        listOf(
            // A possessive on another word, a clause about someone else, an errand.
            "When is my visit to the dentist in Tokyo?", "Who's my life coach in Tokyo?",
            "Quand est ma visite chez le dentiste à Lyon ?", "Quel est mon temps de trajet à Lyon ?",
            "I was wondering who my dentist is in Tokyo", "Did I book a hotel in Tokyo?", "Have I got an appointment in Tokyo?",
            "What's the phone number of the guy I met at the meetup in Tokyo?", "Where was that bakery I saw recommended in the Marais?",
            // What I wrote about a place.
            "Qu'est-ce que j'ai noté sur Lyon ?", "Qu'ai-je écrit sur Tokyo ?", "Sur Lyon, qu'est-ce que j'ai noté ?",
            "Est-ce que j'ai fait une fiche sur Shibuya ?",
            "Before I call the agency, can you check what I wrote about the flat we visited in Paris?",
            // A stay to come, advice.
            "Will my trip to Tokyo be fun?", "What should I pack for my trip to Tokyo?",
            "My trip to Tokyo is in April, what did I want to see there?", "Where should we eat on our first night in Shibuya?",
            "Was I invited to the wedding in Le Mans next June?", "Mon prochain séjour à Lyon", "C'est quand mon séjour à Lyon ?",
            "Il fera quel temps pendant mon voyage à Lyon ?", "Nos vacances à Tokyo, il faut réserver quoi en premier ?",
            // A stay told without a past may still be to come.
            "our trip to Tokyo", "mon séjour à Tokyo", "Nos vacances à Tokyo", "Is my trip to Tokyo in April?",
            // Errands and facts beside a past.
            "Was my birthday dinner booked in Tokyo?", "I was asked to book the hotel in Lyon", "My dentist in Tokyo, how was it?",
            // Opening hours are a fact; "on est allés" alone would read the days.
            "Quels étaient les horaires du musée où on est allés à Tokyo ?"
        ).forEach { assertNull(it, PlaceQuestion.match(it, known)) }
    }

    @Test
    fun `an errand, advice, a plan said politely, a price or the weather asks the notes, whatever past is said (R46)`() {
        listOf(
            // Errands: booking, paying, packing, planning, a refund, a parcel, a folder.
            "Help me plan my weekend in Lyon", "Did I book my trip to Tokyo?", "Have I booked my stay in Lyon?",
            "Est-ce que j'ai réservé mon séjour à Lyon ?", "Ai-je annulé mon voyage à Lyon ?", "Organise mon séjour à Lyon",
            "My trip to Tokyo: what do I need to pack?", "Mon voyage à Tokyo, je dois prendre quoi ?",
            "Was the Lyon trip booked?", "Was the Lyon trip cancelled?", "Did the Lyon trip get approved?",
            "Lyon — have I been reimbursed?", "Did I get the parcel from Lyon?", "What did I put in the Tokyo folder?",
            // Advice, a plan or a present said politely in a past, an intention, a duty.
            "I was looking for a hotel in Lyon", "I was wondering about good hotels near Shibuya",
            "I was planning a trip to Tokyo, any tips?", "I was thinking of going back to Lyon, is it worth it?",
            "We were thinking of moving to Lyon", "I was looking at flats in Lyon, which neighbourhood is best?",
            "Paris: I was looking for a good restaurant", "Tokyo, was I supposed to bring a gift?", "I was offered a job in Lyon",
            "Je cherchais un hôtel à Lyon", "Je cherchais un bon resto à Lyon, tu as des idées ?", "Je regardais les hôtels à Lyon",
            "Je pensais retourner à Lyon cet été, tu en penses quoi ?", "What did I want to see on my trip to Tokyo?",
            // A price, the weather.
            "How much was the hotel we stayed at in Lyon?", "Combien coûtait l'hôtel où on a dormi à Lyon ?",
            "Combien a coûté le resto où on a mangé à Lyon ?", "What's the weather like during my trip to Tokyo?",
            "Quel temps fait-il pendant mon séjour à Lyon ?",
            // A stay to come said right after its place, before the past.
            "My trip to Tokyo is soon, what did I want to see there?", "My trip to Tokyo starts Monday, what did I want to see there?",
            "Mon voyage à Tokyo commence lundi, j'avais noté quoi ?", "Mon séjour à Lyon est samedi, qu'est-ce que j'avais repéré ?",
            // "Sur" after learning, finding, watching or talking is "about"; a place naming something else.
            "Qu'est-ce que j'ai appris sur Tokyo ?", "J'ai vu un documentaire sur Tokyo", "J'ai trouvé quoi sur Lyon ?",
            "J'ai écouté un podcast sur Tokyo, lequel ?", "On a parlé de quoi sur Lyon ?", "On a bossé sur Lyon ?",
            "What did I add to the Tokyo packing list?", "What did I note from the Lyon call?", "Did I hear back from Lyon?"
        ).forEach { assertNull(it, PlaceQuestion.match(it, known)) }
        // A place naming something else is never where I was, even when another place follows.
        assertTrue(PlaceQuestion.match("What did I eat at the Tokyo restaurant in Paris?", known)?.place != "Tokyo")
    }

    @Test
    fun `my own time is found however it is said (R46)`() {
        mapOf(
            // Agreement, negation, adverbs, reflexives, "en".
            "Qui sont les gens que j'ai rencontrés à Lyon ?" to "Lyon", "Quels musées avons-nous visités à Lyon ?" to "Lyon",
            "Qu'est-ce que je n'ai pas fait à Lyon ?" to "Lyon", "Pourquoi j'ai si mal dormi au Mans ?" to "Le Mans",
            "Est-ce que je me suis bien reposé à Paris pendant la Toussaint ?" to "Paris",
            "La soirée dans le Marais vendredi, j'en ai pensé quoi ?" to "Le Marais",
            // An adjective, a mood, memories, what moved me, a trip named by its place.
            "Raconte-moi mon dernier séjour à Lyon" to "Lyon", "Tell me about my last trip to Tokyo" to "Tokyo",
            "What was my mood in Tokyo?" to "Tokyo", "Humeur à Tokyo ?" to "Tokyo", "What are my best memories from Le Mans?" to "Le Mans",
            "Qu'est-ce qui m'a le plus marqué à Tokyo ?" to "Tokyo", "What surprised me most in Tokyo?" to "Tokyo",
            "How did the Lyon trip go?" to "Lyon", "Le week-end au Mans, ça s'est bien passé ?" to "Le Mans",
            // Someone with me, words between, the place first, what I wrote while there.
            "What did my sister and I do in Paris?" to "Paris", "What did I do with Will in Tokyo?" to "Tokyo",
            "How did I sleep at the flat in the Marais?" to "Le Marais", "À Lyon, qu'est-ce que j'ai fait ?" to "Lyon",
            "What did I write in Tokyo?" to "Tokyo", "Qu'ai-je lu à Lyon ?" to "Lyon",
            "What did I write about the Marais while I was there?" to "Le Marais",
            // A dash or a colon after an opening place, a word between subject and verb, a question word after the participle.
            "Tokyo — what was the best thing I ate there?" to "Tokyo", "Shibuya, the night we all went out: who was with us?" to "Shibuya",
            "That weekend in Le Marais, was I as happy as I remember?" to "Le Marais", "Tokyo, c'était comment niveau moral ?" to "Tokyo",
            "What'd I bring back from Shibuya?" to "Shibuya", "I wasn't stressed the whole time in Le Mans, was I?" to "Le Mans",
            "On a rencontré qui à Lyon ?" to "Lyon",
            // Jet lag is no timetable.
            "Est-ce que j'ai réussi à dormir correctement à Tokyo avec le décalage horaire ?" to "Tokyo",
            // Words after "was I", "sur" as French says it of a city, "with my friends", "last", "ever", a trip told in a past.
            "Why was I sleeping so badly in Tokyo?" to "Tokyo", "Who was I hanging out with in Shibuya?" to "Shibuya",
            "J'étais sur Lyon le mois dernier, j'ai fait quoi ?" to "Lyon", "Qu'est-ce que j'ai fait sur Lyon ?" to "Lyon",
            "Mes journées sur Lyon" to "Lyon", "What did I do with my friends in Lyon?" to "Lyon",
            "Qu'est-ce que j'ai fait avec mes amis à Lyon ?" to "Lyon", "When did I last go to Lyon?" to "Lyon",
            "Have I ever been to Lyon?" to "Lyon", "J'allais où à Lyon le dimanche ?" to "Lyon",
            "Mon dernier séjour à Lyon, c'était comment ?" to "Lyon", "What did we do on the Lyon trip?" to "Lyon"
        ).forEach { (question, place) -> assertEquals(question, place, PlaceQuestion.match(question, known)?.place) }
    }

    @Test
    fun `the longest name found wins`() {
        val cities = mapOf(d1 to listOf("York"), d2 to listOf("New York"))
        assertEquals("New York", PlaceQuestion.match("my week in New York", cities)?.place)
        assertEquals("York", PlaceQuestion.match("my week at York", cities)?.place)
    }

    @Test
    fun `the context heads each day with its places and shares the budget, the prompt is French and ends with the directive`() {
        val match = PlaceQuestion.match("what did I do in Tokyo?", known)!!
        val days = listOf(DayFacts(d3), DayFacts(d1))
        val context = PlaceQuestion.context(match, days, hideHealth = false, budget = 200)!!

        assertTrue(context, context.startsWith("[Journée du dimanche 3 mai 2026 — Tokyo, Montréal, Paris · Le Marais]"))
        assertTrue(context, context.contains("[Journée du dimanche 1 mars 2026 — Tokyo · Shibuya]"))
        assertTrue(context.length <= 200 + 2)
        assertNull(PlaceQuestion.context(match, emptyList(), hideHealth = false))

        val ask = PlaceQuestion.ask("What was I thinking in Tokyo?", "Tokyo")
        assertTrue(ask.startsWith("What was I thinking in Tokyo?"))
        assertTrue(ask.contains("passées à Tokyo"))
        assertTrue(ask.endsWith(AiLanguage.DIRECTIVE))
    }
}
