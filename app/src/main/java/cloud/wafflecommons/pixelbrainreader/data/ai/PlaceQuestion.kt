package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import cloud.wafflecommons.pixelbrainreader.data.places.PlaceName
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/**
 * Chat's place questions (15.0's EC, the owner's R44): "what was I thinking in Tokyo?", "qu'est-ce
 * que j'ai fait à Lyon ?" read the days the daily notes spent in that place. A question is one when
 * it asks about my own time there (the owner's R46, [aboutOwnTime]) and names a place the notes list,
 * a city or a neighbourhood ("Marseille · Le Panier" gives both), right after a word that puts
 * someone there ("in", "at", "à", "en", "au", "dans"…), an article allowed between ("au Mans", "in
 * the Marais"), case, accents and hyphens aside; "who's my dentist in Tokyo?" asks the notes, as
 * before. The boundaries are explicit, so the JVM's tests and Android's ICU engine agree (never `\b`
 * nor `(?U)`). The context and the prompt are French (settled decision #5). Pure.
 */
object PlaceQuestion {

    /** The context's length at most, as the other branches budget it: room left in Nano's window. */
    const val BUDGET_CHARS = 3_000

    /** The days read at most, the latest first. */
    const val MAX_DAYS = 6

    /** A name shorter than this is never matched: too many words would pass for it. */
    private const val MIN_NAME = 2

    /**
     * The place a question names, as the notes write it, the days spent there (the latest first), and
     * each of those days' places.
     */
    data class Match(val place: String, val days: List<LocalDate>, val placesOf: Map<LocalDate, List<String>>)

    private const val B = "(?<![\\p{L}\\p{N}])"
    private const val E = "(?![\\p{L}\\p{N}])"

    /** A word as the folded text writes it ("qu'ai", "rencontres"), and the punctuation that may end it. */
    private const val WORD = "[\\p{L}\\p{N}']+"
    private const val PUNCT = "[,;:]?"

    /**
     * The words that put someone in a place, folded ("à" reads "a", "près de" "pres de"); English and
     * French share no word here but "a", which is also English's article: the place must still be one
     * the notes list.
     */
    private const val CUES =
        "(?:in|at|around|near|to|from|through|visiting|a|en|au|aux|dans|sur|vers|depuis|pres de|du cote de)"

    /** The cues without "sur", which after a verb of writing means "about" ("j'ai noté sur Lyon"). */
    private const val CUES_NOT_ABOUT =
        "(?:in|at|around|near|to|from|through|visiting|a|en|au|aux|dans|vers|depuis|pres de|du cote de)"
    private const val ARTICLE = "(?:(?:the|le|la|les) |l')"
    private val ARTICLES = listOf("the ", "le ", "la ", "les ", "l'")

    private const val EN_SUBJECT = "(?:i|we)"

    /** A word between the subject and the verb: "we all went", "what did we even do". */
    private const val EN_ADVERB = "(?: (?:all|both|also|just|even|ever|really|actually|finally|still|then|first))?"

    /** Writing, reading and keeping: about notes as much as about a time somewhere, so held to stricter rules. */
    private const val EN_NOTES =
        "(?:write|wrote|written|note|noted|read|save|saved|keep|kept|record|recorded|store|stored|file|filed|log|logged|" +
            "jot|jotted|bookmark|bookmarked|add|added|put)"

    /** What one does somewhere, as "did I" asks it: never "book", "pay" or "cancel", errands of the notes. */
    private const val EN_DO =
        "(?:do|eat|drink|see|visit|meet|feel|think|go|sleep|spend|like|love|enjoy|hate|try|find|discover|learn|" +
            "celebrate|dance|cook|run|swim|shop|explore|miss|take|make|get|come|leave|arrive|travel|cry|laugh|wear|hear|" +
            "watch|listen|lose|forget|remember|walk|work|live|stay|play|buy|have|hike|drive|fly|bike|party|wake|rest|" +
            "relax|notice|say|talk|chat|manage|end|hang|catch|order|fight|argue|bring|pick)"

