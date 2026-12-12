package cloud.wafflecommons.pixelbrainreader.bridge

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The bridge's messages as bytes (v14, WO2; the owner's Q30): UTF-8 JSON in a versioned envelope,
 * `{"v":1,"body":{…}}`. An action's body names its kind in `type`.
 *
 * Decoding never throws: bytes that aren't JSON, an envelope of another version, a kind this version
 * doesn't know or a body that doesn't fit all decode to null. Unknown fields are ignored, so either
 * app can add one without the other's update.
 */
object BridgeCodec {

    /** The envelope's version: a body this version can't read moves to a new one (and new paths). */
    const val VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        // A value of an unknown enum entry (an ack status a newer phone sends) takes the field's default.
        coerceInputValues = true
    }

    /** The envelope every message travels in. */
    @Serializable
    internal data class Envelope<T>(val v: Int, val body: T)

    fun encode(action: WatchAction): ByteArray = encode(WatchAction.serializer(), action)

    fun decodeAction(bytes: ByteArray): WatchAction? = decode(WatchAction.serializer(), bytes)

    fun encode(ack: WatchAck): ByteArray = encode(WatchAck.serializer(), ack)

    fun decodeAck(bytes: ByteArray): WatchAck? = decode(WatchAck.serializer(), bytes)

    fun encode(state: WatchState): ByteArray = encode(WatchState.serializer(), state)

    fun decodeState(bytes: ByteArray): WatchState? = decode(WatchState.serializer(), bytes)

    fun encode(hello: WatchHello): ByteArray = encode(WatchHello.serializer(), hello)

    fun decodeHello(bytes: ByteArray): WatchHello? = decode(WatchHello.serializer(), bytes)

    /**
     * The id of an action [decodeAction] couldn't read (a newer kind, a value that doesn't fit), so
     * the phone can still answer it as unreadable; null when even that can't be read.
     */
    fun actionIdOf(bytes: ByteArray): String? {
        if (!fits(bytes)) return null
        return try {
            val body = (json.parseToJsonElement(bytes.decodeToString()) as? JsonObject)?.get("body") as? JsonObject
            val id = body?.get("id") as? JsonPrimitive
            id?.takeIf { it.isString }?.content?.takeIf(WatchActions::isValidId)
        } catch (e: Exception) {
            null
        }
    }

    private fun <T> encode(serializer: KSerializer<T>, value: T): ByteArray =
        json.encodeToString(Envelope.serializer(serializer), Envelope(VERSION, value)).encodeToByteArray()

    private fun <T> decode(serializer: KSerializer<T>, bytes: ByteArray): T? {
        if (!fits(bytes)) return null
        return try {
            val envelope = json.decodeFromString(Envelope.serializer(serializer), bytes.decodeToString())
            envelope.body.takeIf { envelope.v == VERSION }
        } catch (e: Exception) {
            null
        }
    }

    private fun fits(bytes: ByteArray): Boolean = bytes.isNotEmpty() && bytes.size <= WatchLimits.MAX_MESSAGE_BYTES
}
