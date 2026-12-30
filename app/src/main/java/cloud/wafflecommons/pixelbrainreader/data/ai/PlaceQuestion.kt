package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.days.DayFacts
import cloud.wafflecommons.pixelbrainreader.data.places.PlaceName
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

/**
 * Chat's place questions (15.0's EC, the owner's R44): "what was I thinking in Tokyo?", "qu'est-ce
 * que j'ai fait à Lyon ?" read the days the daily notes spent in that place. A question is one when
 * it asks about my own time there (the owner's R46, [aboutOwnTime]) and ties to it a place the notes
 * list, a city or a neighbourhood ("Marseille · Le Panier" gives both), case, accents and hyphens
 * aside ([match]); any other question naming a place ("who's my dentist in Tokyo?", a trip to come,
 * advice, an errand, a price) asks the notes, as before. A question read wrongly costs more than one
 * missed, which only searches the notes: the rules lean that way. The boundaries are explicit, so the
 * JVM's tests and Android's ICU engine agree (never `\b` nor `(?U)`). The context and the prompt are
 * French (settled decision #5). Pure.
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
    data class Match(
        val place: String,
        val days: List<LocalDate>,
        val placesOf: Map<LocalDate, List<String>>,
        /** The month or the year the question names (15.1's CM): [days] holds its days alone then. */
        val asked: AskedTime? = null
    ) {
        /** The same place, on [time]'s days only. */
        fun within(time: AskedTime): Match = copy(days = days.filter { it in time }, asked = time)
    }

    private const val B = "(?<![\\p{L}\\p{N}])"
    private const val E = "(?![\\p{L}\\p{N}])"

    /** A word as the folded text writes it ("qu'ai", "rencontres"), and the punctuation that may end it. */
    private const val WORD = "[\\p{L}\\p{N}']+"
    private const val PUNCT = "[,;:]?"

    /**
     * The words that put someone in a place, folded ("à" reads "a", "près de" "pres de"). English and
     * French share no word here but "a", English's article, so "a" is a cue only in a question written
     * in French: "did we go to a nice bar in Lyon?" never reads Nice's days. Never "sur" nor "on",
     * which mostly say "about" ("un reportage sur Tokyo").
     */
    private const val CUES_EN =
        "(?:in|at|around|near|to|from|through|visiting|en|au|aux|dans|vers|depuis|pres de|du cote de)"
    private const val CUES =
        "(?:in|at|around|near|to|from|through|visiting|a|en|au|aux|dans|vers|depuis|pres de|du cote de)"

    /** Words only an English question holds, folded ("thé" folds to "the", so never "the"). */
    private val ENGLISH = Regex(
        "$B(?:i|we|i'm|i've|i'd|we're|we've|did|didn't|was|wasn't|were|weren't|have|had|has|my|our|what|where|" +
            "who|how|when|which|why|is|are|do|does)$E"
    )
    private const val ARTICLE = "(?:(?:the|le|la|les) |l')"
    private val ARTICLES = listOf("the ", "le ", "la ", "les ", "l'")

    private const val EN_SUBJECT = "(?:i|we)"

    /** A word between the subject and the verb: "we all went", "what did we even do", "when did I last go". */
    private const val EN_ADVERB = "(?: (?:all|both|also|just|even|ever|really|actually|finally|still|then|first|last))?"

    /** Writing, reading and keeping: about notes as much as about a time somewhere, so held to stricter rules. */
    private const val EN_NOTES =
        "(?:write|wrote|written|note|noted|read|save|saved|keep|kept|record|recorded|store|stored|file|filed|log|logged|" +
            "jot|jotted|bookmark|bookmarked)"

    /** What one does somewhere, as "did I" asks it: never "book", "pay" or "cancel", errands of the notes. */
    private const val EN_DO =
        "(?:do|eat|drink|see|visit|meet|feel|think|go|sleep|spend|like|love|enjoy|hate|try|find|discover|learn|" +
            "celebrate|dance|cook|run|swim|shop|explore|miss|take|make|get|come|leave|arrive|travel|cry|laugh|wear|" +
            "watch|listen|lose|forget|remember|walk|work|stay|play|buy|have|hike|drive|fly|bike|party|wake|rest|" +
            "relax|notice|say|talk|chat|manage|end|hang|catch|order|fight|argue|bring|pick)"

    /**
     * Past forms that say I or we did, felt or saw something; "read" is with [EN_NOTES], "was" and "were"
     * with [DONE_NEAR].
     */
    private const val EN_PAST =
        "(?:did|felt|thought|spent|went|saw|met|ate|drank|visited|stayed|worked|walked|slept|bought|" +
            "liked|loved|enjoyed|played|tried|had|learned|learnt|found|discovered|celebrated|danced|cooked|ran|swam|" +
            "shopped|explored|missed|hated|took|made|got|came|left|arrived|moved|travelled|traveled|cried|laughed|wore|" +
            "heard|watched|listened|lost|forgot|remembered|drove|flew|biked|hiked|partied|chatted|talked|spoke|" +
            "ordered|picked|brought|wandered|fought|argued|ended)"
    private const val EN_PERFECT =
        "(?:been|done|felt|seen|met|visited|thought|spent|eaten|drunk|had|stayed|worked|learned|learnt|found|" +
            "discovered|tried|enjoyed|liked|loved|gone|bought|made|taken|slept|walked)"

    /** The times one lives through, in the past whoever asks: my days, my mornings, my life there. */
    private const val EN_LIVED = "(?:days?|time|mornings?|afternoons?|life|walks?)"

    /** A stay, which may still be to come: "my trip to Tokyo is in April", "my week in Lyon: what do I need?". */
    private const val EN_STAY =
        "(?:trips?|stays?|visits?|weekends?|holidays?|vacations?|journeys?|travels?|birthdays?|anniversary|weeks?|" +
            "months?|years?|summers?|winters?|evenings?|nights?)"
    private const val EN_TIMES = "(?:$EN_LIVED|$EN_STAY)"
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
    private const val FR_NOTES = "(?:note|ecrit|lu|decouvert|garde|enregistre|sauvegarde|range|classe|consigne)"

    /** A participle agreeing with what comes before it ("les gens que j'ai rencontrés"). */
    private const val AGREE = "(?:e|s|es)?"

    /** Up to two adverbs between the auxiliary and the participle ("je n'ai pas fait", "j'ai si mal dormi"). */
    private const val FR_ADVERB =
        "(?: (?:bien|mal|si|tres|beaucoup|peu|souvent|deja|toujours|jamais|vraiment|trop|assez|pas|rien|plus|tout|" +
            "surtout|enfin|le plus|le moins))?(?: (?:bien|mal|pas|vraiment|trop|assez|souvent))?"
    private const val FR_GONE =
        "(?:alle|passe|reste|venu|parti|arrive|sorti|rentre|retourne|monte|descendu|revenu|tombe)$AGREE"
    private const val FR_LIVED = "(?:journees?|jours?|matinees?|vie|temps|balades?|promenades?)"
    private const val FR_STAY =
        "(?:sejours?|passages?|visites?|voyages?|week ?ends?|weekends?|vacances|escapades?|anniversaire|semaines?|mois|" +
            "annees?|soirees?|nuits?)"
    private const val FR_TIMES = "(?:$FR_LIVED|$FR_STAY)"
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
     * Up to three words between what I did and the place ("j'ai fait quoi à Lyon", "how did I sleep at
     * the flat in the Marais"), never one that opens another clause, names someone's thing, a note, an
     * errand, or what others recommended ("who my dentist is in Tokyo", "a note on Shibuya", "the
     * bakery I saw recommended in the Marais"); "with my friends", "avec mes amis" first, once.
     */
    private const val NOT_A_FILLER =
        "(?:who|whom|whose|which|that|where|what|my|our|your|his|her|their|is|are|qui|que|dont|lequel|laquelle|mon|ma|" +
            "mes|notre|nos|ton|ta|tes|son|sa|ses|leur|leurs|est|sont|fiches?|notes?|articles?|lists?|listes?|pages?|" +
            "summary|resumes?|entry|entries|docs?|documents?|files?|fichiers?|memos?|appointments?|rendez|bookings?|" +
            "reservations?|address|adresses?|numbers?|numeros?|phone|telephone|dentists?|dentistes?|doctors?|medecins?|" +
            "class|cours|membership|abonnement|recommended|recommandee?s?|conseillee?s?|suggested|suggeree?s?|" +
            "parcels?|packages?|colis|repl(?:y|ies)|answers?|responses?|reponses?|news|" +
            "nouvelles|messages?|letters?|lettres?|mails?)$E"
    private const val FILLERS =
        "(?: (?:with|avec) (?:my|our|mes|nos|mon|ma) (?!$NOT_A_FILLER)$WORD)?(?: (?!$NOT_A_FILLER)$WORD$PUNCT){0,3}"

    /** A question word right after the participle, as French puts it: "on a rencontré qui à New York ?". */
    private const val ASKED = "(?: (?:qui|quoi|ou|quand|comment|combien))?"

    /**
     * What I (or we) did, felt or saw: "what did I do", "what'd I bring", "we all went", "I never tried",
     * "what surprised me", "what did my sister and I do", "how was it", "j'ai fait", "qu'avons-nous vu",
     * "je n'ai pas fait", "j'en ai pensé", "j'étais", "je suis allée", "je me suis reposé", "qu'est-ce qui
     * m'a marqué", "c'était comment". A subject after "have", "should", "can"… isn't a past ("have I got
     * an appointment"); a French imperfect said politely ("je cherchais un hôtel") isn't one either.
     */
    private val DONE = listOf(
        "(?:did|didn't)(?: not)? $EN_SUBJECT(?: not)?$EN_ADVERB $EN_DO",
        "(?:what|where|who|how|when)'d $EN_SUBJECT$EN_ADVERB $EN_DO",
        "how was it|was it (?:good|fun|nice|great|ok)",
        "(?:have|haven't|had|hadn't)(?: not)? $EN_SUBJECT(?: not)?$EN_ADVERB $EN_PERFECT",
        "$EN_SUBJECT (?:never|didn't|did not|used to) (?:$EN_DO|$EN_PAST)",
        "(?<!(?:have|has|do|does|can|could|should|would|will|shall|may|might|must) )$EN_SUBJECT$EN_ADVERB $EN_PAST",
        "$EN_SUBJECT(?:'ve|'d| have| had)$EN_ADVERB $EN_PERFECT",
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
        "je (?:faisais|pensais|ressentais|mangeais|dormais|sortais|passais|voyais|ruminais|revais)|j'ecoutais|" +
            "j'allais(?! \\p{L}+(?:er|ir|re)$E)|ou j'allais",
        "c'etait (?:comment|bien|sympa|cool|genial|nul|chouette|top|dur|long)"
    ).joinToString("|")

    /**
     * After "was I": up to three plain words ("sleeping so badly"), never a preposition or an article
     * opening a longer phrase ("looking for a hotel", "reading about restaurants", "offered a job") nor
     * writing, then maybe a particle ("what was I thinking about", "who was I hanging out with") or "the
     * whole time", "at all".
     */
    private const val NEAR_WORDS =
        "(?: (?!(?:about|for|of|at|on|a|an|the|some|any|reading|writing|noting|saving|recording|logging|living|" +
            "staying|$EN_NOTES)$E)" +
            "(?!$NOT_A_FILLER)$WORD){0,3}" +
            "(?: (?:about|out|up|with|to|for|like|into|around|on|over))?" +
            "(?: (?:the whole time|all the time|at all|at first|that much|so much|a lot|much|there|then))?"

    /**
     * Being somewhere or some way, as "was I" asks it: "was I happy in Lyon", "where were we staying in
     * Tokyo", "I wasn't stressed the whole time in Le Mans" ([NEAR_WORDS] before the place).
     */
    private val DONE_NEAR = listOf(
        "(?:was|wasn't|were|weren't)(?: not)? $EN_SUBJECT(?: not)?$EN_ADVERB$NEAR_WORDS",
        "$EN_SUBJECT (?:was|wasn't|were|weren't)(?: not)?$EN_ADVERB$NEAR_WORDS"
    ).joinToString("|")

    /**
     * Being somewhere, said with "sur" as French says it of a city ("j'étais sur Lyon", "j'ai fait quoi sur
     * Lyon", "je suis allé sur Lyon"), right before it: never after a verb of learning, finding or talking
     * ("j'ai appris sur Tokyo", "un reportage sur Tokyo").
     */
    private const val SUR_PRESENT =
        "(?:$FR_AUX$FR_ADVERB (?:fait|mange|dormi|sorti|vecu|passe|bouge|dine|dejeune|fete)$AGREE$ASKED|" +
            "(?:je (?:ne )?suis|suis je|on (?:n')?est|nous (?:ne )?sommes|sommes nous)(?: (?:pas|jamais|plus|deja|bien))? " +
            "$FR_GONE|j'(?:y )?etais|etais je|on (?:y )?etait|nous (?:y )?etions|etions nous)"

    /** What I wrote, read or kept: "what did I write", "qu'ai-je lu", "j'ai noté". */
    private val NOTED = listOf(
        "(?:did|didn't|have|haven't|had|hadn't)(?: not)? $EN_SUBJECT(?: not)? $EN_NOTES",
        "$EN_SUBJECT(?:'ve|'d| have| had| never| didn't| did not)? $EN_NOTES",
        "$FR_AUX$FR_ADVERB $FR_NOTES$AGREE"
    ).joinToString("|")

    /**
     * Never right after "is", "for", "before", "quand"…, which ask about a stay to come or the time around
     * it ("what should I pack for my trip"), nor after a word ending so ("j'adorais mon séjour").
     */
    private const val NOT_AFTER = "(?:is|are|will|for|before|after|since|until|when|est|sont|sera|pour|avant|apres|depuis|quand)"
    private const val MINE_GUARD = "(?<!'s )(?<!^$NOT_AFTER )(?<![^\\p{L}\\p{N}]$NOT_AFTER )"

    /** My days, my evenings, my mood, mes journées, mon humeur: lived, whoever asks. */
    private const val MINE_LIVED =
        "$MINE_GUARD(?:(?:my|our) (?:$EN_ADJ )?(?:$EN_LIVED|$EN_STATE)" +
            "|(?:mes|ma|mon|nos|notre) (?:$FR_ADJ )?(?:$FR_LIVED|$FR_STATE)$FR_POST)"

    /** My trip, mon séjour, mes vacances d'été: maybe still to come, so only with a past said ([PAST]). */
    private const val MINE_STAY =
        "$MINE_GUARD(?:(?:my|our) (?:$EN_ADJ )?$EN_STAY|(?:mes|ma|mon|nos|notre) (?:$FR_ADJ )?$FR_STAY$FR_POST)"

    /** My memories, mes souvenirs: in the past whoever asks ("what are my best memories from Le Mans"). */
    private const val MEMORIES =
        "(?:(?:my|our|mes|nos) (?:(?:$EN_ADJ|$FR_ADJ) )?(?:memories|memory|moments|highlights|impressions|experiences?|" +
            "souvenirs?|moments?|meilleurs souvenirs))"

    /** How did the Lyon trip go: a place named inside, one or two words while no place is known yet. */
    private const val ADJECTIVE_ANY = "how (?:did|was|were) (?:my|our|the) $WORD(?: $WORD)? $EN_TIMES"

    /** My mood, my sleep, after an opening place: "Tokyo, my mood?". */
    private const val MOOD_SAID =
        "(?:my|our|mon|ma|mes|nos) (?:mood|moods|morale|energy|sleep|humeur|humeurs|moral|energie|sommeil)" +
            "(?! (?:bills?|accounts?|providers?|suppliers?|contracts?|drinks?|factures?|fournisseurs?|contrats?|boissons?)$E)"

    /** A mood asked alone: "Humeur à Tokyo ?". */
    private const val MOOD_ALONE = "^(?:(?:my|mon|ma) )?(?:mood|morale|energy|humeur|moral|energie)"

    /** A trip stated as one to come right after its place: "my trip to Tokyo is in April". */
    private const val NOT_COMING =
        "(?! (?:is|are|will|starts?|begins?|est|sera|commence|commencent|va|vont|arrive|arrivent|approche|approchent)$E)"

    /** A place naming something else, never where I was: "the Tokyo folder", "the Lyon call". */
    private const val NOT_A_NAME_FOR =
        "(?! (?:calls?|meetings?|offices?|teams?|clients?|customers?|projects?|folders?|files?|lists?|packing|" +
            "itinerar(?:y|ies)|plans?|planning|budgets?|bookings?|hotels?|restaurants?|flights?|tickets?|guides?|" +
            "guidebooks?|maps?|notes?|pages?|docs?|documents?|branch|agency|stores?|shops?|accounts?|contracts?|" +
            "orders?|parcels?|packages?|address|numbers?|contacts?|emails?|threads?|chats?|groups?|boards?|" +
            "spreadsheets?|sheets?|photos?|pictures?|albums?|playlists?|videos?|podcasts?|books?|" +
            "documentar(?:y|ies)|reports?)$E)"

    /** A stay to come or advice for one, never the days already spent there. */
    private val FUTURE = Regex(
        "$B(?:will (?:i|we|it|there|my|our|the|be|you|they)|(?:i|we|it|you|they)(?:'ll| will)|won't|shall|gonna|" +
            "going to|upcoming|tomorrow|next (?:week|month|year|time|trip|visit|weekend|stay|january|february|march|" +
            "april|may|june|july|august|september|october|november|december|monday|tuesday|wednesday|thursday|friday|" +
            "saturday|sunday|spring|summer|autumn|fall|winter)|should (?:i|we)|ought|if (?:i|we) go|vais|vas|allons|" +
            "allez|vont|irai|iras|ira|irons|irez|iront|serai|seras|sera|serons|serez|seront|fera|feras|ferai|ferons|" +
            "ferez|feront|aura|auras|aurai|aurons|aurez|auront|demain|bientot|prochaine?s?|c'est quand|il faut|faut il|" +
            "faudra|faudrait|devrais|devrait|devrions|dois je|doit on|si (?:je|on) (?:vais|va|retourne)|" +
            "va (?:etre|commencer|arriver|avoir|falloir|faire|durer|se passer|bien se passer)|pourrai|pourrais|" +
            "pourrait|pourrions|pourriez|pourraient)$E"
    )

    /** A fact kept in the notes, whoever was where: a number, an address, a price, the weather. */
    private val FACT = Regex(
        "$B(?:phone|numero|telephone|address|adresse|e ?mails?|contacts?|password|mot de passe|prices?|pricey|prix|" +
            "costs?|costed|costing|expensive|cheap|cheaper|cheapest|how much (?:was|were|is|are)|" +
            "cout(?:e|es|ent|ait|aient|er|ee|ees|s)?|cher|chere|chers|cheres|tarifs?|opening hours|" +
            "(?<!decalage )horaires?|weather|forecast|meteo|temperatures?|quel temps|" +
            "how much (?:did|do|have) (?:i|we) (?:spend|spent|pay|paid)|how much money|" +
            "(?<!(?:time|hours|minutes|days|weeks) (?:did|do|have|had) (?:i|we) )(?:spend|spent|spending) (?:on|for|during)|" +
            "what did (?:i|we) spend (?:on|during|for|in|at)|(?:spend|spent|spending) (?:a lot|too much|so much|much|" +
            "lots|loads|a fortune|money)(?! (?:of )?(?:time|hours|days|evenings?))|over budget|budgets?|money|argent|" +
            "depense[rs]?|depensee?s?|c'etait combien|combien c'etait|c'est combien|combien ca|" +
            "numbers?|doctors?|dentists?|docteurs?|dentistes?|medecins?|landlords?|proprio|proprietaire|banks?|banques?|" +
            "(?:the|my|our) rent|loyers?|instagram|insta|linkedin|facebook|whatsapp|snapchat|tiktok|username|pseudo|" +
            "wifi|wi fi|digicode|(?:door|gate|entry|access) codes?|codes? (?:d'entree|de la porte|d'acces|porte)|" +
            "open on|open (?:at|until|today|now|late)|closed on|still open|(?:does|did|do) (?:it|they) close|closes|" +
            "closing time|close (?:on|at)|(?:its|their|the) hours|est ouvert|est ouverte|sont ouverts|" +
            "ferme a quelle heure|ferme quand|(?:il|elle|ils|elles) (?:ferme|ferment|ouvre|ouvrent)|fermeture|" +
            "ouvre quand|ouvre a quelle heure|ouverture|population|nombre d'habitants|combien d'habitants|" +
            "how many (?:inhabitants|people live)|how far (?:is|are|away|from)|a quelle distance|" +
            "distance (?:between|from|entre|depuis|jusqu)|chez quel|chez quelle|chez quels|chez quelles|" +
            "(?:who|what) (?:was|were|is|are) (?:my|our) (?!(?:$EN_ADJ )?(?:$EN_TIMES|$EN_STATE|favou?rites?|best|" +
            "worst|first|last|highlights?|impressions?|experiences?|memories|memory|moments?)$E)\\p{L}+|" +
            "(?:mon|ma|mes|notre|nos) (?!(?:$FR_TIMES|$FR_STATE|meilleure?s?|pires?|premiere?s?|dernier|derniere|" +
            "souvenirs?|moments?)$E)\\p{L}+ c'etait (?:qui|quoi|quel|quelle|lequel|laquelle|ou)|" +
            "c'etait (?:qui|quoi|quel|quelle) (?:mon|ma|mes|notre|nos))$E"
    )

    /** An errand of the notes, around a stay or after it: booking, paying, packing, planning, a parcel, a folder. */
    private val ERRAND = Regex(
        "$B(?:book|booked|booking|bookings|reserve|reserved|reserving|reservations?|cancel|cancels|cancell?ed|" +
            "cancell?ing|cancellations?|plan|plans|planned|planning|organi[sz]e|organi[sz]ed|organi[sz]ing|pack|packed|" +
            "packing|prepare|prepared|preparing|pay|pays|paid|paying|payments?|reimburse|reimbursed|reimbursements?|" +
            "refunds?|refunded|approve|approved|approval|tickets?|visas?|passports?|insurance|itinerar(?:y|ies)|" +
            "schedule|scheduled|reschedule|rescheduled|invited|invitations?|parcels?|packages?|deliver(?:y|ed|ies)|" +
            "folders?|need to|needs to|(?:was|were|got|has been|have been) (?:moved|brought forward) to|" +
            "(?:a|ont) ete (?:deplacee?s?|avancee?s?)|(?:est|sont|etait|etaient) (?:deplacee?s?|avancee?s?)|" +
            "postpone|postponed|confirm|confirmed|confirmation|delay|delayed|pushed back|" +
            "deposits?|caution|what do (?:i|we) need|what (?:should|do) (?:i|we) bring|je prends quoi|" +
            "qu'est ce que je prends|que prendre|quoi prendre|qu'emporter|quoi emporter|emporter quoi|j'emporte quoi|" +
            "reporte|reportee?s?|confirme|confirmee?s?|valide|validee?s?|(?:ete|etait|etaient|est|sont) decalee?s?|reserver|reservee?s?|annuler|annulee?s?|annulation|" +
            "organiser|organisee?s?|organisation|planifier|planifiee?s?|(?<!comme )prevue?s?|prevoir|preparer|preparee?s?|" +
            "preparatifs|valises?|bagages?|billets?|passeports?|assurance|itineraires?|payer|payee?s?|rembourse|" +
            "remboursee?s?|rembourser|remboursements?|factures?|colis|livraison|dossiers?|invitee?s?|je dois|on doit|" +
            "nous devons|il me faut|il nous faut|j'ai besoin|on a besoin)$E"
    )

    /** Advice asked, for a stay to come or anyone's: tips, worth it, what you think of it, where to eat. */
    private val ADVICE = Regex(
        "$B(?:tips?|advice|advise|recommend|recommends|recommended|recommendations?|suggest|suggests|suggested|" +
            "suggestions?|worth (?:it|going|visiting|seeing|doing|trying|a visit|the trip)|is (?:it )?(?:best|better)|" +
            "(?:which|what) (?:neighbou?rhoods?|areas?|districts?|parts?) (?:is|are|would|should|to)|" +
            "(?:quel|quels|quelle|quelles) (?:quartiers?|coins?) (?:pour|serait|eviter|choisir|privilegier)|" +
            "any ideas?|(?:il y a|y a t il|is there|are there|what else is there|anything else) " +
            "(?:quoi |rien |anything |something |much |more |else )?(?:a|to) (?:voir|faire|visiter|see|do|visit)|" +
            "(?:neighbou?rhoods?|areas?) to (?:avoid|stay)|a eviter|" +
            "(?:what's|what is|whats|where's|where is|is there|are there)(?: any)? (?:a |an |some )?(?:really |very )?good|" +
            "what else (?:can|could|should|would) (?:i|we)|left to (?:see|do|visit)|il reste quoi|qu'est ce qu'il reste|" +
            "reste a (?:voir|faire|visiter)|where (?:do|should|shall|can|could) (?:i|we) (?:eat|go|stay|sleep|start)|" +
            "je fais quoi|on fait quoi|qu'est ce que je fais|qu'est ce qu'on fait|" +
            "(?:c'est quoi|quel est|quelle est|il y a|y a t il|tu connais|connais tu|tu as|t'as|vous avez|" +
            "vous connaissez) (?:un |une |des )?(?:bon|bonne|bons|bonnes)|" +
            "where to (?:eat|stay|go|sleep|start)|what to (?:do|see|eat|visit)|things to (?:do|see)|must see|" +
            "conseils?|conseille|conseiller|recommande|recommandes|recommander|recommandee?s?|suggere|suggerer|" +
            "(?:tu as|t'as|vous avez|tu aurais|vous auriez|aurais tu|auriez vous|as tu|avez vous) (?:des|une|quelques) idees?|" +
            "tu (?:connais|me conseilles|me recommandes|en penses)|" +
            "vous (?:connaissez|me conseillez|me recommandez|en pensez)|qu'en penses tu|qu'en pensez vous|" +
            "t'en penses quoi|vaut le coup|vaut la peine|vaut le detour|que faire|quoi faire|ou manger|ou dormir|" +
            "ou sortir|ou loger)$E"
    )

    /**
     * A present or a plan said politely in a past ("I was looking for a hotel in Lyon", "je cherchais un
     * resto", "je pensais y retourner"), an intention ("what did I want to see") or a duty ("was I
     * supposed to"): never the days already spent there.
     */
    private val POLITE = Regex(
        "$B(?:(?:i|we) (?:was|were)(?: just| really| actually)? (?:looking|wondering|thinking|planning|hoping|trying|" +
            "meaning|considering|supposed|meant|asked|told|expected|due|about to)|(?:was|were) (?:i|we) " +
            "(?:supposed|meant|asked|told|expected|due)|want to|wants to|wanted to|(?:did|do) (?:i|we) want|" +
            "hoped to|meant to|intended to|je me demandais|on se demandait|nous nous demandions|" +
            "je (?:cherchais|voulais|comptais|songeais|reflechissais|hesitais)|" +
            "on (?:cherchait|regardait|voulait|comptait|hesitait)|nous (?:cherchions|regardions|voulions|comptions|" +
            "hesitions)|je pensais (?:y |en )?(?:aller|retourner|partir|venir|faire|passer|rester|prendre|reserver|" +
            "visiter|demenager|vivre|voyager|que)|(?:j'etais|on etait|nous etions|etais je) (?:cense|censee|censes|" +
            "censees|suppose|supposee)|j'ai envie|on a envie)$E"
    )

    /** A past said anywhere in the question, which a stay needs to be one already spent ("how was my trip"). */
    private val PAST = Regex(
        "$B(?:$DONE|$DONE_NEAR|was|were|wasn't|weren't|did|didn't|had|went|ago|last|yesterday|recently|previous|" +
            "etait|etaient|c'etait|etais|etions|avait|avais|avions|avaient|hier|dernier|derniere|derniers|dernieres|" +
            "precedente?|passee?s?|recemment|il y a eu|il y a (?:\\p{N}+|un|une|deux|trois|quatre|cinq|six|sept|huit|neuf|" +
            "dix|onze|douze|quinze|vingt|trente|quelques|plusieurs) (?:ans?|annees?|mois|semaines?|jours?|heures?)|" +
            "il y a (?:pas )?(?:si )?longtemps|il y a peu|summari[sz]e|recap|resume|resumer|recapitule|" +
            "recapituler|raconte|racontes|raconter)$E"
    )

    /** "While I was there", "quand j'y étais": what I wrote then is my time there too. */
    private val WHILE_THERE = Regex(
        "$B(?:(?:while|when) (?:i|we) (?:was|were) there|(?:quand|lorsque|pendant que) (?:j'y etais|on y etait|" +
            "nous y etions|j'y suis alle$AGREE))$E"
    )
    /**
     * What I learned, found, read or watched about something there is a note to search, whatever place
     * follows ("what did I learn about hotels in Lyon?", "j'ai trouvé quoi sur les hôtels à Lyon ?");
     * "sur" before a spot one stands on ("sur la plage") is no topic, and talking or thinking about
     * something is my own time.
     */
    private val TOPIC = Regex(
        "$B(?:learn|learns|learned|learnt|learning|find|found|discover|discovered|read|watch|watched|hear|heard|" +
            "research|researched|look up|looked up|google|googled|appris|apprendre|trouve|trouvee?s?|decouvert|" +
            "decouvrir|lu|lire|regarde|regarder|entendu|cherche|recherche)(?: $WORD){0,3} (?:about|regarding|" +
            "concernant|a propos|au sujet|sur(?! (?:la |le |les |l')?(?:plage|port|quais?|terrasse|toit|pont|bateau|" +
            "marche|place|colline|cote|rive|sable|sentier|chemin|route|lac|riviere)$E))$E"
    )

    private val NOTED_ABOUT = Regex("$B(?:$NOTED) (?:about|on|sur|concernant|a propos)$E")

    private val OWN_ANY = Regex("$B(?:$DONE|$DONE_NEAR|$NOTED|$MINE_LIVED|$MEMORIES|$ADJECTIVE_ANY|$MOOD_ALONE)$E")
    private val OWN_STAY = Regex("$B(?:$MINE_STAY)$E")

    /**
     * A question opening on the place, maybe on a time before it, a comma, colon or dash after, then
     * something I did ("La soirée karaoké à Shibuya, …", "That weekend in Le Marais, was I…", "Tokyo — what
     * was the best thing I ate?").
     */
    private const val LEAD = "^(?:(?:and|so|et|alors|du coup|bon) )?"
    private const val OPENER =
        "(?:(?:(?:the|my|our|that|this|le|la|les|mon|ma|mes|notre|nos|ce|cette|ces|l') )?" +
            "(?:$EN_TIMES|$FR_TIMES|$EN_STATE|$FR_STATE)(?: $WORD)? )?"
    private const val OPENING_END = "(?: $WORD){0,2} ?[,:;\u2014\u2013]"

    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")

    /**
     * Whether [question] may ask about my own time somewhere (R46): something I did, felt or saw, my days,
     * mood or memories, my trip told in a past, and never a stay to come, advice, an errand, a plan said
     * politely, or a fact such as a number, an address or a price. A sieve before the notes are read:
     * [match] then wants the place tied to it.
     */
    fun aboutOwnTime(question: String): Boolean = ownTime(fold(question))

    private fun ownTime(text: String): Boolean =
        !FUTURE.containsMatchIn(text) && !FACT.containsMatchIn(text) && !ERRAND.containsMatchIn(text) &&
            !ADVICE.containsMatchIn(text) && !POLITE.containsMatchIn(text) && !TOPIC.containsMatchIn(text) &&
            (OWN_ANY.containsMatchIn(text) || (OWN_STAY.containsMatchIn(text) && PAST.containsMatchIn(text)))

    /**
     * The place [question] names among [known] (each day's places, as the daily notes list them), or
     * null. The place must be where my own time was (R46): after what I did, felt or saw ("what did I do in
     * Tokyo", "j'ai fait quoi à Lyon"; up to three plain words between), right after being somewhere ("was
     * I happy in Lyon"), right after my days, mood or memories, or my trip told in a past ("mon dernier
     * séjour à Lyon, c'était comment ?"), inside my trip ("how did the Lyon trip go", "what did we do on the
     * Lyon trip"), or opening the question before something I did ("À Lyon, qu'est-ce que j'ai fait ?").
     * "Who's my dentist in Tokyo?", "qu'ai-je écrit sur Tokyo ?" and "what did I put in the Tokyo folder?"
     * ask the notes; what I wrote about a place counts only when written while I was there. Several names
     * found: the longest, then the one with the most days.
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
        val named = "(?:$ARTICLE)?($names)$E$NOT_A_NAME_FOR"
        val cues = if (ENGLISH.containsMatchIn(text)) CUES_EN else CUES
        val past = PAST.containsMatchIn(text)
        val mine = if (past) "$MINE_LIVED|$MINE_STAY|$MEMORIES" else "$MINE_LIVED|$MEMORIES"
        val found = HashSet<String>()
        // Each pattern names the place in one group; a pattern with alternatives, in the group that matched.
        fun findIn(pattern: String) = Regex(pattern).findAll(text).forEach { match ->
            match.groups.drop(1).firstNotNullOfOrNull { it?.value }?.let { found += it }
        }
        val mineSur = "$MINE_GUARD(?:mes|ma|mon|nos|notre) (?:$FR_ADJ )?" + (if (past) FR_TIMES else FR_LIVED) + FR_POST
        findIn("$B(?:(?:(?:$DONE)$ASKED$PUNCT$FILLERS|(?:$DONE_NEAR)$PUNCT|(?:$NOTED)$PUNCT) $cues|(?:$SUR_PRESENT) sur) $named")
        findIn("$B(?:(?:$mine)$PUNCT (?:$cues|of|from|de|du|des)|(?:$mineSur) sur) $named$NOT_COMING")
        findIn("$B(?:how (?:did|was|were) (?:my|our|the)|(?:$DONE)$ASKED$FILLERS (?:on|during|from) (?:my|our|the|that)) ($names) $EN_TIMES$E")
        findIn("$MOOD_ALONE $cues $named")
        if (whileThere) findIn("$B(?:$cues|about|of|on|de|du|des) $named")
        // An opening place is what I did there, said after it; never what I wrote about it, nor a stay to come.
        findIn("$LEAD$OPENER(?:$cues )?$named$NOT_COMING$OPENING_END(?=.*$B(?:$DONE|$DONE_NEAR|$MOOD_SAID|$MEMORIES)$E)")
        val place = found.maxWithOrNull(compareBy<String>({ it.length }, { daysOf.getValue(it).size }, { it }))
            ?: return null
        val days = daysOf.getValue(place).sortedDescending()
        return Match(shownAs.getValue(place), days, days.associateWith { known[it].orEmpty() })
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

    /** The question as Nano gets it: answered from the days spent in [place] only, those of the time [asked] when it names one. */
    fun ask(question: String, place: String, asked: AskedTime? = null): String =
        "$question\n\nVoici les journées de mes notes passées à $place${asked?.let { " ${it.inFrench()}" }.orEmpty()}, " +
            "de la plus récente à la plus ancienne. " +
            "Réponds à la question à partir de ces journées seulement : ce que j'y ai fait, pensé et ressenti. " +
            "Ne cite que ce que ces journées contiennent.\n\n" +
            AiLanguage.DIRECTIVE

    /**
     * The answer when no day was spent there in the month asked (15.1's CM), said as it is, in the answers'
     * French: nothing for Nano to read. The place stands apart, so that any name reads right ("Le Mans").
     */
    fun none(match: Match): String =
        "Je ne trouve aucune journée pour ${match.place}${match.asked?.let { " ${it.inFrench()}" }.orEmpty()} dans tes notes."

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