    /** Past forms that say I or we did, felt or saw something; "read" is with [EN_NOTES]. */
    private const val EN_PAST =
        "(?:was|were|did|felt|thought|spent|went|saw|met|ate|drank|visited|stayed|worked|walked|lived|slept|bought|" +
            "liked|loved|enjoyed|played|tried|had|learned|learnt|found|discovered|celebrated|danced|cooked|ran|swam|" +
            "shopped|explored|missed|hated|took|made|got|came|left|arrived|moved|travelled|traveled|cried|laughed|wore|" +
            "heard|watched|listened|lost|forgot|remembered|paid|drove|flew|biked|hiked|partied|chatted|talked|spoke|" +
            "ordered|picked|brought|wandered|fought|argued|ended)"
    private const val EN_PERFECT =
        "(?:been|done|felt|seen|met|visited|thought|spent|eaten|drunk|had|lived|stayed|worked|learned|learnt|found|" +
            "discovered|tried|enjoyed|liked|loved|gone|bought|made|taken|slept|walked)"
    private const val EN_TIMES =
        "(?:days?|time|trips?|stays?|visits?|weekends?|weeks?|holidays?|vacations?|evenings?|mornings?|afternoons?|" +
            "nights?|journeys?|life|months?|years?|travels?|walks?|summers?|winters?|birthdays?|anniversary)"
    private const val EN_STATE = "(?:mood|moods|feelings|energy|sleep|thoughts|ideas|habits|routine|health|spirits|morale)"
    private const val EN_ADJ =
        "(?:last|first|recent|latest|previous|whole|entire|long|short|little|best|worst|happiest|favourite|favorite|" +
            "only|second|third|summer|winter|spring|autumn|fall|christmas|easter|birthday|business|work|family|school|weekend)"

    private const val FR_DONE =
        "(?:fait|pense|ressenti|vecu|vu|passe|mange|bu|visite|rencontre|travaille|aime|adore|marche|achete|eu|ete|" +
            "dormi|dine|dejeune|joue|fete|retrouve|trouve|bouge|sorti|danse|nage|cuisine|goute|teste|essaye|essaie|" +
            "prefere|deteste|rate|perdu|pris|connu|croise|souffert|pleure|ri|kiffe|appris|pu|reussi|fini|commence|" +
            "repere|apercu|entendu|ecoute|regarde|attendu|subi|bosse|galere|discute|parle|bavarde|rigole|chante|bouffe)"

    /** Writing, reading and keeping, as [EN_NOTES]. */
    private const val FR_NOTES =
        "(?:note|ecrit|lu|decouvert|garde|enregistre|sauvegarde|range|classe|ajoute|mis|consigne)"

    /** A participle agreeing with what comes before it ("les gens que j'ai rencontrés"). */
    private const val AGREE = "(?:e|s|es)?"

    /** Up to two adverbs between the auxiliary and the participle ("je n'ai pas fait", "j'ai si mal dormi"). */
    private const val FR_ADVERB =
        "(?: (?:bien|mal|si|tres|beaucoup|peu|souvent|deja|toujours|jamais|vraiment|trop|assez|pas|rien|plus|tout|" +
            "surtout|enfin|le plus|le moins))?(?: (?:bien|mal|pas|vraiment|trop|assez|souvent))?"
    private const val FR_GONE =
        "(?:alle|passe|reste|venu|parti|arrive|sorti|rentre|retourne|monte|descendu|revenu|tombe)$AGREE"
    private const val FR_TIMES =
        "(?:journees?|jours?|sejours?|passages?|visites?|voyages?|week ?ends?|semaines?|vacances|soirees?|matinees?|" +
            "nuits?|vie|temps|mois|annees?|balades?|promenades?|escapades?|weekends?|anniversaire)"
    private const val FR_STATE = "(?:humeurs?|moral|ressentis?|sommeil|energie|pensees|idees|habitudes|routine|sante|emotions?)"
    private const val FR_ADJ =
        "(?:dernier|derniere|derniers|dernieres|premier|premiere|premiers|premieres|petit|petite|petits|petites|beau|bel|" +
            "belle|beaux|belles|long|longue|longs|longues|court|courte|courts|courtes|meilleur|meilleure|meilleurs|" +
            "meilleures|pire|seul|seule|deuxieme|troisieme|grand|grande|grands|grandes)"
    private const val FR_POST =
        "(?: (?:professionnel|professionnelle|perso|personnel|personnelle|precedent|precedente|dernier|derniere|d'ete|" +
            "d'hiver|de travail|en famille|entre amis|a deux|en amoureux))?"

