package cloud.wafflecommons.pixelbrainreader.data.games

/**
 * Matching game names (pure): a PSN title to a page, and a Timeline line to a page. Names are
 * compared normalised (lower case, ™ ® © and the invisible formatting characters of
 * [isInvisibleFormat] dropped, every other non-letter, non-digit a space), as whole words, the
 * longest name winning: "GLASS TOWER ONLINE" is the Glass Tower Online page, not the Glass Tower one.
 * Spaces stand in for word boundaries, so the JVM tests and Android's ICU agree.
 */
object GameNames {

    fun normalize(name: String): String = buildString {
        for (ch in name.lowercase()) {
            when {
                // 13.4: dropped, not made a space, so a word split by a zero-width character still matches.
                isInvisibleFormat(ch) -> Unit
                ch == '™' || ch == '®' || ch == '©' -> Unit
                // An apostrophe joins its word ("demon's"), whichever quote the source used.
                ch == '\'' || ch == '’' -> Unit
                ch.isLetterOrDigit() -> append(ch)
                else -> append(' ')
            }
        }
    }.split(' ').filter { it.isNotEmpty() }.joinToString(" ")

    /**
     * The page a console title (PSN's or, 13.3, Xbox's) belongs to: a page name equal to the
     * title's, or the first words of it ("BRICK® Wars™: The Saga" → a page called
     * "Brick Wars"). A page marked `game_match: exact` ([GamePage.exactName]) answers to its exact
     * names only. Null when none, or when two pages tie on the longest name.
     */
    fun pageForTitle(psnName: String, pages: List<GamePage>): GamePage? {
        val title = normalize(psnName)
        if (title.isEmpty()) return null
        return longest(pages) { page, candidate ->
            title == candidate || (!page.exactName && title.startsWith("$candidate "))
        }
    }

    /**
     * The page that waits ([waiting]) for the game called [title] (15.1, PL): its own ([ownBy]), the closest by
     * name; null when none is, or when one of the pages [there] is it as closely.
     */
    fun waitingFor(title: String, waiting: List<GamePage>, there: List<GamePage>): GamePage? {
        val closest = waiting.maxOfOrNull { ownBy(title, it) }?.takeIf { it > 0 } ?: return null
        if (there.any { ownBy(title, it) >= closest }) return null
        return waiting.filter { ownBy(title, it) == closest }.minByOrNull { it.path }
    }

    /**
     * How surely [page] is [title]'s own: 2 when one of its names, or its file's, is the same; 1 when they are
     * once the platform marks at their ends are left out ([platformFree]; never a page marked `game_match:
     * exact`, nor a game's VR version for the game); else 0. Stricter than [pageForTitle], which takes a sequel
     * by its first words.
     */
    private fun ownBy(title: String, page: GamePage): Int {
        val wanted = normalize(title)
        if (wanted.isEmpty()) return 0
        val names = (page.names + page.key).map(::normalize)
        return when {
            wanted in names -> 2
            page.exactName -> 0
            names.any { platformFree(it) == platformFree(wanted) && inVr(it) == inVr(wanted) } -> 1
            else -> 0
        }
    }

    private fun inVr(normalized: String): Boolean = normalized.split(' ').any { it in VR }

    private val VR = setOf("vr", "vr2", "psvr", "psvr2")

    /**
     * True when some page answers to [title] by its names: [pageForTitle], or a name equal to it or
     * (on a page not marked exact) the first words of it, a tie between two pages included. What a
     * title needs to get no page of its own (XB4).
     */
    internal fun answered(title: String, pages: List<GamePage>): Boolean {
        if (pageForTitle(title, pages) != null) return true
        val name = normalize(title)
        if (name.isEmpty()) return false
        return pages.any { page ->
            page.names.map(::normalize).any { it.isNotEmpty() && (name == it || (!page.exactName && name.startsWith("$it "))) }
        }
    }

    /**
     * The page named exactly [title] (13.7, the owner's A15): one of its names or aliases equal to
     * it, normalised; when two are, the first by title, then by path. New game refuses such a title
     * and offers that page; a title a page answers only by its first words is asked about instead.
     */
    internal fun namedExactly(title: String, pages: List<GamePage>): GamePage? {
        val name = normalize(title)
        if (name.isEmpty()) return null
        return pages.filter { page -> page.names.any { normalize(it) == name } }
            .minWithOrNull(compareBy<GamePage>({ it.title.lowercase() }, { it.path }))
    }

