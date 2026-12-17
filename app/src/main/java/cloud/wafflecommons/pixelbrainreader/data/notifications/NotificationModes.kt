package cloud.wafflecommons.pixelbrainreader.data.notifications

import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Notifications per mode (13.6, WM3): each of these shows only in the modes ticked for it on
 * Settings › Reminders ("Shows in"). A device setting, usable on any device: only the keys the
 * owner changed are stored (`notification_modes`, a JSON object of key → mode names), so every
 * default stays all modes but Focus done's, hidden in Off. The keys are persisted: never rename one.
 * The work-only notifications (meeting prep, 1:1s, the security watch) keep their own rule and
 * have no key. Pure.
 */
object NotificationModes {

    const val CHECK_IN = "check_in"
    const val VAULT_REMINDER = "vault_reminder"
    const val CHORES = "chores"
    const val REVIEWS = "reviews"
    const val FOCUS_DONE = "focus_done"
    const val STILL_PLAYING = "still_playing"
    val KEYS: List<String> = listOf(CHECK_IN, VAULT_REMINDER, CHORES, REVIEWS, FOCUS_DONE, STILL_PLAYING)

    /**
     * 13.7's watch mood card's key, retired with the card in 14.1 (Q8): its stored choice is forgotten
     * once (`WatchCardRetirement`) and the name is never given to another notification.
     */
    const val RETIRED_WATCH_MOOD = "watch_mood"

    private val json = Json { ignoreUnknownKeys = true }

    /** Every mode, but Focus done's default leaves Off out. */
    fun defaultFor(key: String): Set<ContextMode> =
        if (key == FOCUS_DONE) linkedSetOf(ContextMode.WORK, ContextMode.PERSONAL) else ContextMode.entries.toCollection(LinkedHashSet())

    /** The modes [key] shows in: the stored choice, else its default. */
    fun shownIn(stored: Map<String, Set<ContextMode>>, key: String): Set<ContextMode> = stored[key] ?: defaultFor(key)

    fun shows(stored: Map<String, Set<ContextMode>>, key: String, mode: ContextMode): Boolean = mode in shownIn(stored, key)

    /** [stored] with [key] shown in [shown]; a choice equal to the default is not kept. */
    fun withShownIn(stored: Map<String, Set<ContextMode>>, key: String, shown: Set<ContextMode>): Map<String, Set<ContextMode>> =
        if (shown == defaultFor(key)) stored - key else stored + (key to ContextMode.entries.filterTo(LinkedHashSet()) { it in shown })

    /**
     * The stored choices; an unreadable value reads as none (every default), a mode name this
     * version doesn't know is dropped, a key it doesn't know is kept.
     */
    fun decode(raw: String?): Map<String, Set<ContextMode>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            return emptyMap()
        }
        return obj.mapNotNull { (key, value) ->
            val names = (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: return@mapNotNull null
            key to ContextMode.entries.filterTo(LinkedHashSet()) { it.name in names }
        }.toMap()
    }

    fun encode(stored: Map<String, Set<ContextMode>>): String =
        JsonObject(stored.mapValues { (_, modes) -> JsonArray(modes.map { JsonPrimitive(it.name) }) }).toString()
}