    /** The subject and auxiliary before a French participle: j'ai, j'y avais, j'en ai, on a, ai-je, je n'ai, a-t-on… */
    private const val FR_AUX =
        "(?:j'(?:y |en )?(?:ai|avais)|je n'(?:y |en )?(?:ai|avais)|(?:on|nous) (?:y )?(?:a|avait|avons|avions)|" +
            "(?:on n'|nous n')(?:y )?(?:a|avait|avons|avions)|(?:ai|avais|avons|avions) (?:je|nous)|" +
            "n'(?:ai|avais|avons|avions) (?:je|nous)|(?:a|avait) t on|avait on)"

    /**
     * What I (or we) did, felt or saw: "what did I do", "what'd I bring", "was I happy", "I wasn't
     * stressed", "we all went", "I never tried", "what surprised me", "what did my sister and I do", "how
     * was it", "j'ai fait", "qu'avons-nous vu", "je n'ai pas fait", "j'en ai pensé", "j'étais", "je suis
     * allée", "je me suis reposé", "qu'est-ce qui m'a marqué", "c'était comment". A subject after "have",
     * "should", "can"… isn't a past ("have I got an appointment").
     */
    private val DONE = listOf(
        "(?:did|didn't)(?: not)? $EN_SUBJECT(?: not)?$EN_ADVERB $EN_DO",
        "(?:what|where|who|how|when)'d $EN_SUBJECT$EN_ADVERB $EN_DO",
        "(?:was|wasn't|were|weren't)(?: not)? $EN_SUBJECT(?: not)?(?: (?!$EN_NOTES$E)$WORD)?",
        "$EN_SUBJECT (?:was|wasn't|were|weren't)(?: not)?(?: (?!$EN_NOTES$E)$WORD)?",
        "how was it|was it (?:good|fun|nice|great|ok)",
        "(?:have|haven't|had|hadn't)(?: not)? $EN_SUBJECT(?: not)? $EN_PERFECT",
        "$EN_SUBJECT (?:never|didn't|did not|used to) (?:$EN_DO|$EN_PAST)",
        "(?<!(?:have|has|do|does|can|could|should|would|will|shall|may|might|must) )$EN_SUBJECT$EN_ADVERB $EN_PAST",
        "$EN_SUBJECT(?:'ve|'d| have| had) $EN_PERFECT",
        "(?:what|who|that|which|it) (?:surprised|struck|moved|touched|impressed|annoyed|bothered|amazed|shocked|scared|" +
            "delighted|pleased|upset|stressed|kept|made|got|tired|exhausted|inspired|marked|stayed with|stuck with|" +
            "happened to) (?:me|us)",
        "(?:did|didn't) (?:$WORD ){1,3}and $EN_SUBJECT $EN_DO",
        "$FR_AUX$FR_ADVERB $FR_DONE$AGREE",
        "(?:j'(?:y )?etais|etais je|on (?:y )?etait|nous (?:y )?etions|etions nous)",
        "(?:je (?:ne )?suis|suis je|on (?:n')?est|nous (?:ne )?sommes|sommes nous)(?: (?:pas|jamais|plus|deja|bien))? $FR_GONE",
        "(?:je me suis|me suis je|on s'est|nous nous sommes|s'est on)$FR_ADVERB (?:senti|balade|promene|repose|amuse|" +
            "regale|ennuye|perdu|baigne|couche|leve|reveille|eclate|detendu|endormi|installe|retrouve|rendu|plu|habitue|marre)$AGREE",
        "(?:je me sentais|me sentais je|on se sentait)",
        "(?:m'a|m'ont|nous a|nous ont|m'avait|m'avaient|nous avait)(?: (?:le plus|le moins|vraiment|beaucoup|tant|autant|si))? " +
            "(?:plu|marque|touche|surpris|emu|amuse|agace|deplu|stresse|fatigue|inquiete|frappe|impressionne|decu|enerve|" +
            "passionne|inspire|choque|ennuye|epuise|manque|fait (?:rire|plaisir|peur|du bien))$AGREE",
        "me (?:trottait|plaisait|derangeait|stressait|preoccupait|tracassait|travaillait|pesait|manquait|faisait|rendait)",
        "(?:j'avais|on avait|nous avions|j'ai eu) (?:le |la |du |de la |de l'|un |une )?(?:moral|forme|peche|cafard|blues|" +
            "coup de mou|coup de blues|insomnies?|mal|bonne humeur|mauvaise humeur)",
        "(?:ca|cela|tout|il|elle) s'(?:est|etait) (?:bien |mal |tres bien |tres mal )?passe$AGREE",
        "je (?:faisais|pensais|ressentais|vivais|travaillais|mangeais|dormais|habitais|logeais|sortais|passais|voyais|allais|" +
            "ruminais|revais|cherchais|ecoutais|regardais|preparais|attendais)",
        "c'etait (?:comment|bien|sympa|cool|genial|nul|chouette|top|dur|long)"
    ).joinToString("|")

