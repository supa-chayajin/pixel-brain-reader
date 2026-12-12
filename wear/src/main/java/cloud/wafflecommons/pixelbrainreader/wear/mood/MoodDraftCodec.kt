package cloud.wafflecommons.pixelbrainreader.wear.mood

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * A [MoodDraft] as one string (v14, WO3), kept in the screen's saved state: a rotation, a recreation or
 * the process ending in the background brings the check-in back as it was, so its face is never
 * logged twice and its picks never lost. Pure, for the tests.
 */
object MoodDraftCodec {

    fun encode(draft: MoodDraft): String = buildJsonObject {
        draft.checkIn?.let { put("checkIn", it) }
        draft.score?.let { put("score", it) }
        draft.loggedAt?.let { put("loggedAt", it) }
        draft.energy?.let { put("energy", it) }
        draft.pick?.let { put("pick", it) }
        put("feelings", buildJsonArray { draft.feelings.forEach { add(JsonPrimitive(it)) } })
        put("tags", buildJsonArray { draft.tags.forEach { add(JsonPrimitive(it)) } })
        put("energyTouched", draft.energyTouched)
        put("pickTouched", draft.pickTouched)
        put("feelingsTouched", draft.feelingsTouched)
        put("tagsTouched", draft.tagsTouched)
        put("step", draft.step.name)
        draft.sent?.let { put("sent", it) }
        if (draft.notKept) put("notKept", true)
    }.toString()

    /** The draft [text] holds; null when there is none or it can't be read. */
    fun decode(text: String?): MoodDraft? {
        if (text.isNullOrEmpty()) return null
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        return MoodDraft(
            checkIn = root.string("checkIn"),
            score = (root["score"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..5 },
            loggedAt = (root["loggedAt"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull,
            energy = root.string("energy"),
            pick = root.string("pick"),
            feelings = root.strings("feelings"),
            tags = root.strings("tags"),
            energyTouched = root.flag("energyTouched"),
            pickTouched = root.flag("pickTouched"),
            feelingsTouched = root.flag("feelingsTouched"),
            tagsTouched = root.flag("tagsTouched"),
            step = MoodStep.entries.firstOrNull { it.name == root.string("step") } ?: MoodStep.FACE,
            sent = root.string("sent"),
            notKept = root.flag("notKept")
        )
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.flag(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content }
}
