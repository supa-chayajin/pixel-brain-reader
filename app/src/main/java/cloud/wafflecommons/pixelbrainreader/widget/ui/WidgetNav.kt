package cloud.wafflecommons.pixelbrainreader.widget.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import cloud.wafflecommons.pixelbrainreader.MainActivity
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate

/**
 * Single source of truth for how home-screen widgets and launcher shortcuts navigate into the app.
 *
 * Every entry point (a widget tap, a quick-action button, a static launcher shortcut) funnels
 * through a `pixelbrain://open?screen=<key>` (or `pixelbrain://capture`) URI that
 * [MainActivity.handleIntent] validates against [screenToRoute] BEFORE it touches the NavHost — so
 * an untrusted caller can only ever reach a whitelisted top-level route, never an arbitrary one.
 *
 * Public "screen keys" (e.g. [SCREEN_MOOD]) are intentionally decoupled from the internal NavHost
 * route strings (e.g. `"home_os"`): the keys are the stable widget/shortcut contract, the routes
 * are an implementation detail of [cloud.wafflecommons.pixelbrainreader.ui.main.MainScreen].
 */
object WidgetNav {

    const val SCHEME = "pixelbrain"
    const val HOST_OPEN = "open"
    const val HOST_CAPTURE = "capture"
    const val QUERY_SCREEN = "screen"

    // Stable, public screen keys used inside deep links + static shortcuts.
    const val SCREEN_DAILY = "daily"
    const val SCREEN_MOOD = "mood"
    const val SCREEN_HABITS = "habits"
    const val SCREEN_CHORES = "chores"
    const val SCREEN_CHAT = "chat"
    const val SCREEN_STATS = "stats"
    const val SCREEN_JOURNAL = "journal"
    const val SCREEN_SETTINGS = "settings"
    const val SCREEN_MODES = "modes"
    const val SCREEN_CONFIDENTIALITY = "confidentiality"
    const val SCREEN_WORK = "work"
    const val SCREEN_LOG = "log"
    const val SCREEN_OBJECTIVES = "objectives"
    const val SCREEN_PROJECTS = "projects"

    /** The Games tab (12.17): the game session's notification and the Games tile's long-press. */
    const val SCREEN_GAMES = "games"
    /** The running session's game map (13.2): no parameter, the app opens the game being played. */
    const val SCREEN_GAME_MAP = "game_map"
    const val SCREEN_HANDOFF = "handoff"
    /** A review notification's note (12.13): the app finds the note itself, no parameter. */
    const val SCREEN_MONTHLY_REPORT = "monthly_report"
    /** The security watch's notification (13.6, WM1): the week's note, found by the app, no parameter. */
    const val SCREEN_SECURITY_WATCH = "security_watch"
    /** The vault pings' notice (15.0's VP): Daily, then a sync ([syncsOnOpen]), no parameter. */
    const val SCREEN_VAULT_PING = "vault_ping"
    /** A second device's commit held for a change in the phone's places (15.0's SD8): Changed files. */
    const val SCREEN_CHANGED_FILES = "changed_files"
    /** The sync conflict to settle (15.1's QT): the Sync tile's tap while one waits. */
    const val SCREEN_SYNC_CONFLICT = "sync_conflict"
    /** Settings › Quick Settings tiles (15.1's QT): the long press of a tile without a page of its own. */
    const val SCREEN_TILES = "tiles"

    /**
     * The component the vault pings' notice starts (15.0's VP): a non-exported alias of MainActivity,
     * so only the app itself can ask its sync. The same address sent to MainActivity only opens Daily.
     */
    const val VAULT_PING_ALIAS = "cloud.wafflecommons.pixelbrainreader.VaultPingOpen"

    /** A meeting's prep (12.12): the only key that takes a parameter, [QUERY_ENTRY], a timeline entry's UUID. */
    const val SCREEN_MEETING_PREP = "meeting_prep"
    const val QUERY_ENTRY = "entry"

    /**
     * Maps a public screen key to the internal NavHost route, or null if unknown (→ reject). A
     * read-only device (VaultWriteGate) has no chat and no hand-off composer, and opens the mission
     * log without its add dialog.
     */
    fun screenToRoute(screen: String?, entry: String? = null): String? {
        val key = screen?.lowercase()?.trim()
        // Its parameter is a UUID or nothing: no caller reaches another route through it.
        if (key == SCREEN_MEETING_PREP) return entry?.trim()?.takeIf(::isEntryId)?.let { "meeting_prep?entry=$it" }
        if (VaultWriteGate.readOnly) {
            when (key) {
                SCREEN_CHAT, SCREEN_HANDOFF -> return null
                SCREEN_LOG -> return "mission_log?add=false"
            }
        }
        return routeOf(key)
    }