    /** What I wrote, read or kept: "what did I write", "qu'ai-je lu", "j'ai noté". */
    private val NOTED = listOf(
        "(?:did|didn't|have|haven't|had|hadn't)(?: not)? $EN_SUBJECT(?: not)? $EN_NOTES",
        "$EN_SUBJECT(?:'ve|'d| have| had| never| didn't| did not)? $EN_NOTES",
        "$FR_AUX$FR_ADVERB $FR_NOTES$AGREE"
    ).joinToString("|")

    /**
     * My days, my last trip, my mood, mon séjour, mes vacances d'été: never after "is", "for", "before",
     * "quand"…, which ask about a stay to come or the time around it ("what should I pack for my trip").
     */
    private const val MINE =
        "(?<!(?:is|are|'s|will|for|before|after|since|until|when|est|sont|sera|pour|avant|apres|depuis|quand) )" +
            "(?:(?:my|our) (?:$EN_ADJ )?(?:$EN_TIMES|$EN_STATE)" +
            "|(?:mes|ma|mon|nos|notre) (?:$FR_ADJ )?(?:$FR_TIMES|$FR_STATE)$FR_POST)"

    /** My memories, mes souvenirs: in the past whoever asks ("what are my best memories from Le Mans"). */
    private const val MEMORIES =
        "(?:(?:my|our|mes|nos) (?:(?:$EN_ADJ|$FR_ADJ) )?(?:memories|memory|moments|highlights|impressions|experiences?|" +
            "souvenirs?|moments?|meilleurs souvenirs))"

    /** How did the Lyon trip go: a place named inside, one or two words while no place is known yet. */
    private const val ADJECTIVE_ANY = "(?:did|was|were|wasn't|weren't) (?:my|our|the) $WORD(?: $WORD)? $EN_TIMES"

    /** A mood asked alone: "Humeur à Tokyo ?". */
    private const val MOOD_ALONE = "^(?:(?:my|mon|ma) )?(?:mood|morale|energy|humeur|moral|energie)"

    /**
     * Up to three words between what I did and the place ("j'ai fait quoi à Lyon", "how did I sleep at
     * the flat in the Marais"), never one that opens another clause, names someone's thing, a note, an
     * errand, or what others recommended ("who my dentist is in Tokyo", "a note on Shibuya", "the
     * bakery I saw recommended in the Marais").
     */
    private const val NOT_A_FILLER =
        "(?:who|whom|whose|which|that|where|what|my|our|your|his|her|their|is|are|qui|que|dont|lequel|laquelle|mon|ma|" +
            "mes|notre|nos|ton|ta|tes|son|sa|ses|leur|leurs|est|sont|fiches?|notes?|articles?|lists?|listes?|pages?|" +
            "summary|resumes?|entry|entries|docs?|documents?|files?|fichiers?|memos?|appointments?|rendez|bookings?|" +
            "reservations?|address|adresses?|numbers?|numeros?|phone|telephone|dentists?|dentistes?|doctors?|medecins?|" +
            "class|cours|membership|abonnement|recommended|recommandee?s?|conseillee?s?|suggested|suggeree?s?)$E"
    private const val FILLERS = "(?: (?!$NOT_A_FILLER)$WORD$PUNCT){0,3}"

    /** A trip stated as one to come right after its place: "my trip to Tokyo is in April". */
    private const val NOT_COMING = "(?! (?:is|are|will|starts?|begins?|est|sera|commence)$E)"

