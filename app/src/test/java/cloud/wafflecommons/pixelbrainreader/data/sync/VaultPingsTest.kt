package cloud.wafflecommons.pixelbrainreader.data.sync

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 15.0's VP: the vault pings' items, their one notice and the measured delays, pure. */
class VaultPingsTest {

    private val app = "20_Projects/21_Garden_Planner"
    private val work = "20_Projects/23_Side_Project"
    private val zone = ZoneId.of("Europe/Paris")

    private fun at(text: String): Long = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `the digest's three events become items, project by project`() {
        val news = listOf(
            ProjectNews(app, myLines = listOf("@moi Send the notes"), reports = listOf("$app/Claude/Reports/2026-12-18 Audit.md")),
            ProjectNews(work, pickedUp = listOf("Check the build"))
        )

        val items = VaultPings.items(news)

        assertEquals(
            listOf(
                PingItem(app, PingItem.Kind.LINE, "@moi Send the notes"),
                PingItem(app, PingItem.Kind.REPORT, "$app/Claude/Reports/2026-12-18 Audit.md"),
                PingItem(work, PingItem.Kind.PICKED_UP, "Check the build")
            ),
            items
        )
    }

    @Test
    fun `an item is fresh until a notice announced it`() {
        val line = PingItem(app, PingItem.Kind.LINE, "@moi Send the notes")
        val report = PingItem(app, PingItem.Kind.REPORT, "$app/Claude/Reports/Audit.md")

        assertEquals(listOf(report), VaultPings.fresh(listOf(line, report), setOf(line.key)))
        assertEquals(emptyList<PingItem>(), VaultPings.fresh(listOf(line), setOf(line.key)))
        // The same text in another project, or as another event, is another item.
        val elsewhere = PingItem(work, PingItem.Kind.LINE, "@moi Send the notes")
        val picked = PingItem(app, PingItem.Kind.PICKED_UP, "@moi Send the notes")
        assertEquals(listOf(elsewhere, picked), VaultPings.fresh(listOf(elsewhere, picked), setOf(line.key)))
    }

    @Test
    fun `the notice speaks the sync digest's words, each item with its project`() {
        assertEquals("☐ @moi Send the notes · Garden Planner", VaultPings.line(PingItem(app, PingItem.Kind.LINE, "@moi Send the notes")))
        assertEquals("📄 2026-12-18 Audit · Garden Planner", VaultPings.line(PingItem(app, PingItem.Kind.REPORT, "$app/Claude/Reports/2026-12-18 Audit.md")))
        assertEquals("✓ Picked up: Check the build · Side Project", VaultPings.line(PingItem(work, PingItem.Kind.PICKED_UP, "Check the build")))
    }

    @Test
    fun `one item makes a one-line notice, several a counted one`() {
        val one = VaultPings.notice(listOf(PingItem(app, PingItem.Kind.LINE, "@moi Send the notes"))) { false }!!
        assertEquals("From the desktop", one.title)
        assertEquals("☐ @moi Send the notes · Garden Planner", one.text)
        assertEquals(1, one.count)
        assertEquals(0, one.more)

        val two = VaultPings.notice(
            listOf(PingItem(app, PingItem.Kind.LINE, "@moi Send the notes"), PingItem(work, PingItem.Kind.PICKED_UP, "Check the build"))
        ) { false }!!
        assertEquals("From the desktop · 2 new", two.title)
        assertEquals("☐ @moi Send the notes · Garden Planner · +1 more", two.text)
        assertEquals(2, two.lines.size)

        assertNull(VaultPings.notice(emptyList()) { false })
    }

    @Test
    fun `past five lines the notice counts the rest`() {
        val items = (1..8).map { PingItem(app, PingItem.Kind.LINE, "@moi Task $it") }

        val notice = VaultPings.notice(items) { false }!!

        assertEquals(VaultPings.MAX_LINES, notice.lines.size)
        assertEquals(3, notice.more)
        assertEquals(8, notice.count)
        assertEquals("From the desktop · 8 new", notice.title)
        assertEquals("+3 more", notice.bigLines.last())
    }

