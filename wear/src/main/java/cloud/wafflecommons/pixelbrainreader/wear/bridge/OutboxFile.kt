package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The outbox as the watch keeps it on disk (v14, WO3): `{"v":1,"pending":[…],"settled":[…]}`, each
 * queued action as the message the phone reads ([BridgeCodec]), so the file and the wire never
 * disagree. Pure, for the tests.
 */
object OutboxFile {

    private const val VERSION = 1

    fun encode(state: OutboxState): String = buildJsonObject {
        put("v", VERSION)
        put("pending", buildJsonArray { state.pending.forEach { add(JsonPrimitive(BridgeCodec.encode(it).decodeToString())) } })
        put("settled", buildJsonArray {
            state.settled.forEach { settled ->
                add(buildJsonObject {
                    put("id", settled.id)
                    put("applied", settled.applied)
                    put("at", settled.at)
                    if (settled.kind.isNotEmpty()) put("kind", settled.kind)
                })
            }
        })
    }.toString()

    /**
     * The outbox [text] holds; null when it can't be read at all (not JSON, another version). A queued
     * action or an answer that can't be read is left out, the rest kept.
     */
    fun decode(text: String): OutboxState? {
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        if ((root["v"] as? JsonPrimitive)?.longOrNull != VERSION.toLong()) return null
        val pending = (root["pending"] as? JsonArray).orEmpty().mapNotNull { element ->
            (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { BridgeCodec.decodeAction(it.encodeToByteArray()) }
        }
        val settled = (root["settled"] as? JsonArray).orEmpty().mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val id = (entry["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
            val applied = (entry["applied"] as? JsonPrimitive)?.booleanOrNull ?: return@mapNotNull null
            val at = (entry["at"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            Settled(id, applied, at, (entry["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty())
        }
        return OutboxState(pending, settled)
    }
}