    /** A stay to come or advice for one, never the days already spent there. */
    private val FUTURE = Regex(
        "$B(?:will (?:i|we|it|there|my|our|the|be|you|they)|(?:i|we|it|you|they)(?:'ll| will)|won't|shall|gonna|" +
            "going to|upcoming|tomorrow|next (?:week|month|year|time|trip|visit|weekend|stay|january|february|march|" +
            "april|may|june|july|august|september|october|november|december|monday|tuesday|wednesday|thursday|friday|" +
            "saturday|sunday|spring|summer|autumn|fall|winter)|should (?:i|we)|ought|if (?:i|we) go|vais|vas|allons|" +
            "allez|vont|irai|iras|ira|irons|irez|iront|serai|seras|sera|serons|serez|seront|fera|feras|ferai|ferons|" +
            "ferez|feront|aura|auras|aurai|aurons|aurez|auront|demain|bientot|prochaine?s?|c'est quand|il faut|faut il|" +
            "faudra|faudrait|devrais|devrait|devrions|dois je|doit on|si (?:je|on) (?:vais|va|retourne))$E"
    )

    /** A fact kept in the notes, whoever was where: a number, an address, a price. */
    private val FACT = Regex(
        "$B(?:phone|numero|telephone|address|adresse|e ?mails?|contacts?|password|mot de passe|price|prix|cost|cout|" +
            "tarifs?|opening hours|(?<!decalage )horaires?)$E"
    )

    /** "While I was there", "quand j'y étais": what I wrote then is my time there too. */
    private val WHILE_THERE = Regex(
        "$B(?:(?:while|when) (?:i|we) (?:was|were) there|(?:quand|lorsque|pendant que) (?:j'y etais|on y etait|" +
            "nous y etions|j'y suis alle$AGREE))$E"
    )
    private val NOTED_ABOUT = Regex("$B(?:$NOTED) (?:about|on|sur|concernant|a propos)$E")

    private val OWN_ANY = Regex("$B(?:$DONE|$NOTED|$MINE|$MEMORIES|$ADJECTIVE_ANY|$MOOD_ALONE)$E")
    private val OWN_DONE = Regex("$B(?:$DONE|$MINE|$MEMORIES)$E")

    /**
     * A question opening on the place, maybe on a time before it, a comma, colon or dash after ("La soirée
     * karaoké à Shibuya, …", "That weekend in Le Marais, was I…", "Tokyo — what was the best thing I ate?").
     */
    private const val LEAD = "^(?:(?:and|so|et|alors|du coup|bon) )?"
    private const val OPENER =
        "(?:(?:(?:the|my|our|that|this|le|la|les|mon|ma|mes|notre|nos|ce|cette|ces|l') )?" +
            "(?:$EN_TIMES|$FR_TIMES|$EN_STATE|$FR_STATE)(?: $WORD)? )?"
    private const val OPENING_END = "(?: $WORD){0,2} ?[,:;\u2014\u2013]"

    /** A question word right after the participle, as French puts it: "on a rencontré qui à New York ?". */
    private const val ASKED = "(?: (?:qui|quoi|ou|quand|comment|combien))?"

    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /**
     * Whether [question] may ask about my own time somewhere (R46): something I did, felt or saw, my days,
     * trip, mood or memories, and never a stay to come, advice, or a fact such as a number or an address.
     * A sieve before the notes are read: [match] then wants the place tied to it.
     */
    fun aboutOwnTime(question: String): Boolean = ownTime(fold(question))

    private fun ownTime(text: String): Boolean =
        !FUTURE.containsMatchIn(text) && !FACT.containsMatchIn(text) && OWN_ANY.containsMatchIn(text)