    /** A timeline entry's id: a UUID in its canonical form, nothing else. */
    internal fun isEntryId(value: String): Boolean =
        value.length == 36 && runCatching { java.util.UUID.fromString(value).toString() == value.lowercase() }.getOrDefault(false)

    private fun routeOf(key: String?): String? = when (key) {
        SCREEN_DAILY -> "daily_note"
        SCREEN_MOOD -> "mood"
        SCREEN_HABITS -> "habits"
        SCREEN_CHORES -> "home_os"
        SCREEN_CHAT -> "chat"
        SCREEN_STATS -> "stats"
        SCREEN_JOURNAL -> "home"
        SCREEN_SETTINGS -> "settings"
        SCREEN_MODES -> "modes_settings"
        SCREEN_CONFIDENTIALITY -> "confidentiality"
        SCREEN_WORK -> "work_hub"
        SCREEN_LOG -> "mission_log?add=true"
        SCREEN_OBJECTIVES -> "objectives"
        SCREEN_PROJECTS -> "projects"
        SCREEN_GAMES -> "games"
        SCREEN_GAME_MAP -> "game_map"
        SCREEN_HANDOFF -> "handoff"
        SCREEN_MONTHLY_REPORT -> "review_note/monthly"
        SCREEN_SECURITY_WATCH -> "review_note/security"
        SCREEN_VAULT_PING -> "daily_note"
        SCREEN_CHANGED_FILES -> "settings_changed_files"
        SCREEN_SYNC_CONFLICT -> "sync_conflicts"
        SCREEN_TILES -> "settings_tiles"
        else -> null
    }

    /**
     * True when opening [screen] also asks a sync: the vault pings' notice (the owner's answer of
     * 2026-12-18), and only when it came through [VAULT_PING_ALIAS] ([componentClass]), which no other
     * app can start.
     */
    fun syncsOnOpen(screen: String?, componentClass: String?): Boolean =
        screen == SCREEN_VAULT_PING && componentClass == VAULT_PING_ALIAS

    /**
     * An EXPLICIT (component-targeted, therefore non-browsable) intent that opens [screen] in the
     * app. Explicit targeting means only in-app callers (widgets/shortcuts) can fire it — it is not
     * exposed to the browser, so no BROWSABLE manifest filter is added for these hosts.
     */
    fun openIntent(context: Context, screen: String, entry: String? = null): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            val extra = if (entry != null && isEntryId(entry)) "&$QUERY_ENTRY=$entry" else ""
            data = "$SCHEME://$HOST_OPEN?$QUERY_SCREEN=$screen$extra".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

    /** The vault pings' notice's tap: Daily through [VAULT_PING_ALIAS], which asks the sync. */
    fun vaultPingIntent(context: Context): Intent = openIntent(context, SCREEN_VAULT_PING).setClassName(context, VAULT_PING_ALIAS)

    /**
     * An explicit intent that only opens the app, where it was (13.6, WM2: a widget hidden in the
     * mode): the launcher's own intent (MAIN + LAUNCHER, which MainActivity's intent handling
     * ignores), so with no task the app opens at its start. Glance gives an intent without data a
     * unique data address, so the system no longer sees the launcher's intent and puts a new
     * MainActivity on top of an existing task: [EXTRA_BACK_TO_APP] marks it, and that copy finishes
     * at once ([isBackToApp]), leaving the task as it was.
     */
    fun appIntent(context: Context): Intent =
        Intent.makeMainActivity(ComponentName(context, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            .putExtra(EXTRA_BACK_TO_APP, true)

    /** The mark of [appIntent]: a MainActivity it starts on top of the app's task only brings the task back. */
    const val EXTRA_BACK_TO_APP = "cloud.wafflecommons.pixelbrainreader.extra.BACK_TO_APP"

    /** Whether [intent] is [appIntent]'s: the launcher's action, with its mark. */
    fun isBackToApp(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_MAIN && intent.getBooleanExtra(EXTRA_BACK_TO_APP, false)

    /** An explicit intent that opens the quick-capture (new note) flow. */
    fun captureIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = "$SCHEME://$HOST_CAPTURE".toUri()
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
}