    /**
     * The page that answers to [title] (13.7, NG: New game offers it instead of a second page):
     * [pageForTitle]'s, else, when two pages tie, the first of them by title. Null exactly when
     * [answered] is false.
     */
    internal fun answering(title: String, pages: List<GamePage>): GamePage? {
        pageForTitle(title, pages)?.let { return it }
        val name = normalize(title)
        if (name.isEmpty()) return null
        return pages.filter { page ->
            page.names.map(::normalize).any { it.isNotEmpty() && (name == it || (!page.exactName && name.startsWith("$it "))) }
        }.minWithOrNull(compareBy<GamePage>({ it.title.lowercase() }, { it.path }))
    }

    /**
     * The page [title] looks like (13.4, the owner's call; both ways since 14.1, the owner's Q90): no
     * page answers it, but one of a page's names or aliases names the same game by [looksAlike] ("Glass
     * Tower" beside a "Glass Tower Online" page and the other way round, "Glass Tower (PC)" beside a
     * "Glass Tower" one: a console that listed the game again under another name, or the base game of a
     * sequel's page). The fold asks; nothing is linked on its own. The page whose such name is closest
     * in length wins, then by title; null when none.
     */
    fun lookalike(title: String, pages: List<GamePage>): GamePage? {
        val name = normalize(title)
        if (name.isEmpty() || answered(title, pages)) return null
        return pages.mapNotNull { page ->
            page.names.filter { looksAlike(title, it) }.minOfOrNull { kotlin.math.abs(normalize(it).length - name.length) }?.let { page to it }
        }.minWithOrNull(compareBy<Pair<GamePage, Int>>({ it.second }, { it.first.title.lowercase() }))?.first
    }

    /**
     * True when [a] and [b] may name the same game (14.1, the owner's Q90): equal once a platform mark
     * at the end is left out ([platformFree]: "(PC)", "PS4 & PS5", "for Windows 10"…), or one the first
     * whole words of the other ("Glass Tower" and "Glass Tower Online"). Never on its own a link: what
     * looks alike is asked.
     */
    fun looksAlike(a: String, b: String): Boolean {
        val x = platformFree(a)
        val y = platformFree(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return x == y || x.startsWith("$y ") || y.startsWith("$x ")
    }

    /**
     * [name] normalised, without the platform marks at its end (14.1, Q90): "Glass Tower (PC)", "Glass
     * Tower PS4 & PS5" and "Glass Tower for Windows 10" are "glass tower". A name that is nothing but
     * a mark stays as it is.
     */
    fun platformFree(name: String): String {
        val words = normalize(name).split(' ').filter { it.isNotEmpty() }.toMutableList()
        var cut = true
        while (cut && words.size > 1) {
            cut = false
            if (words.last() in JOINERS) {
                words.removeAt(words.lastIndex)
                cut = true
                continue
            }
            val mark = PLATFORM_MARKS.firstOrNull { mark -> words.size > mark.size && words.takeLast(mark.size) == mark }
            if (mark != null) {
                repeat(mark.size) { words.removeAt(words.lastIndex) }
                cut = true
            }
        }
        return words.joinToString(" ")
    }

    /** The words that join two platform marks ("PS4 & PS5" reads "ps4 ps5", "PS4 and PS5" keeps its "and"). */
    private val JOINERS = setOf("and", "et")

    /** Platform marks a console adds at a title's end, normalised, the longest first. */
    private val PLATFORM_MARKS: List<List<String>> = listOf(
        "xbox one xbox series x s", "xbox series x s", "for windows 10", "windows 10 edition", "windows 11 edition",
        "xbox series x", "xbox series s", "playstation 4", "playstation 5", "playstation vr2", "playstation vr",
        "for windows", "windows edition", "windows 10", "windows 11", "xbox one", "xbox 360", "ps vr2", "ps vr",
        "playstation4", "playstation5", "psvr2", "psvr", "ps4", "ps5", "pc", "windows", "xbox", "mac", "vr"
    ).map { it.split(' ') }.sortedByDescending { it.size }

    /** The page a Timeline line names, anywhere in the line as whole words; null when none or tied. */
    fun pageInLine(line: String, pages: List<GamePage>): GamePage? {
        val text = " ${normalize(line)} "
        if (text.isBlank()) return null
        return longest(pages) { _, candidate -> text.contains(" $candidate ") }
    }

    private fun longest(pages: List<GamePage>, matches: (page: GamePage, candidate: String) -> Boolean): GamePage? {
        val hits = pages.mapNotNull { page ->
            page.names.map(::normalize).filter { it.isNotEmpty() && matches(page, it) }.maxByOrNull { it.length }
                ?.let { page to it.length }
        }
        val best = hits.maxOfOrNull { it.second } ?: return null
        val winners = hits.filter { it.second == best }.map { it.first }.distinctBy { it.path }
        return winners.singleOrNull()
    }
}