    @Test
    fun `screen-share safe keeps a hidden project's text out and counts it`() {
        val items = listOf(
            PingItem(app, PingItem.Kind.LINE, "@moi Send the notes"),
            PingItem(work, PingItem.Kind.LINE, "@moi Call about the contract"),
            PingItem(work, PingItem.Kind.REPORT, "$work/Claude/Reports/Review.md")
        )

        val notice = VaultPings.notice(items) { it == work }!!

        assertEquals(listOf("☐ @moi Send the notes · Garden Planner", "2 hidden by screen-share safe"), notice.bigLines)
        assertEquals(3, notice.count)
        // "+N more" counts the items the first line leaves out, the hidden ones too.
        assertEquals("☐ @moi Send the notes · Garden Planner · +2 more", notice.text)
        // Everything hidden: the count only.
        val hidden = VaultPings.notice(items.drop(1)) { true }!!
        assertEquals("2 hidden by screen-share safe", hidden.text)
    }

    @Test
    fun `the hidden count is never left out and +N more counts items`() {
        val items = (1..8).map { PingItem(app, PingItem.Kind.LINE, "@moi Task $it") } +
            (1..2).map { PingItem(work, PingItem.Kind.LINE, "@moi Work $it") }

        val notice = VaultPings.notice(items) { it == work }!!

        // Four items, then the four left out, then the hidden two: five lines listed at most.
        assertEquals((1..4).map { "☐ @moi Task $it · Garden Planner" } + listOf("+4 more", "2 hidden by screen-share safe"), notice.bigLines)
        assertEquals(VaultPings.MAX_LINES, notice.lines.size + 1)
        assertEquals("☐ @moi Task 1 · Garden Planner · +9 more", notice.text)
        assertEquals("From the desktop · 10 new", notice.title)
    }

    @Test
    fun `a read-only device names the notice for GitHub, the phone's pushes waiting there too`() {
        val items = listOf(PingItem(app, PingItem.Kind.LINE, "@moi Send the notes"), PingItem(work, PingItem.Kind.PICKED_UP, "Check the build"))

        val notice = VaultPings.notice(items, VaultPings.name(readOnly = true)) { false }!!

        assertEquals("New on GitHub", notice.name)
        assertEquals("New on GitHub · 2 new", notice.title)
        assertEquals("From the desktop", VaultPings.name(readOnly = false))
    }

    @Test
    fun `the delays keep the newest thirty and their median`() {
        val delays = (1L..35L).fold(emptyList<Long>()) { kept, minutes -> VaultPings.withDelay(kept, minutes) }

        assertEquals(VaultPings.MAX_DELAYS, delays.size)
        assertEquals(6L, delays.first())
        assertEquals(35L, delays.last())
        assertEquals(20L, VaultPings.median(delays))
        assertEquals(3L, VaultPings.median(listOf(9L, 3L, 1L)))
        assertNull(VaultPings.median(emptyList()))
        // A desktop clock ahead of the phone's counts as no delay.
        assertEquals(listOf(0L), VaultPings.withDelay(emptyList(), -4))
    }

    @Test
    fun `Settings says when the last look was and how long the pings took`() {
        val now = at("2026-12-18T14:00")

        assertEquals("No look at GitHub yet.", VaultPings.statusLine(PingState(), now, zone))
        assertEquals("Last look at 13:52.", VaultPings.statusLine(PingState(lastLookAt = at("2026-12-18T13:52")), now, zone))
        assertEquals(
            "The last look, on 17 Dec at 23:40, couldn't reach GitHub.",
            VaultPings.statusLine(PingState(lastLookAt = at("2026-12-17T23:40"), lastLookFailed = true), now, zone)
        )
        assertEquals(
            "Last look at 13:52. 3 pings so far, a median of 9 min after the desktop's commit.",
            VaultPings.statusLine(PingState(lastLookAt = at("2026-12-18T13:52"), delays = listOf(4, 9, 31)), now, zone)
        )
        assertEquals(
            "Last look at 13:52. 1 ping so far, a median of 1 h 05 after the desktop's commit.",
            VaultPings.statusLine(PingState(lastLookAt = at("2026-12-18T13:52"), delays = listOf(65)), now, zone)
        )
        assertEquals(
            "Last look at 13:52. 1 ping so far, a median of 2 h after the desktop's commit.",
            VaultPings.statusLine(PingState(lastLookAt = at("2026-12-18T13:52"), delays = listOf(120)), now, zone)
        )
        assertEquals(
            "Last look at 13:52. 1 ping so far, a median of less than a minute after the desktop's commit.",
            VaultPings.statusLine(PingState(lastLookAt = at("2026-12-18T13:52"), delays = listOf(0)), now, zone)
        )
    }
}
