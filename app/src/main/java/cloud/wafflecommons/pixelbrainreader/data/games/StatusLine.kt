package cloud.wafflecommons.pixelbrainreader.data.games

/**
 * A platform's last sync as the phone keeps it (pure; one for the three since 15.1): `ok|<millis>`, or
 * `paused|<kind>|<millis>|<message>`. Each platform's status reads its own kinds from it.
 */
internal object StatusLine {

    fun encode(ok: Boolean, atMillis: Long, kind: Enum<*>?, message: String): String =
        if (ok) "ok|$atMillis" else "paused|${kind?.name.orEmpty()}|$atMillis|${message.replace('\n', ' ')}"

    /** Null when [raw] is none; a kind no longer known is null, the line kept. */
    fun <K : Enum<K>, S> decode(raw: String?, kinds: List<K>, status: (ok: Boolean, atMillis: Long, kind: K?, message: String) -> S): S? {
        val parts = raw?.split('|', limit = 4) ?: return null
        return when (parts.firstOrNull()) {
            "ok" -> parts.getOrNull(1)?.toLongOrNull()?.let { status(true, it, null, "") }
            "paused" -> status(
                false,
                parts.getOrNull(2)?.toLongOrNull() ?: 0L,
                kinds.firstOrNull { it.name == parts.getOrNull(1) },
                parts.getOrNull(3).orEmpty()
            )
            else -> null
        }
    }
}
