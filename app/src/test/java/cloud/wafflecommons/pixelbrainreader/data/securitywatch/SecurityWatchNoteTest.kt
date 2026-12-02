package cloud.wafflecommons.pixelbrainreader.data.securitywatch

import cloud.wafflecommons.pixelbrainreader.data.review.ReviewWeek
import cloud.wafflecommons.pixelbrainreader.data.vault.FrontmatterLines
import cloud.wafflecommons.pixelbrainreader.data.work.StatusColumn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SecurityWatchNoteTest {

    private val workFolders = listOf("20_Projects/41_Example_Work", "20_Projects/42_Other_Work")

    @Test
    fun `the note lives in the first work folder, the inbox without one, named by its ISO week`() {
        val week = ReviewWeek.of(LocalDate.of(2026, 11, 30))
        assertEquals("20_Projects/41_Example_Work/Security watch/2026-W49.md", SecurityWatchNote.path(week, workFolders))
        assertEquals("00_Inbox/Security watch/2026-W49.md", SecurityWatchNote.path(week, emptyList()))
        // The week-based year: the first days of January can belong to the year before.
        assertEquals("00_Inbox/Security watch/2026-W53.md", SecurityWatchNote.path(ReviewWeek.of(LocalDate.of(2027, 1, 1)), emptyList()))
        assertEquals("00_Inbox/Security watch/2026-W01.md", SecurityWatchNote.path(ReviewWeek.of(LocalDate.of(2025, 12, 29)), emptyList()))
    }

    @Test
    fun `a note's week reads back from its path, and nothing else does`() {
        val folder = SecurityWatchNote.folder(workFolders)
        assertEquals(ReviewWeek(2026, 49), SecurityWatchNote.weekOf("$folder/2026-W49.md", folder))
        assertNull(SecurityWatchNote.weekOf("$folder/2026-W49 (2).md", folder))
        assertNull(SecurityWatchNote.weekOf("$folder/notes.md", folder))
        assertNull(SecurityWatchNote.weekOf("00_Inbox/Security watch/2026-W49.md", folder))
        assertNull(SecurityWatchNote.weekOf("$folder/2026-W60.md", folder))
    }

    private val run = SecurityWatchRun(
        watchlist = Watchlist(
            packages = listOf(
                WatchedPackage("Maven", "org.example:widget", "1.4.2"),
                WatchedPackage("PyPI", "example-lib"),
                WatchedPackage("npm", "@example/tool")
            ),
            unreadable = 2
        ),
        results = listOf(
            PackageResult.Found(
                WatchedPackage("Maven", "org.example:widget", "1.4.2"),
                listOf(
                    Advisory(
                        id = "GHSA-aaaa-bbbb-cccc",
                        summary = "Widget parses untrusted input",
                        severity = "HIGH",
                        affected = listOf("< 1.4.3"),
                        fixed = listOf("1.4.3"),
                        published = LocalDate.of(2026, 11, 20)
                    )
                )
            ),
            PackageResult.Found(WatchedPackage("PyPI", "example-lib"), emptyList()),
            PackageResult.Failed(WatchedPackage("npm", "@example/tool"), transient = true)
        )
    )

    @Test
    fun `the note is French, with each advisory's id linked to osv dev, its summary, severity and versions`() {
        val week = ReviewWeek(2026, 49)
        val path = SecurityWatchNote.path(week, workFolders)

        val note = SecurityWatchNote.render(week, run, LocalDate.of(2026, 11, 30), path)

        assertEquals("Veille sécurité — semaine 49 (2026)", FrontmatterLines.get(note, "title"))
        assertEquals("2026-W49", FrontmatterLines.get(note, "week"))
        assertEquals(1, SecurityWatchNote.advisoriesOf(note))
        assertEquals("3", FrontmatterLines.get(note, "packages"))
        assertTrue(FrontmatterLines.getList(note, "tags").contains("veille-securite"))
        // Archived from the start, even in a project folder: no work tool counts it.
        assertEquals(StatusColumn.ARCHIVE, StatusColumn.of(FrontmatterLines.get(note, "status")))
        assertTrue(note.contains("# Veille sécurité — semaine 49 (2026)"))
        assertTrue(note.contains("## Maven : `org.example:widget` `1.4.2`"))
        assertTrue(note.contains("- [GHSA-aaaa-bbbb-cccc](https://osv.dev/vulnerability/GHSA-aaaa-bbbb-cccc) — Widget parses untrusted input"))
        assertTrue(note.contains("  - Gravité : `HIGH` · publiée le 2026-11-20"))
        assertTrue(note.contains("  - Versions touchées : `< 1.4.3`"))
        assertTrue(note.contains("  - Corrigée en : `1.4.3`"))
        assertTrue(note.contains("## PyPI : `example-lib`\n\nAucune alerte connue."))
        assertTrue(note.contains("## Non vérifiés\n\n- npm : `@example/tool` — osv.dev n'a pas répondu"))
        assertTrue(note.contains("- 2 lignes illisibles ignorées"))
        // No link but the advisories' own.
        assertEquals(1, Regex("""https://""").findAll(note).count())
        // Our own "<" sits in a code span, before a space: never the start of an HTML tag.
        assertFalse(Regex("""<[A-Za-z!/?]""").containsMatchIn(note))
    }

    @Test
    fun `past the listed advisories, the rest are counted`() {
        val many = (1..SecurityWatchNote.PER_PACKAGE + 4).map { n ->
            Advisory("CVE-2026-$n", "Advisory $n", null, emptyList(), emptyList(), null)
        }
        val week = ReviewWeek(2026, 49)
        val note = SecurityWatchNote.render(
            week,
            SecurityWatchRun(Watchlist(listOf(WatchedPackage("npm", "tool"))), listOf(PackageResult.Found(WatchedPackage("npm", "tool"), many, skipped = 1, truncated = true))),
            LocalDate.of(2026, 11, 30),
            SecurityWatchNote.path(week, emptyList())
        )

        assertEquals(SecurityWatchNote.PER_PACKAGE, Regex("""^- \[CVE-""", RegexOption.MULTILINE).findAll(note).count())
        assertTrue(note.contains("- … et 4 autres alertes sur osv.dev"))
        assertTrue(note.contains("seules les premières pages ont été lues"))
        assertTrue(note.contains("- 1 alerte écartée (identifiant illisible)"))
        assertTrue(note.contains("  - Corrigée en : aucune version corrigée connue"))
    }

    @Test
    fun `a package whose advisories were all left out never reads as clean`() {
        val pkg = WatchedPackage("npm", "tool")
        val week = ReviewWeek(2026, 49)
        val note = SecurityWatchNote.render(
            week,
            SecurityWatchRun(Watchlist(listOf(pkg)), listOf(PackageResult.Found(pkg, emptyList(), skipped = 2))),
            LocalDate.of(2026, 11, 30),
            SecurityWatchNote.path(week, emptyList())
        )

        assertFalse(note.contains("Aucune alerte connue"))
        assertTrue(note.contains("- 2 alertes écartées (identifiant illisible)"))
    }

    @Test
    fun `a run worth retrying is one where nothing came back and something may answer later`() {
        val pkg = WatchedPackage("npm", "tool")
        assertTrue(SecurityWatchRun(Watchlist(listOf(pkg)), listOf(PackageResult.Failed(pkg, transient = true))).worthRetrying)
        assertFalse(SecurityWatchRun(Watchlist(listOf(pkg)), listOf(PackageResult.Failed(pkg, transient = false))).worthRetrying)
        assertFalse(run.worthRetrying)
        assertEquals(1, run.advisories)
        assertEquals(1, run.unchecked)
    }

    private fun listed(vararg ids: String): String =
        ids.joinToString("\n", prefix = "---\nadvisories: ${ids.size}\n---\n") { "- [$it](https://osv.dev/vulnerability/$it) — About it" }

    @Test
    fun `the evidence line counts the weeks that start in the period and their distinct advisories`() {
        val folder = SecurityWatchNote.folder(workFolders)
        val notes = listOf(
            "$folder/2026-W45.md" to listed("GHSA-aaaa-0000-0001", "GHSA-aaaa-0000-0002"),
            // Still open a week later, and one more: counted once, so three in all.
            "$folder/2026-W46.md" to listed("GHSA-aaaa-0000-0001", "ABC-2026:0042"),
            // Its Monday is in October: not this month's.
            "$folder/2026-W44.md" to listed("GHSA-aaaa-0000-0009"),
            "$folder/notes.md" to listed("GHSA-aaaa-0000-0008"),
            "$folder/2026-W47.md" to "no frontmatter"
        )

        val figures = SecurityWatchNote.figures(notes, folder, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))

        assertEquals(SecurityWatchFigures(weeks = 3, advisories = 3), figures)
        assertNull(SecurityWatchNote.figures(emptyList(), folder, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)))
    }

    @Test
    fun `a written note's advisories read back from its links`() {
        val week = ReviewWeek(2026, 49)
        val note = SecurityWatchNote.render(week, run, LocalDate.of(2026, 11, 30), SecurityWatchNote.path(week, workFolders))
        assertEquals(setOf("GHSA-aaaa-bbbb-cccc"), SecurityWatchNote.advisoryIdsOf(note))
        // The watchlist's path sits in a code span: no reader makes it a link.
        assertTrue(note.contains("(`99_System/Security watchlist.md`)"))
    }
}
