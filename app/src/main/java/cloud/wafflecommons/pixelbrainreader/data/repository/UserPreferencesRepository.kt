package cloud.wafflecommons.pixelbrainreader.data.repository

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationModes
import cloud.wafflecommons.pixelbrainreader.data.sync.LastSync
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "user_preferences")

@Singleton
class UserPreferencesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    /** Every setting is read through here: an unreadable preferences file yields the defaults instead of crashing collectors. */
    private val storedPreferences: Flow<Preferences> = context.dataStore.data
        .catch { e ->
            if (e is IOException) {
                Log.e("UserPreferences", "Preferences unreadable; using defaults", e)
                emit(emptyPreferences())
            } else {
                throw e
            }
        }

    /**
     * One setting as a flow. DataStore re-emits the whole preference set on every write, so without
     * distinctUntilChanged a single write (e.g. the list-pane width while dragging) woke every
     * observer of every setting.
     */
    private fun <T> setting(read: (Preferences) -> T): Flow<T> = storedPreferences.map(read).distinctUntilChanged()

    private val PANE_WIDTH_KEY = floatPreferencesKey("list_pane_width")

    val listPaneWidth: Flow<Float> = setting { preferences ->
        preferences[PANE_WIDTH_KEY] ?: 360f // Default width
    }

    suspend fun setListPaneWidth(width: Float) {
        context.dataStore.edit { preferences ->
            preferences[PANE_WIDTH_KEY] = width
        }
    }

    // --- Settings that left the app (13.4) ---

    /**
     * What older versions stored and no version reads any more: the theme override (the theme
     * always follows the system, settled decision #12; the owner's answer of 2026-11-28), the
     * one-option AI model choice and the 12.x model names (the Local AI radio went), and the 12.x
     * briefing and oracle folds. Only removed, never read.
     */
    private val retiredKeys: List<Preferences.Key<*>> = listOf(
        stringPreferencesKey("app_theme_config"),
        stringPreferencesKey("ai_model_selection"),
        stringPreferencesKey("embedding_model_filename"),
        stringPreferencesKey("llm_model_name"),
        booleanPreferencesKey("briefing_expanded_state"),
        booleanPreferencesKey("oracle_expanded_state"),
        // 14.1 (Q88): the weekly review's last week written; the review went.
        stringPreferencesKey("weekly_review_written"),
        // 15.0: the check-in the Mood widget asked the energy of; its sheet asks now.
        stringPreferencesKey("mood_widget_energy")
    )

    /**
     * Removes [retiredKeys] (13.4), called at each start: DataStore writes only an edit that changes
     * something, so the file is rewritten once, on the first start that still finds one. A key goes
     * by its name whatever its value, so an unknown or a missing value can't fail it; an unreadable
     * or unwritable preferences file is left as it is.
     */
    suspend fun forgetRetiredSettings() {
        try {
            context.dataStore.edit { preferences -> retiredKeys.forEach { preferences.remove(it) } }
        } catch (e: IOException) {
            Log.w("UserPreferences", "Retired settings couldn't be removed: ${e.javaClass.simpleName}")
        }
    }

    // --- Sync Metadata ---
    private val KEY_LAST_INDEX_TIME = longPreferencesKey("last_index_timestamp")

    val lastIndexTime: Flow<Long> = setting { preferences ->
        preferences[KEY_LAST_INDEX_TIME] ?: 0L
    }

    suspend fun setLastIndexTime(timestamp: Long) {
        context.dataStore.edit { preferences ->
            preferences[KEY_LAST_INDEX_TIME] = timestamp
        }
    }

    // --- Google Sync ---
    private val KEY_GOOGLE_SYNC_ENABLED = booleanPreferencesKey("google_sync_enabled")

    val isGoogleSyncEnabled: Flow<Boolean> = setting { preferences ->
        preferences[KEY_GOOGLE_SYNC_ENABLED] ?: false
    }

    suspend fun setGoogleSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_GOOGLE_SYNC_ENABLED] = enabled
        }
    }

    // --- Private notes and the AI (settled decision #20) ---
    private val KEY_PRIVATE_NOTES_IN_AI = booleanPreferencesKey("private_notes_in_ai")

    /**
     * Whether the private vault reaches the AI: embedded, and handed to Chat, only while the private
     * journal is unlocked (12.18, V3). Off by default (owner, 2026-11-10): a device-only choice.
     */
    val privateNotesInAi: Flow<Boolean> = setting { it[KEY_PRIVATE_NOTES_IN_AI] ?: false }

    suspend fun setPrivateNotesInAi(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_PRIVATE_NOTES_IN_AI] = enabled
        }
    }

    // --- Related while writing (K5, 12.20) ---
    private val KEY_RELATED_WHILE_WRITING = booleanPreferencesKey("related_while_writing")

    /** Whether the editor shows the notes closest to the paragraph being written. On by default. */
    val relatedWhileWriting: Flow<Boolean> = setting { it[KEY_RELATED_WHILE_WRITING] ?: true }

    suspend fun setRelatedWhileWriting(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_RELATED_WHILE_WRITING] = enabled
        }
    }

    // --- Places (15.0's EC, the owner's R41–R43): device-only, off until turned on ---
    private val KEY_PLACES = booleanPreferencesKey("places")
    private val KEY_PLACES_LAST_LOOK = longPreferencesKey("places_last_look")

    /** Whether writing on Daily records the day's places (Settings › Your day › Places). Off by default. */
    val places: Flow<Boolean> = setting { it[KEY_PLACES] ?: false }

    suspend fun setPlaces(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_PLACES] = enabled }
    }

    /** The last look's wall-clock time, 0 for none: the next waits `PlaceRules.LOOK_GAP_MS`. */
    val placesLastLook: Flow<Long> = setting { it[KEY_PLACES_LAST_LOOK] ?: 0L }

    suspend fun setPlacesLastLook(millis: Long) {
        context.dataStore.edit { preferences -> preferences[KEY_PLACES_LAST_LOOK] = millis }
    }

    private val KEY_PLACES_REMOVED = stringSetPreferencesKey("places_removed")

    /** The places removed from a day on Daily (`DayPlaces.removedKey`): that day's looks leave them out. */
    val placesRemoved: Flow<Set<String>> = setting { it[KEY_PLACES_REMOVED] ?: emptySet() }

    /** Remembers [key] for [date]; another day's keys go (only today's are ever asked). */
    suspend fun rememberPlaceRemoved(date: java.time.LocalDate, key: String) {
        context.dataStore.edit { preferences ->
            val kept = (preferences[KEY_PLACES_REMOVED] ?: emptySet()).filter { it.startsWith("$date|") }.toSet()
            preferences[KEY_PLACES_REMOVED] = kept + key
        }
    }

    // --- The wide window's rail (13.2, the owner's extra) ---
    private val KEY_NAV_RAIL_EXPANDED = booleanPreferencesKey("nav_rail_expanded")

    /** Whether a wide window's rail shows the tabs' names beside their icons. Off by default; this device only. */
    val navRailExpanded: Flow<Boolean> = setting { it[KEY_NAV_RAIL_EXPANDED] ?: false }

    suspend fun setNavRailExpanded(expanded: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_NAV_RAIL_EXPANDED] = expanded
        }
    }

    // --- What moves my mood (13.5, MD12): the patterns' window, device-only ---
    private val KEY_MOOD_PATTERNS_MONTHS = intPreferencesKey("mood_patterns_months")

    /** "What moves my mood"'s window (MD12): 3, 6 or 12 months, 6 until the owner picks another. Device-only. */
    val moodPatternsMonths: Flow<Int> = setting {
        cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatterns.windowMonths(it[KEY_MOOD_PATTERNS_MONTHS])
    }

    /** Stores [months] as `MoodPatterns.windowMonths` reads it: 3, 6 or 12, anything else 6. */
    suspend fun setMoodPatternsMonths(months: Int) {
        context.dataStore.edit { preferences ->
            preferences[KEY_MOOD_PATTERNS_MONTHS] = cloud.wafflecommons.pixelbrainreader.data.mood.MoodPatterns.windowMonths(months)
        }
    }

    // --- Hybrid search (R2, 12.20; the owner's D3, 2026-11-15) ---
    private val KEY_HYBRID_SEARCH = booleanPreferencesKey("hybrid_search")

    /**
     * Whether Chat's notes are re-ranked by the words they share with the question
     * (`NoteRetrieval`). On by default; Settings → Knowledge Vault turns it off. Device-only.
     */
    val hybridSearch: Flow<Boolean> = setting { it[KEY_HYBRID_SEARCH] ?: true }

    suspend fun setHybridSearch(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_HYBRID_SEARCH] = enabled
        }
    }

    // --- The private journal's auto-lock (12.18, V2; owner, 2026-11-15) ---
    private val KEY_PRIVATE_AUTO_LOCK = intPreferencesKey("private_auto_lock_minutes")

    /**
     * Minutes after the journal leaves the screen before it locks: 0 (at once), 1, 5 or 15; 5 until
     * the owner picks another (privatevault.AutoLock checks the value). Device-only.
     */
    val privateAutoLockMinutes: Flow<Int> = setting { it[KEY_PRIVATE_AUTO_LOCK] ?: 5 }

    suspend fun setPrivateAutoLockMinutes(minutes: Int) {
        context.dataStore.edit { preferences ->
            preferences[KEY_PRIVATE_AUTO_LOCK] = minutes
        }
    }

    // --- The tech watch's feed statuses (12.18, D5a): device state, never the vault ---
    private val KEY_WATCH_FEED_STATUS = stringPreferencesKey("watch_feed_status")

    /** Each feed's last read and last failure, as JSON (data/watch/FeedStatuses). */
    val watchFeedStatus: Flow<String?> = setting { it[KEY_WATCH_FEED_STATUS] }

    suspend fun setWatchFeedStatus(json: String) {
        context.dataStore.edit { preferences ->
            preferences[KEY_WATCH_FEED_STATUS] = json
        }
    }

    // --- People (12.19, D5): meeting series linked to a person, on this phone only, neutral ids ---
    private val KEY_PERSON_LINKS = stringPreferencesKey("person_links")

    /** The links as JSON (data/people/PersonLinks). */
    val personLinks: Flow<String?> = setting { it[KEY_PERSON_LINKS] }

    /** Changes the links in one edit, so two quick changes can't overwrite each other. */
    suspend fun updatePersonLinks(transform: (String?) -> String) {
        context.dataStore.edit { preferences -> preferences[KEY_PERSON_LINKS] = transform(preferences[KEY_PERSON_LINKS]) }
    }

    // --- Meeting prep (12.12, D4): off by default, nothing notifies unless switched on ---
    private val KEY_MEETING_PREP_REMINDERS = booleanPreferencesKey("meeting_prep_reminders")

    val meetingPrepReminders: Flow<Boolean> = setting { it[KEY_MEETING_PREP_REMINDERS] ?: false }

    suspend fun setMeetingPrepReminders(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_MEETING_PREP_REMINDERS] = enabled }
    }

    // --- The 1:1 reminder (12.19, D6): 30 minutes before, on by default ---
    private val KEY_ONE_ON_ONE_REMINDERS = booleanPreferencesKey("one_on_one_reminders")

    val oneOnOneReminders: Flow<Boolean> = setting { it[KEY_ONE_ON_ONE_REMINDERS] ?: true }

    suspend fun setOneOnOneReminders(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_ONE_ON_ONE_REMINDERS] = enabled }
    }

    // --- Security watch (13.6, WM1): the last ISO week written ("2026-W49"), so a deleted note isn't written again ---
    private val KEY_SECURITY_WATCH_WRITTEN = stringPreferencesKey("security_watch_written")

    val securityWatchWritten: Flow<String?> = setting { it[KEY_SECURITY_WATCH_WRITTEN] }

    suspend fun setSecurityWatchWritten(weekKey: String) {
        context.dataStore.edit { preferences -> preferences[KEY_SECURITY_WATCH_WRITTEN] = weekKey }
    }

    // --- Monthly reports (12.13, D7): the last month written ("2026-10") ---
    private val KEY_MONTHLY_REPORTS_WRITTEN = stringPreferencesKey("monthly_reports_written")

    val monthlyReportsWritten: Flow<String?> = setting { it[KEY_MONTHLY_REPORTS_WRITTEN] }

    suspend fun setMonthlyReportsWritten(month: String) {
        context.dataStore.edit { preferences -> preferences[KEY_MONTHLY_REPORTS_WRITTEN] = month }
    }

    // --- Focus session (12.14, D9): the running one ("startMillis|minutes"), so it outlives the app ---
    private val KEY_FOCUS_SESSION = stringPreferencesKey("focus_session")

    val focusSession: Flow<String?> = setting { it[KEY_FOCUS_SESSION] }

    /** Keeps [encoded] as the running session; null ends it. */
    suspend fun setFocusSession(encoded: String?) {
        context.dataStore.edit { preferences ->
            if (encoded == null) preferences.remove(KEY_FOCUS_SESSION) else preferences[KEY_FOCUS_SESSION] = encoded
        }
    }

    // --- The workshop under way (12.21, W2): its draft as JSON, on the phone until the synthesis ---
    private val KEY_WORKSHOP_DRAFT = stringPreferencesKey("workshop_draft")

    val workshopDraft: Flow<String?> = setting { it[KEY_WORKSHOP_DRAFT] }

    /** Keeps [encoded] as the workshop under way; null ends it. */
    suspend fun setWorkshopDraft(encoded: String?) {
        context.dataStore.edit { preferences ->
            if (encoded == null) preferences.remove(KEY_WORKSHOP_DRAFT) else preferences[KEY_WORKSHOP_DRAFT] = encoded
        }
    }

    // --- Shutdown ritual (12.14, D8): the last day closed ("2026-11-11"), so its banner stays away ---
    private val KEY_SHUTDOWN_CLOSED_DAY = stringPreferencesKey("shutdown_closed_day")

    val shutdownClosedDay: Flow<String?> = setting { it[KEY_SHUTDOWN_CLOSED_DAY] }

    suspend fun setShutdownClosedDay(day: java.time.LocalDate) {
        context.dataStore.edit { preferences -> preferences[KEY_SHUTDOWN_CLOSED_DAY] = day.toString() }
    }

    // --- Games (12.17, RFC-009): the running session ("startMillis|page"), the day a game night hid the
    // shutdown banner, the "Game night" mode's rule id, and the last PSN sync's outcome. Device-only. ---
    private val KEY_GAME_SESSION = stringPreferencesKey("game_session")
    private val KEY_GAME_NIGHT_DAY = stringPreferencesKey("game_night_day")
    private val KEY_GAME_NIGHT_RULE = stringPreferencesKey("game_night_rule")
    private val KEY_PSN_STATUS = stringPreferencesKey("psn_status")

    val gameSession: Flow<String?> = setting { it[KEY_GAME_SESSION] }

    /** Keeps [encoded] as the running game session; null ends it. */
    suspend fun setGameSession(encoded: String?) {
        context.dataStore.edit { preferences ->
            if (encoded == null) preferences.remove(KEY_GAME_SESSION) else preferences[KEY_GAME_SESSION] = encoded
        }
    }

    // 13.1: the running session's "Still playing?" state (`SessionCheck`: "start|nextAskAt|askedAt").
    private val KEY_GAME_SESSION_CHECK = stringPreferencesKey("game_session_check")

    val gameSessionCheck: Flow<String?> = setting { it[KEY_GAME_SESSION_CHECK] }

    suspend fun setGameSessionCheck(encoded: String?) {
        context.dataStore.edit { preferences ->
            if (encoded == null) preferences.remove(KEY_GAME_SESSION_CHECK) else preferences[KEY_GAME_SESSION_CHECK] = encoded
        }
    }

    // 13.6 (GV5): when the running session was started at once; "Started earlier" counts back from it. Device-only.
    private val KEY_GAME_SESSION_TAP = longPreferencesKey("game_session_tap")

    val gameSessionTap: Flow<Long?> = setting { it[KEY_GAME_SESSION_TAP] }

    suspend fun setGameSessionTap(millis: Long?) {
        context.dataStore.edit { preferences ->
            if (millis == null) preferences.remove(KEY_GAME_SESSION_TAP) else preferences[KEY_GAME_SESSION_TAP] = millis
        }
    }

    val gameNightDay: Flow<String?> = setting { it[KEY_GAME_NIGHT_DAY] }

    suspend fun setGameNightDay(day: java.time.LocalDate) {
        context.dataStore.edit { preferences -> preferences[KEY_GAME_NIGHT_DAY] = day.toString() }
    }

    val gameNightRule: Flow<String?> = setting { it[KEY_GAME_NIGHT_RULE] }

    suspend fun setGameNightRule(id: String?) {
        context.dataStore.edit { preferences ->
            if (id == null) preferences.remove(KEY_GAME_NIGHT_RULE) else preferences[KEY_GAME_NIGHT_RULE] = id
        }
    }

    val psnStatus: Flow<String?> = setting { it[KEY_PSN_STATUS] }

    suspend fun setPsnStatus(encoded: String?) {
        context.dataStore.edit { preferences ->
            if (encoded == null) preferences.remove(KEY_PSN_STATUS) else preferences[KEY_PSN_STATUS] = encoded
        }
    }

    // --- The Games tile on a locked phone (13.4, G2 and S8): ask for an unlock before a start. On by default; device-only ---
    private val KEY_GAME_TILE_UNLOCK = booleanPreferencesKey("game_tile_unlock")

    /** Whether a start from the Games tile on a locked phone asks for an unlock first; absent = true. */
    val gameTileUnlock: Flow<Boolean> = setting { it[KEY_GAME_TILE_UNLOCK] ?: true }

    suspend fun setGameTileUnlock(required: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_GAME_TILE_UNLOCK] = required }
    }

    // --- Quick Settings tiles (15.1's QT); device-only ---
    private val KEY_TILES_IN_SHADE = stringSetPreferencesKey("tiles_in_shade")

    /** The app's tiles in the owner's shade, by their keys (`ShadeTile.key`), as Android last told each of them. */
    val tilesInShade: Flow<Set<String>> = setting { it[KEY_TILES_IN_SHADE] ?: emptySet() }

    /** Said at each opening of the shade: written only when it changes something. */
    suspend fun setTileInShade(key: String, inShade: Boolean) {
        if ((key in tilesInShade.first()) == inShade) return
        context.dataStore.edit { preferences ->
            val now = preferences[KEY_TILES_IN_SHADE].orEmpty()
            preferences[KEY_TILES_IN_SHADE] = if (inShade) now + key else now - key
        }
    }

    private val KEY_LAST_SYNC = stringPreferencesKey("last_sync")

    /** How the last full sync ended, for the Sync tile; null before the first one. */
    val lastSync: Flow<LastSync?> = setting { LastSync.decode(it[KEY_LAST_SYNC]) }

    suspend fun setLastSync(last: LastSync) {
        context.dataStore.edit { preferences -> preferences[KEY_LAST_SYNC] = last.encode() }
    }

    // 13.3: the last Xbox sync's outcome (`XboxStatus`: "ok|millis" or "paused|kind|millis|message"). Device-only.
    private val KEY_XBOX_STATUS = stringPreferencesKey("xbox_status")

    val xboxStatus: Flow<String?> = setting { it[KEY_XBOX_STATUS] }

    /** Keeps [encoded] as the last Xbox sync's outcome; null removes it (Disconnect). */
    suspend fun setXboxStatus(encoded: String?) {
        context.dataStore.edit { preferences ->
            if (encoded == null) preferences.remove(KEY_XBOX_STATUS) else preferences[KEY_XBOX_STATUS] = encoded
        }
    }

    // 15.1 (ST): the last Steam sync's outcome (`SteamStatus`, the same line). Device-only.
    private val KEY_STEAM_STATUS = stringPreferencesKey("steam_status")

    val steamStatus: Flow<String?> = setting { it[KEY_STEAM_STATUS] }

    /** Keeps [encoded] as the last Steam sync's outcome; null removes it (Disconnect). */
    suspend fun setSteamStatus(encoded: String?) {
        context.dataStore.edit { preferences ->
            if (encoded == null) preferences.remove(KEY_STEAM_STATUS) else preferences[KEY_STEAM_STATUS] = encoded
        }
    }

    // 13.3: a new sign-in's syncs are baselines (no session) until one saves its snapshot, so a first
    // sync that fails or is cancelled hands it to the next run (each account's `baselinePending`).
    // Device-only; absent = no baseline pending.
    private val KEY_XBOX_BASELINE = booleanPreferencesKey("xbox_baseline_pending")
    private val KEY_PSN_BASELINE = booleanPreferencesKey("psn_baseline_pending")
    private val KEY_STEAM_BASELINE = booleanPreferencesKey("steam_baseline_pending")

    val xboxBaselinePending: Flow<Boolean> = setting { it[KEY_XBOX_BASELINE] == true }

    suspend fun setXboxBaselinePending(pending: Boolean) {
        context.dataStore.edit { preferences ->
            if (pending) preferences[KEY_XBOX_BASELINE] = true else preferences.remove(KEY_XBOX_BASELINE)
        }
    }

    val psnBaselinePending: Flow<Boolean> = setting { it[KEY_PSN_BASELINE] == true }

    suspend fun setPsnBaselinePending(pending: Boolean) {
        context.dataStore.edit { preferences ->
            if (pending) preferences[KEY_PSN_BASELINE] = true else preferences.remove(KEY_PSN_BASELINE)
        }
    }

    val steamBaselinePending: Flow<Boolean> = setting { it[KEY_STEAM_BASELINE] == true }

    suspend fun setSteamBaselinePending(pending: Boolean) {
        context.dataStore.edit { preferences ->
            if (pending) preferences[KEY_STEAM_BASELINE] = true else preferences.remove(KEY_STEAM_BASELINE)
        }
    }

    // --- Review notifications (12.13): off by default, nothing notifies unless switched on ---
    private val KEY_REVIEW_NOTIFICATIONS = booleanPreferencesKey("review_notifications")

    val reviewNotifications: Flow<Boolean> = setting { it[KEY_REVIEW_NOTIFICATIONS] ?: false }

    suspend fun setReviewNotifications(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_REVIEW_NOTIFICATIONS] = enabled }
    }

    // 15.0 (VP): the vault pings, a look at GitHub every 15 minutes for what the desktop left; on by
    // default (the owner asked for them), on every device, the read-only one too (decision 18).
    private val KEY_VAULT_PINGS = booleanPreferencesKey("vault_pings")

    val vaultPings: Flow<Boolean> = setting { it[KEY_VAULT_PINGS] ?: true }

    suspend fun setVaultPings(enabled: Boolean) {
        context.dataStore.edit { preferences -> preferences[KEY_VAULT_PINGS] = enabled }
    }

    // --- Notifications per mode (13.6, WM3): only the ones the owner changed; the rest show by default ---
    private val KEY_NOTIFICATION_MODES = stringPreferencesKey("notification_modes")

    /** [NotificationModes] key → the modes it shows in, for the keys the owner changed. */
    val notificationModes: Flow<Map<String, Set<ContextMode>>> = setting { NotificationModes.decode(it[KEY_NOTIFICATION_MODES]) }

    suspend fun setNotificationShownIn(key: String, shown: Set<ContextMode>) {
        context.dataStore.edit { preferences ->
            val next = NotificationModes.withShownIn(NotificationModes.decode(preferences[KEY_NOTIFICATION_MODES]), key, shown)
            if (next.isEmpty()) preferences.remove(KEY_NOTIFICATION_MODES) else preferences[KEY_NOTIFICATION_MODES] = NotificationModes.encode(next)
        }
    }

    /** A retired notification's Shows in choice forgotten (14.1: 13.7's watch card); nothing written when none is kept. */
    suspend fun forgetNotificationShownIn(key: String) {
        context.dataStore.edit { preferences ->
            val stored = NotificationModes.decode(preferences[KEY_NOTIFICATION_MODES])
            if (key !in stored) return@edit
            val next = stored - key
            if (next.isEmpty()) preferences.remove(KEY_NOTIFICATION_MODES) else preferences[KEY_NOTIFICATION_MODES] = NotificationModes.encode(next)
        }
    }

    /** For a poster, at post time: whether the notification [key] shows in [mode]; a mode not known (null) shows it. */
    suspend fun notificationShows(key: String, mode: ContextMode?): Boolean =
        mode == null || NotificationModes.shows(notificationModes.first(), key, mode)

    // --- Reminders (Phase 3) ---
    private val KEY_VAULT_REMINDER_ENABLED = booleanPreferencesKey("vault_reminder_enabled")
    private val KEY_VAULT_REMINDER_TIME = stringPreferencesKey("vault_reminder_time")
    private val KEY_CHORES_REMINDER_ENABLED = booleanPreferencesKey("chores_reminder_enabled")
    // Comma-joined "HH:mm" window list, e.g. "09:00,14:00,20:00".
    private val KEY_CHORES_REMINDER_WINDOWS = stringPreferencesKey("chores_reminder_windows")

    val vaultReminderEnabled: Flow<Boolean> = setting { it[KEY_VAULT_REMINDER_ENABLED] ?: false }

    val vaultReminderTime: Flow<String> = setting { it[KEY_VAULT_REMINDER_TIME] ?: "20:00" }

    val choresReminderEnabled: Flow<Boolean> = setting { it[KEY_CHORES_REMINDER_ENABLED] ?: false }

    val choresReminderWindows: Flow<List<String>> = setting { prefs ->
        (prefs[KEY_CHORES_REMINDER_WINDOWS] ?: "09:00,14:00,20:00")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    suspend fun setVaultReminderEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_VAULT_REMINDER_ENABLED] = enabled }
    }

    suspend fun setVaultReminderTime(hhmm: String) {
        context.dataStore.edit { it[KEY_VAULT_REMINDER_TIME] = hhmm }
    }

    suspend fun setChoresReminderEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_CHORES_REMINDER_ENABLED] = enabled }
    }

    suspend fun setChoresReminderWindows(windows: List<String>) {
        val cleaned = windows.map { it.trim() }.filter { it.isNotBlank() }.distinct().sorted()
        context.dataStore.edit { it[KEY_CHORES_REMINDER_WINDOWS] = cleaned.joinToString(",") }
    }

    // --- Navigation bar order (the regular tabs; the "Daily" button is fixed/separate) ---
    private val KEY_NAVBAR_ORDER = stringPreferencesKey("navbar_order")

    val navBarOrder: Flow<List<String>> = setting { prefs ->
        val saved = prefs[KEY_NAVBAR_ORDER]
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
            ?: emptyList()
        // Merge the saved order with the canonical set so newly-added destinations always
        // appear (appended) and removed/renamed ones are dropped — the list stays valid
        // across app updates without a migration.
        val valid = saved.filter { it in DEFAULT_NAVBAR_ORDER }
        valid + DEFAULT_NAVBAR_ORDER.filter { it !in valid }
    }

    suspend fun setNavBarOrder(order: List<String>) {
        val cleaned = order.filter { it in DEFAULT_NAVBAR_ORDER }.distinct()
        val full = cleaned + DEFAULT_NAVBAR_ORDER.filter { it !in cleaned }
        context.dataStore.edit { it[KEY_NAVBAR_ORDER] = full.joinToString(",") }
    }

    // --- Sound effects (opt-in; paired with existing haptics) ---
    private val KEY_SOUND_EFFECTS = booleanPreferencesKey("sound_effects_enabled")

    val soundEffectsEnabled: Flow<Boolean> = setting { it[KEY_SOUND_EFFECTS] ?: false }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_SOUND_EFFECTS] = enabled }
    }

    // --- Evening check-in (v12): mood + one line + gratitude, answered from the notification ---
    private val KEY_CHECKIN_ENABLED = booleanPreferencesKey("evening_checkin_enabled")
    private val KEY_CHECKIN_TIME = stringPreferencesKey("evening_checkin_time")

    /** On by default: the owner asked for it; one notification a day, switched off in Reminders. */
    val eveningCheckInEnabled: Flow<Boolean> = setting { it[KEY_CHECKIN_ENABLED] ?: true }
    val eveningCheckInTime: Flow<String> = setting { it[KEY_CHECKIN_TIME] ?: "21:00" }

    suspend fun setEveningCheckInEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_CHECKIN_ENABLED] = enabled }
    }

    suspend fun setEveningCheckInTime(hhmm: String) {
        context.dataStore.edit { it[KEY_CHECKIN_TIME] = hhmm }
    }

    // --- 13.7's watch mood card, retired in 14.1 (Q8): only what its clean-up reads, then forgets ---
    private val retiredWatchCardKeys = listOf(
        booleanPreferencesKey("watch_mood_card_enabled"),
        stringPreferencesKey("watch_mood_card_morning"),
        stringPreferencesKey("watch_mood_card_evening"),
        stringPreferencesKey("watch_mood_card_state")
    )
    private val KEY_RETIRED_WATCH_CARD_STATE = stringPreferencesKey("watch_mood_card_state")

    /** Whether anything of the retired card is still kept ([cloud.wafflecommons.pixelbrainreader.data.mood.WatchCardRetirement]). */
    suspend fun hasRetiredWatchCard(): Boolean = setting { preferences -> retiredWatchCardKeys.any { it in preferences } }.first()

    /** The retired card's state as it kept it: a face may still wait there. */
    suspend fun retiredWatchCardState(): String? = setting { it[KEY_RETIRED_WATCH_CARD_STATE] }.first()

    suspend fun forgetRetiredWatchCard() {
        context.dataStore.edit { preferences -> retiredWatchCardKeys.forEach { preferences.remove(it) } }
    }

    // --- Task rollover (12.11.0): the earlier days' tasks brought or dismissed on this phone ---
    private val KEY_ROLLOVER_HANDLED = androidx.datastore.preferences.core.stringSetPreferencesKey("rollover_handled")

    /** Keys from [cloud.wafflecommons.pixelbrainreader.data.daily.TaskRollover.key]; device-only. */
    val rolloverHandled: Flow<Set<String>> = setting { it[KEY_ROLLOVER_HANDLED] ?: emptySet() }

    /** Adds [keys] and drops the ones too old to be offered again, in one edit. */
    suspend fun markRolloverHandled(keys: Collection<String>, today: java.time.LocalDate) {
        context.dataStore.edit { prefs ->
            val current = prefs[KEY_ROLLOVER_HANDLED] ?: emptySet()
            prefs[KEY_ROLLOVER_HANDLED] =
                cloud.wafflecommons.pixelbrainreader.data.daily.TaskRollover.prune(current + keys, today)
        }
    }

    // --- Inbox triage (12.21, E7): notes snoozed until a day, "yyyy-MM-dd|path"; device-only ---
    private val KEY_INBOX_SNOOZED = androidx.datastore.preferences.core.stringSetPreferencesKey("inbox_snoozed")

    val inboxSnoozed: Flow<Set<String>> = setting { it[KEY_INBOX_SNOOZED] ?: emptySet() }

    /** Applies [change] to the snoozed entries, in one edit. */
    suspend fun updateInboxSnoozed(change: (Set<String>) -> Set<String>) {
        context.dataStore.edit { prefs -> prefs[KEY_INBOX_SNOOZED] = change(prefs[KEY_INBOX_SNOOZED] ?: emptySet()) }
    }

    // --- Simpler screens (v12): what the Daily screen shows, the fold, pinned tools ---
    private val KEY_DAILY_SHOWN = androidx.datastore.preferences.core.stringSetPreferencesKey("daily_shown_sections")
    private val KEY_DAILY_MORE_EXPANDED = booleanPreferencesKey("daily_more_expanded")
    private val KEY_DAILY_ORDER = stringPreferencesKey("daily_section_order")
    private val KEY_PINNED_TOOLS = androidx.datastore.preferences.core.stringSetPreferencesKey("toolkit_pinned_tools")

    val dailyShownSections: Flow<Set<cloud.wafflecommons.pixelbrainreader.data.model.DailySection>> =
        setting { cloud.wafflecommons.pixelbrainreader.data.model.DailySection.fromKeys(it[KEY_DAILY_SHOWN]) }

    /** Every Daily block in the user's order (Settings → Daily screen); on screen and in the fold, each group follows it. */
    val dailySectionOrder: Flow<List<cloud.wafflecommons.pixelbrainreader.data.model.DailySection>> =
        setting { cloud.wafflecommons.pixelbrainreader.data.model.DailySection.orderFromKeys(it[KEY_DAILY_ORDER]) }

    val dailyMoreExpanded: Flow<Boolean> = setting { it[KEY_DAILY_MORE_EXPANDED] ?: false }

    /** Toolkit tool ids pinned to the top of the hub; null = never chosen (the hub shows its defaults). */
    val pinnedTools: Flow<Set<String>?> = setting { it[KEY_PINNED_TOOLS] }

    suspend fun setDailySectionShown(section: cloud.wafflecommons.pixelbrainreader.data.model.DailySection, shown: Boolean) {
        context.dataStore.edit { prefs ->
            val current = cloud.wafflecommons.pixelbrainreader.data.model.DailySection.fromKeys(prefs[KEY_DAILY_SHOWN])
            val next = if (shown) current + section else current - section
            prefs[KEY_DAILY_SHOWN] = next.map { it.key }.toSet()
        }
    }

    /**
     * Moves [section] to [targetInGroup] within its group (on screen, or in "More today"), read and
     * written in one edit (13.4, S5: a drag's drop, or a screen reader's Move up / Move down), so a
     * quick second move never computes from a stale order. An order nothing changes is left as stored.
     */
    suspend fun moveDailySectionTo(section: cloud.wafflecommons.pixelbrainreader.data.model.DailySection, targetInGroup: Int) {
        context.dataStore.edit { prefs ->
            val ds = cloud.wafflecommons.pixelbrainreader.data.model.DailySection
            val order = ds.orderFromKeys(prefs[KEY_DAILY_ORDER])
            val next = ds.movedTo(order, ds.fromKeys(prefs[KEY_DAILY_SHOWN]), section, targetInGroup)
            if (next != order) prefs[KEY_DAILY_ORDER] = ds.toKeys(next)
        }
    }

    suspend fun setDailyMoreExpanded(expanded: Boolean) {
        context.dataStore.edit { it[KEY_DAILY_MORE_EXPANDED] = expanded }
    }

    suspend fun setToolPinned(id: String, pinned: Boolean, defaults: Set<String>) {
        context.dataStore.edit { prefs ->
            val current = prefs[KEY_PINNED_TOOLS] ?: defaults
            prefs[KEY_PINNED_TOOLS] = if (pinned) current + id else current - id
        }
    }

    companion object {
        /** Canonical order + membership of the reorderable regular nav destinations. */
        // A tab added later joins the end of a saved order (see navBarOrder): "projects" came in 12.7.0,
        // "games" in 12.17.0 (RFC-009, D4: the 8th, nothing existing moves), "feeds" in 13.4.0 (F1:
        // the 9th, nothing existing moves). The keys are persisted: never rename one.
        val DEFAULT_NAVBAR_ORDER = listOf("home", "habits", "home_os", "chat", "mood", "stats", "projects", "games", "feeds")
    }
}
