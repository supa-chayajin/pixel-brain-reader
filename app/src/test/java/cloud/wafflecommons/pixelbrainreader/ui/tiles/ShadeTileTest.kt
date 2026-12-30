package cloud.wafflecommons.pixelbrainreader.ui.tiles

import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The app's tiles (15.1's QT) as Settings lists them, against the manifest, which is what Android reads. */
class ShadeTileTest {

    @After
    fun tearDown() = VaultWriteGate.follow(DeviceKind.PHONE)

    private class Declared(val label: String, val icon: String, val active: Boolean, val permission: String)

    private val declared: Map<String, Declared> = run {
        val file = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.isFile }
        val services = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("service")
        (0 until services.length).map { services.item(it) as Element }
            .filter { service ->
                val actions = service.getElementsByTagName("action")
                (0 until actions.length).any { (actions.item(it) as Element).getAttribute("android:name") == "android.service.quicksettings.action.QS_TILE" }
            }
            .associate { service ->
                val metas = service.getElementsByTagName("meta-data")
                "cloud.wafflecommons.pixelbrainreader" + service.getAttribute("android:name") to Declared(
                    label = service.getAttribute("android:label").removePrefix("@string/"),
                    icon = service.getAttribute("android:icon").removePrefix("@drawable/"),
                    active = (0 until metas.length).map { metas.item(it) as Element }.any {
                        it.getAttribute("android:name") == "android.service.quicksettings.ACTIVE_TILE" && it.getAttribute("android:value") == "true"
                    },
                    permission = service.getAttribute("android:permission")
                )
            }
    }

    @Test
    fun `every tile of the manifest is listed, with its name, its icon and its kind`() {
        assertEquals(declared.keys, ShadeTile.entries.map { it.service.name }.toSet())
        ShadeTile.entries.forEach { tile ->
            val there = declared.getValue(tile.service.name)
            assertEquals(tile.key, R.string::class.java.getField(there.label).getInt(null), tile.label)
            assertEquals(tile.key, R.drawable::class.java.getField(there.icon).getInt(null), tile.icon)
            assertEquals("${tile.key}: the shade keeps the last words of an active tile alone", there.active, tile.active)
            assertEquals("${tile.key}: Android alone binds it", "android.permission.BIND_QUICK_SETTINGS_TILE", there.permission)
        }
    }

    @Test
    fun `the keys and the classes Android and the preferences remember don't change`() {
        assertEquals(
            listOf(
                "calendar" to "ui.tiles.CalendarTileService", "mood" to "ui.tiles.MoodTileService", "today" to "ui.tiles.TodayTileService",
                "sync" to "ui.tiles.SyncTileService", "share_safe" to "ui.tiles.ShareSafeTileService", "mode" to "ui.modes.ModeTileService",
                "capture" to "ui.capture.CaptureTileService", "log" to "ui.work.MissionLogTileService", "focus" to "ui.focus.FocusTileService",
                "game" to "ui.games.GameTileService"
            ),
            ShadeTile.entries.map { it.key to it.service.name.removePrefix("cloud.wafflecommons.pixelbrainreader.") }
        )
    }

    @Test
    fun `at most three of the new tiles are read as the shade opens, and none that keeps its words shows a title or a mood`() {
        assertEquals(setOf(ShadeTile.TODAY, ShadeTile.SYNC, ShadeTile.SHARE_SAFE), ShadeTile.entries.filter { it.active }.toSet())
    }

    @Test
    fun `a long press opens a screen the app knows`() {
        ShadeTile.entries.forEach { assertNotNull(it.key, WidgetNav.screenToRoute(it.screen)) }
        assertEquals(ShadeTile.GAME, ShadeTile.of("cloud.wafflecommons.pixelbrainreader.ui.games.GameTileService"))
        assertNull(ShadeTile.of("com.example.OtherTile"))
        assertNull(ShadeTile.of(null))
    }

    @Test
    fun `another device is offered what works there alone`() {
        assertEquals(ShadeTile.entries.toSet(), ShadeTile.entries.filter { it.usable() }.toSet())
        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        assertEquals(setOf(ShadeTile.CALENDAR, ShadeTile.SHARE_SAFE), ShadeTile.entries.filter { it.usable() }.toSet())
        VaultWriteGate.follow(DeviceKind.SECOND)
        assertEquals(setOf(ShadeTile.CALENDAR, ShadeTile.SHARE_SAFE, ShadeTile.CAPTURE), ShadeTile.entries.filter { it.usable() }.toSet())
    }

    @Test
    fun `each says what it does in a line or two`() {
        ShadeTile.entries.forEach { tile ->
            assertTrue(tile.key, tile.does.endsWith(".") && tile.does.length <= 100)
            assertFalse(tile.key, tile.does.contains('\n'))
        }
    }

    @Test
    fun `a tile that acts at a tap has its icon in a button, one that opens something is flat`() {
        val buttons = ShadeTile.entries.filter { it.button != null }
        // The Mode tile's are one per icon: ModeTileButtonsTest.
        assertEquals(listOf(ShadeTile.SYNC, ShadeTile.SHARE_SAFE, ShadeTile.FOCUS, ShadeTile.GAME), buttons)
        buttons.forEach { tile ->
            val name = R.drawable::class.java.fields.first { it.getInt(null) == tile.icon }.name
            assertEquals(R.drawable::class.java.getField("${name}_button").getInt(null), tile.shown(on = false))
            assertEquals(R.drawable::class.java.getField("${name}_button_on").getInt(null), tile.shown(on = true))
        }
        assertEquals(ShadeTile.MOOD.icon, ShadeTile.MOOD.shown(on = true))
    }
}
