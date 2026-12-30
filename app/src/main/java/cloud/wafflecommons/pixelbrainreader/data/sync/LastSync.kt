package cloud.wafflecommons.pixelbrainreader.data.sync

/** When a full sync last ended, and whether it went through (15.1's QT): the Sync tile says it, after a restart too. */
data class LastSync(val ok: Boolean, val atMillis: Long) {

    fun encode(): String = "${if (ok) OK else FAILED}|$atMillis"

    companion object {
        private const val OK = "ok"
        private const val FAILED = "failed"

        /** Null when [raw] is none, or none this version knows. */
        fun decode(raw: String?): LastSync? {
            val parts = raw?.split('|') ?: return null
            val at = parts.getOrNull(1)?.toLongOrNull() ?: return null
            return when (parts[0]) {
                OK -> LastSync(ok = true, atMillis = at)
                FAILED -> LastSync(ok = false, atMillis = at)
                else -> null
            }
        }
    }
}
