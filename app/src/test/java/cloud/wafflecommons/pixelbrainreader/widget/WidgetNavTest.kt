package cloud.wafflecommons.pixelbrainreader.widget

import cloud.wafflecommons.pixelbrainreader.ui.main.V11Routes
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetNavTest {

    @Test
    fun `the projects screen key is whitelisted, unknown keys are not`() {
        assertEquals(V11Routes.PROJECTS, WidgetNav.screenToRoute(WidgetNav.SCREEN_PROJECTS))
        // The Projects widget's hand-off action opens the composer with no project chosen yet.
        assertEquals("handoff", WidgetNav.screenToRoute(WidgetNav.SCREEN_HANDOFF))
        assertEquals(V11Routes.PROJECTS, WidgetNav.screenToRoute(" Projects "))
        assertNull(WidgetNav.screenToRoute("project?root=20_Projects/x"))
        assertNull(WidgetNav.screenToRoute(null))
    }

    @Test
    fun `a meeting's prep opens only on a timeline entry's id`() {
        val id = "3f0c1d2e-4b5a-4c6d-8e7f-901234567890"
        assertEquals("meeting_prep?entry=$id", WidgetNav.screenToRoute(WidgetNav.SCREEN_MEETING_PREP, id))
        assertNull(WidgetNav.screenToRoute(WidgetNav.SCREEN_MEETING_PREP, null))
        assertNull(WidgetNav.screenToRoute(WidgetNav.SCREEN_MEETING_PREP, "settings"))
        assertNull(WidgetNav.screenToRoute(WidgetNav.SCREEN_MEETING_PREP, "$id&root=../x"))
        assertNull(WidgetNav.screenToRoute(WidgetNav.SCREEN_MEETING_PREP, "3f0c1d2e-4b5a-4c6d-8e7f-90123456789")) // too short
    }

    @Test
    fun `a review notification opens a fixed route, never a path`() {
        // 14.1 (Q88): the weekly review's key leads nowhere.
        assertNull(WidgetNav.screenToRoute("weekly_review"))
        assertEquals("review_note/monthly", WidgetNav.screenToRoute(WidgetNav.SCREEN_MONTHLY_REPORT))
        // 13.6 (WM1): the security watch's week note, found by the app too.
        assertEquals("review_note/security", WidgetNav.screenToRoute(WidgetNav.SCREEN_SECURITY_WATCH))
        assertEquals("review_note/security", WidgetNav.screenToRoute(WidgetNav.SCREEN_SECURITY_WATCH, "20_Projects/x.md"))
        // A parameter is ignored: the app finds the note itself.
        assertEquals("review_note/monthly", WidgetNav.screenToRoute(WidgetNav.SCREEN_MONTHLY_REPORT, "3f0c1d2e-4b5a-4c6d-8e7f-901234567890"))
        assertNull(WidgetNav.screenToRoute("review_note/../settings"))
        assertNull(WidgetNav.screenToRoute("review_note/weekly"))
    }

    @Test
    fun `the vault pings' notice opens Daily and asks a sync through the app's own alias only (15_0, VP)`() {
        val alias = WidgetNav.VAULT_PING_ALIAS
        assertEquals("daily_note", WidgetNav.screenToRoute(WidgetNav.SCREEN_VAULT_PING))
        assertEquals("daily_note", WidgetNav.screenToRoute(WidgetNav.SCREEN_VAULT_PING, "20_Projects/x.md"))
        assertTrue(WidgetNav.syncsOnOpen(WidgetNav.SCREEN_VAULT_PING, alias))
        // Another app can reach MainActivity (it is exported), never the alias: Daily opens, no sync.
        assertFalse(WidgetNav.syncsOnOpen(WidgetNav.SCREEN_VAULT_PING, "cloud.wafflecommons.pixelbrainreader.MainActivity"))
        assertFalse(WidgetNav.syncsOnOpen(WidgetNav.SCREEN_VAULT_PING, null))
        assertFalse(WidgetNav.syncsOnOpen(WidgetNav.SCREEN_DAILY, alias))
        assertFalse(WidgetNav.syncsOnOpen(null, alias))
        assertFalse(WidgetNav.syncsOnOpen("vault_ping/../settings", alias))
        // The alias the manifest declares, under the activities' package.
        assertEquals(cloud.wafflecommons.pixelbrainreader.MainActivity::class.java.name.substringBeforeLast('.') + ".VaultPingOpen", alias)
    }

    @Test
    fun `a second device's hold in the phone's places opens Changed files, never a path (15_0's SD8)`() {
        assertEquals(SettingsRoutes.CHANGED_FILES, WidgetNav.screenToRoute(WidgetNav.SCREEN_CHANGED_FILES))
        assertEquals(SettingsRoutes.CHANGED_FILES, WidgetNav.screenToRoute(WidgetNav.SCREEN_CHANGED_FILES, "20_Projects/x.md"))
    }

    @Test
    fun `the tiles' pages (15_1's QT) are fixed routes, never a path`() {
        assertEquals("sync_conflicts", WidgetNav.screenToRoute(WidgetNav.SCREEN_SYNC_CONFLICT, "20_Projects/x.md"))
        assertEquals(SettingsRoutes.TILES, WidgetNav.screenToRoute(WidgetNav.SCREEN_TILES, "20_Projects/x.md"))
    }

    @Test
    fun `the running session's map opens a fixed route, never a path`() {
        assertEquals("game_map", WidgetNav.screenToRoute(WidgetNav.SCREEN_GAME_MAP))
        assertEquals("game_map", WidgetNav.screenToRoute(WidgetNav.SCREEN_GAME_MAP, "3f0c1d2e-4b5a-4c6d-8e7f-901234567890"))
        assertNull(WidgetNav.screenToRoute("game_map?page=99_Private/x.md"))
    }
}