    /**
     * The place [question] names among [known] (each day's places, as the daily notes list them), or
     * null. The place must be where my own time was (R46): after what I did, felt or saw ("what did I do in
     * Tokyo", "j'ai fait quoi à Lyon"; up to three plain words between), right after my days, trip, mood or
     * memories ("mon dernier séjour à Lyon"), inside my trip ("how did the Lyon trip go"), or opening the
     * question ("À Lyon, qu'est-ce que j'ai fait ?"). "Who's my dentist in Tokyo?", "when is my visit to the
     * dentist in Tokyo?" and "qu'ai-je écrit sur Tokyo ?" ask the notes; what I wrote about a place counts
     * only when written while I was there. Several names found: the longest, then the one with the most days.
     */
    fun match(question: String, known: Map<LocalDate, List<String>>): Match? {
        val text = fold(question)
        if (!ownTime(text)) return null
        val whileThere = WHILE_THERE.containsMatchIn(text)
        if (!whileThere && NOTED_ABOUT.containsMatchIn(text)) return null
        val daysOf = HashMap<String, MutableSet<LocalDate>>()
        val shownAs = HashMap<String, String>()
        known.toSortedMap(reverseOrder()).forEach { (day, places) ->
            places.flatMap { it.split(PlaceName.SEPARATOR.trim()) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { name ->
                    val key = bare(fold(name))
                    if (key.length < MIN_NAME) return@forEach
                    daysOf.getOrPut(key) { HashSet() } += day
                    // The latest day's spelling.
                    shownAs.putIfAbsent(key, name)
                }
        }
        if (daysOf.isEmpty()) return null
        val names = daysOf.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val place = " (?:$ARTICLE)?($names)$E"
        val found = HashSet<String>()
        // Each pattern names the place in one group; a pattern with alternatives, in the group that matched.
        fun findIn(pattern: String) = Regex(pattern).findAll(text).forEach { match ->
            match.groups.drop(1).firstNotNullOfOrNull { it?.value }?.let { found += it }
        }
        findIn("$B(?:(?:$DONE)$ASKED$PUNCT$FILLERS $CUES|(?:$NOTED)$PUNCT $CUES_NOT_ABOUT)$place")
        findIn("$B(?:$MINE|$MEMORIES)$PUNCT (?:$CUES|of|from|de|du|des)$place$NOT_COMING")
        findIn("$B(?:did|was|were|wasn't|weren't) (?:my|our|the) (?:$ARTICLE)?($names) $EN_TIMES$E")
        findIn("$MOOD_ALONE $CUES (?:$ARTICLE)?($names)$E")
        if (whileThere) findIn("$B(?:$CUES|about|of|on|de|du|des) (?:$ARTICLE)?($names)$E")
        // Without its cue, an opening place is what I did there, never what I wrote about it.
        if (OWN_DONE.containsMatchIn(text)) findIn("$LEAD$OPENER(?:$CUES )?(?:$ARTICLE)?($names)$E$OPENING_END")
        val named = found.maxWithOrNull(compareBy<String>({ it.length }, { daysOf.getValue(it).size }, { it }))
            ?: return null
        val days = daysOf.getValue(named).sortedDescending()
        return Match(shownAs.getValue(named), days, days.associateWith { known[it].orEmpty() })
    }

    /**
     * The days read for the answer, the latest first, as the model reads them: French, each day's
     * places in its heading, its facts and writing as Days like this describes a day (the mood and health
     * left out when [hideHealth]); [budget] shared between them. Null without a day.
     */
    fun context(match: Match, days: List<DayFacts>, hideHealth: Boolean, budget: Int = BUDGET_CHARS): String? {
        if (days.isEmpty()) return null
        val share = budget / days.size
        return days.joinToString("\n\n") { facts ->
            val places = match.placesOf[facts.day].orEmpty().joinToString(", ")
            val heading = "[Journée du ${DaysLikeQuestion.frenchDay(facts.day)}" + (if (places.isEmpty()) "" else " — $places") + "]"
            ("$heading\n" + DaysLikeQuestion.describe(facts, hideHealth)).take(share)
        }
    }

    /** The question as Nano gets it: answered from the days spent in [place] only. */
    fun ask(question: String, place: String): String =
        "$question\n\nVoici les journées de mes notes passées à $place, de la plus récente à la plus ancienne. " +
            "Réponds à la question à partir de ces journées seulement : ce que j'y ai fait, pensé et ressenti. " +
            "Ne cite que ce que ces journées contiennent.\n\n" +
            AiLanguage.DIRECTIVE

    /** Lowercased, accents, hyphens and curly apostrophes folded, spaces collapsed: how both sides compare. */
    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(MARKS, "")
            .replace('’', '\'')
            .replace('-', ' ')
            .replace(SPACES, " ")
            .trim()

    /** A folded name without its leading article ("le mans" → "mans"): the question may say "au Mans". */
    private fun bare(folded: String): String =
        ARTICLES.firstOrNull { folded.startsWith(it) && folded.length > it.length }?.let { folded.removePrefix(it).trim() } ?: folded
}
