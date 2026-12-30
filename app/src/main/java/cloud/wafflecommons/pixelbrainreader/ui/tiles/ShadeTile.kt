package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import cloud.wafflecommons.pixelbrainreader.R
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.ui.capture.CaptureTileService
import cloud.wafflecommons.pixelbrainreader.ui.focus.FocusTileService
import cloud.wafflecommons.pixelbrainreader.ui.games.GameTileService
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModeTileButtons
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModeTileService
import cloud.wafflecommons.pixelbrainreader.ui.work.MissionLogTileService
import cloud.wafflecommons.pixelbrainreader.widget.ui.WidgetNav

/**
 * The app's Quick Settings tiles, in the order Settings › Quick Settings tiles lists them: 15.1's five
 * (QT, the owner's answers of 2026-12-30), then the five from before, kept as they were. `ShadeTileTest`
 * checks this list against the manifest.
 *
 * Android remembers a tile the owner added by its service's class name: a tile's class is never renamed
 * nor moved, or it leaves their shade.
 */
enum class ShadeTile(
    /** Its name in the preferences: never renamed. */
    val key: String,
    val service: Class<out TileService>,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    /** What it does, for its row in Settings. */
    val does: String,
    /** The screen a long press opens: a [WidgetNav] key. */
    val screen: String,
    /** The phone's alone: another device neither writes these nor holds them (settled decision #18). */
    val phoneOnly: Boolean = true,
    /**
     * An "active" tile (the manifest's `ACTIVE_TILE`): the shade shows what it kept of it at once, and
     * [ActiveTiles] asks for a new look when something changes. What such a tile says is read on the locked
     * phone too, so it is never a title nor a mood. The other tiles are read each time the shade opens, and
     * Android connects to three of them at a time: a fourth would wait some seconds.
     */
    val active: Boolean = false,
    /**
     * For a tile that acts at a tap, rather than opening something: its icon in a button, as Wi-Fi's (the
     * owner's word of 2026-12-30). The Mode tile acts too: its buttons are [ModeTileButtons], one per icon.
     */
    val button: Button? = null
) {
    CALENDAR(
        "calendar", CalendarTileService::class.java, R.string.tile_calendar_label, R.drawable.ic_tile_calendar,
        "Your next event and the time left. A tap shows today and tomorrow over what's on screen.",
        WidgetNav.SCREEN_DAILY, phoneOnly = false
    ),
    MOOD(
        "mood", MoodTileService::class.java, R.string.tile_mood_label, R.drawable.ic_tile_mood,
        "Your last mood. A tap opens the faces over what's on screen.",
        WidgetNav.SCREEN_MOOD
    ),
    TODAY(
        "today", TodayTileService::class.java, R.string.tile_today_label, R.drawable.ic_tile_today,
        "What's left of today's habits and tasks. A tap opens the list to tick.",
        WidgetNav.SCREEN_DAILY, active = true
    ),
    SYNC(
        "sync", SyncTileService::class.java, R.string.tile_sync_label, R.drawable.ic_tile_sync,
        "When the last sync was. A tap syncs, without opening the app.",
        WidgetNav.SCREEN_CHANGED_FILES, active = true, button = Button(R.drawable.ic_tile_sync_button, R.drawable.ic_tile_sync_button_on)
    ),
    SHARE_SAFE(
        "share_safe", ShareSafeTileService::class.java, R.string.tile_share_safe_label, R.drawable.ic_tile_share_safe,
        "Hides your moods, your health and your meetings' titles while you show or share the screen.",
        WidgetNav.SCREEN_MODES, phoneOnly = false, active = true,
        button = Button(R.drawable.ic_tile_share_safe_button, R.drawable.ic_tile_share_safe_button_on)
    ),
    MODE(
        "mode", ModeTileService::class.java, R.string.tile_mode_label, R.drawable.ic_tile_work,
        "The mode now. A tap goes to the next one.",
        WidgetNav.SCREEN_MODES
    ),
    CAPTURE(
        "capture", CaptureTileService::class.java, R.string.tile_capture_label, R.drawable.ic_tile_capture,
        "A note for the inbox, over the locked phone too.",
        WidgetNav.SCREEN_TILES, phoneOnly = false
    ),
    LOG(
        "log", MissionLogTileService::class.java, R.string.tile_log_label, R.drawable.ic_tile_log,
        "A new entry in the mission log.",
        WidgetNav.SCREEN_WORK
    ),
    FOCUS(
        "focus", FocusTileService::class.java, R.string.tile_focus_label, R.drawable.ic_tile_focus,
        "Starts a focus session of 50 minutes, or stops it.",
        WidgetNav.SCREEN_TILES, button = Button(R.drawable.ic_tile_focus_button, R.drawable.ic_tile_focus_button_on)
    ),
    GAME(
        "game", GameTileService::class.java, R.string.tile_game_label, R.drawable.ic_tile_game,
        "Starts a session of the game you played last, or stops it.",
        WidgetNav.SCREEN_GAMES, button = Button(R.drawable.ic_tile_game_button, R.drawable.ic_tile_game_button_on)
    );

    /**
     * The icon in its button, off and on. Android gives a second tap target to five of its own tiles alone
     * (Wi-Fi, Bluetooth, mobile data, Modes, the torch): an app's tile is one target, so this is a drawing.
     */
    class Button(@param:DrawableRes private val off: Int, @param:DrawableRes private val on: Int) {
        fun icon(on: Boolean): Int = if (on) this.on else off
    }

    /** Its icon in the shade, in its button when it has one. */
    @DrawableRes
    fun shown(on: Boolean): Int = button?.icon(on) ?: icon

    fun component(context: Context): ComponentName = ComponentName(context, service)

    /** Whether this device can use it; Capture writes the inbox, which a second device does too. */
    fun usable(): Boolean = if (this == CAPTURE) !VaultWriteGate.readOnlyDevice else !phoneOnly || !VaultWriteGate.readOnly

    companion object {
        /** The tile of the service [className]; null for anything else. */
        fun of(className: String?): ShadeTile? = entries.firstOrNull { it.service.name == className }
    }
}
