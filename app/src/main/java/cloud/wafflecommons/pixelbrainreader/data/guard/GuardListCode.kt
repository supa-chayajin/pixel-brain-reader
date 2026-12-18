package cloud.wafflecommons.pixelbrainreader.data.guard

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * The phone's confidentiality list as one QR code's text (15.0's SD4, settled decision 14): the phone
 * shows it in Settings › Confidentiality guard, a second device photographs it once and adds what it
 * reads to its own encrypted preferences; never the vault, GitHub or a commit. The text is [PREFIX],
 * then the zlib-deflated JSON (its checksum included) of the protected names and the exceptions, in
 * URL-safe Base64.
 */
object GuardListCode {

    const val PREFIX = "PBRGUARD1:"

    /** The most characters one code takes here: QR version 40 at error correction M, in byte mode. */
    const val MAX_CHARS = 2_331

    /** A code that inflates past this is no list. */
    private const val MAX_JSON_BYTES = 256 * 1024

    private val json = Json { ignoreUnknownKeys = true }

    /** What the phone's code carries: its protected names and its exceptions (the secrets switch is each device's own). */
    @Serializable
    data class PhoneList(val terms: List<String> = emptyList(), val allowed: List<AllowEntry> = emptyList())

    fun encode(settings: GuardSettings): String {
        val bytes = json.encodeToString(PhoneList.serializer(), PhoneList(settings.terms, settings.allowed)).toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(bytes)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
        } finally {
            deflater.end()
        }
    }

    /** One code holds [text]. */
    fun fits(text: String): Boolean = text.length <= MAX_CHARS

    /** The list [text] holds, null for anything else (another code, a damaged or oversized one). */
    fun decode(text: String): PhoneList? {
        val body = text.trim().takeIf { it.startsWith(PREFIX) }?.substring(PREFIX.length) ?: return null
        val compressed = try {
            Base64.getUrlDecoder().decode(body)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val inflater = Inflater()
        val bytes = try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER)
            while (!inflater.finished()) {
                val n = inflater.inflate(buffer)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) return null
                out.write(buffer, 0, n)
                if (out.size() > MAX_JSON_BYTES) return null
            }
            out.toByteArray()
        } catch (_: DataFormatException) {
            return null
        } finally {
            inflater.end()
        }
        val list = try {
            json.decodeFromString(PhoneList.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (_: IllegalArgumentException) {
            return null
        }
        return PhoneList(
            terms = list.terms.map { it.trim() }.filter { TextFold.term(it) != null },
            allowed = list.allowed.filter { it.scope.isNotBlank() && it.ruleKey.isNotBlank() }
        )
    }

    /**
     * This device's settings once the phone's list is read: the phone's names and exceptions added to
     * this device's own (a name once, ignoring case), its secrets switch kept.
     */
    fun merge(own: GuardSettings, phone: PhoneList): GuardSettings {
        val terms = (own.terms + phone.terms)
            .distinctBy { it.lowercase() }
            .sortedBy { it.lowercase() }
        return own.copy(terms = terms, allowed = (own.allowed + phone.allowed).distinct())
    }

    private const val BUFFER = 4_096
}

/** The code itself, drawn and read with ZXing core (the owner's approval under decision 9). */
object GuardListQr {

    private val writeHints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 4
    )

    private val readHints = mapOf(DecodeHintType.TRY_HARDER to true)

    /** [text]'s modules, one cell each with the quiet zone around; null when it doesn't fit one code. */
    fun matrix(text: String): BitMatrix? = try {
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, writeHints)
    } catch (_: WriterException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** The text of the QR code in a photo's ARGB [pixels], null when none is found. */
    fun read(pixels: IntArray, width: Int, height: Int): String? {
        val source: LuminanceSource = RGBLuminanceSource(width, height, pixels)
        for (binarized in listOf(BinaryBitmap(HybridBinarizer(source)), BinaryBitmap(GlobalHistogramBinarizer(source)))) {
            try {
                return QRCodeReader().decode(binarized, readHints).text
            } catch (_: ReaderException) {
                // the next binarizer, then nothing
            }
        }
        return null
    }
}
