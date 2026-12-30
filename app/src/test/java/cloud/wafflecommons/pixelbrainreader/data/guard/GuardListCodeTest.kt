package cloud.wafflecommons.pixelbrainreader.data.guard

import com.google.zxing.common.BitMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import kotlin.random.Random

/** The phone's list as one QR code (15.0's SD4): what goes in comes out, and nothing else reads as a list. */
class GuardListCodeTest {

    private val settings = GuardSettings(
        terms = listOf("Acme", "Zorg Industries"),
        detectSecrets = false,
        allowed = listOf(AllowEntry("20_Projects/Notes/plan.md", "term:acme"), AllowEntry("30_Areas/", "secret:jwt"))
    )

    @Test
    fun `a list reads back as it was written, the secrets switch left out`() {
        val list = GuardListCode.decode(GuardListCode.encode(settings))

        assertEquals(GuardListCode.PhoneList(settings.terms, settings.allowed), list)
    }

    @Test
    fun `anything else is no list`() {
        val code = GuardListCode.encode(settings)
        assertNull(GuardListCode.decode("https://example.org/a"))
        assertNull(GuardListCode.decode("PBRGUARD1:"))
        assertNull(GuardListCode.decode("PBRGUARD1:!!not base64!!"))
        assertNull(GuardListCode.decode(GuardListCode.PREFIX + Base64.getUrlEncoder().encodeToString("plain text".toByteArray())))
        assertNull("a damaged code", GuardListCode.decode(code.dropLast(6)))
        assertNull("another version", GuardListCode.decode(code.replace("PBRGUARD1:", "PBRGUARD2:")))
    }

    @Test
    fun `a code that would inflate past its cap is refused`() {
        val huge = GuardSettings(terms = List(40_000) { "aaaaaaaaaa" })

        assertNull(GuardListCode.decode(GuardListCode.encode(huge)))
    }

    @Test
    fun `names too short to match are dropped and the rest trimmed`() {
        val code = GuardListCode.encode(GuardSettings(terms = listOf("  Acme ", "x", " ")))

        assertEquals(listOf("Acme"), GuardListCode.decode(code)?.terms)
    }

    private val none = GuardListCode.PhoneList()

    @Test
    fun `the phone's names and exceptions join this device's own, its switch kept`() {
        val own = GuardSettings(terms = listOf("acme", "Local"), detectSecrets = false, allowed = listOf(AllowEntry("a.md", "r1")))
        val phone = GuardListCode.PhoneList(listOf("ACME", "Zorg"), listOf(AllowEntry("a.md", "r1"), AllowEntry("b/", "r2")))

        val read = GuardListCode.follow(own, none, phone)

        assertEquals(listOf("acme", "Local", "Zorg"), read.settings.terms)
        assertFalse(read.settings.detectSecrets)
        assertEquals(listOf(AllowEntry("a.md", "r1"), AllowEntry("b/", "r2")), read.settings.allowed)
        assertEquals("only what this device didn't have by itself", GuardListCode.PhoneList(listOf("Zorg"), listOf(AllowEntry("b/", "r2"))), read.gave)
        assertEquals(0, read.gone)
    }

    @Test
    fun `reading the code again replaces what the phone gave, this device's own names stay (GL)`() {
        val own = GuardSettings(terms = listOf("acme", "Local"), allowed = listOf(AllowEntry("a.md", "r1")))
        val first = GuardListCode.follow(
            own, none, GuardListCode.PhoneList(listOf("ACME", "Zorg", "Umbra"), listOf(AllowEntry("a.md", "r1"), AllowEntry("b/", "r2")))
        )

        // The phone dropped ACME and Zorg and an exception, and added one name.
        val second = GuardListCode.follow(first.settings, first.gave, GuardListCode.PhoneList(listOf("umbra", "Vantage")))

        assertEquals("ACME was this device's own too", listOf("acme", "Local", "umbra", "Vantage"), second.settings.terms)
        assertEquals(listOf(AllowEntry("a.md", "r1")), second.settings.allowed)
        assertEquals("Zorg alone left: another spelling is the same name", 1, second.gone)
        assertEquals(GuardListCode.PhoneList(listOf("umbra", "Vantage")), second.gave)
    }

    @Test
    fun `an empty list on the phone takes back all it gave, and nothing else (GL)`() {
        val first = GuardListCode.follow(GuardSettings(terms = listOf("Local")), none, GuardListCode.PhoneList(listOf("Zorg", "Umbra")))

        val second = GuardListCode.follow(first.settings, first.gave, none)

        assertEquals(listOf("Local"), second.settings.terms)
        assertEquals(2, second.gone)
        assertEquals(none, second.gave)
    }

    @Test
    fun `a list 15_0 read counts as this device's own, nothing of it leaves by itself (GL)`() {
        val fromBefore = GuardSettings(terms = listOf("Local", "Zorg"))

        val read = GuardListCode.follow(fromBefore, none, GuardListCode.PhoneList(listOf("Umbra")))

        assertEquals(listOf("Local", "Umbra", "Zorg"), read.settings.terms)
        assertEquals(0, read.gone)
    }

    @Test
    fun `a name removed here comes back while the phone has it, and one added here stays (GL)`() {
        val first = GuardListCode.follow(GuardSettings(), none, GuardListCode.PhoneList(listOf("Zorg", "Umbra")))
        val changedHere = first.settings.copy(terms = listOf("Local", "Umbra"))

        val second = GuardListCode.follow(changedHere, first.gave, GuardListCode.PhoneList(listOf("Zorg")))

        assertEquals(listOf("Local", "Zorg"), second.settings.terms)
        assertEquals(1, second.gone)
    }

    @Test
    fun `the code survives a photograph`() {
        val text = GuardListCode.encode(settings)
        val matrix = requireNotNull(GuardListQr.matrix(text))

        val (pixels, width, height) = photograph(matrix, scale = 6)

        assertEquals(text, GuardListQr.read(pixels, width, height))
        assertNull("a photo without a code", GuardListQr.read(IntArray(width * height) { 0xFFE0E0E0.toInt() }, width, height))
    }

    @Test
    fun `a long list still fits one code`() {
        val random = Random(3)
        val long = GuardSettings(
            terms = List(60) { i -> "Client ${words(random, 2)} $i" },
            allowed = List(25) { i -> AllowEntry("20_Projects/Project $i/Meetings/2026-12-${10 + i % 18} review.md", "term:client$i") }
        )
        val text = GuardListCode.encode(long)

        assertTrue("${text.length} characters", GuardListCode.fits(text))
        assertNotNull(GuardListQr.matrix(text))
    }

    @Test
    fun `a list too long for one code says so`() {
        val random = Random(5)
        val text = GuardListCode.encode(GuardSettings(terms = List(500) { words(random, 3) }))

        assertFalse(GuardListCode.fits(text))
        assertNull(GuardListQr.matrix(text))
    }

    // ------------------------------------------------------------------ helpers

    private fun words(random: Random, count: Int): String =
        List(count) { String(CharArray(random.nextInt(4, 10)) { 'a' + random.nextInt(26) }) }.joinToString(" ")

    /** [matrix] drawn [scale] pixels a module on a grey page, with some noise: a phone screen photographed. */
    private fun photograph(matrix: BitMatrix, scale: Int): Triple<IntArray, Int, Int> {
        val pad = 40
        val width = matrix.width * scale + pad * 2
        val height = matrix.height * scale + pad * 2
        val random = Random(7)
        val pixels = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            val mx = x - pad
            val my = y - pad
            val dark = mx >= 0 && my >= 0 && mx < matrix.width * scale && my < matrix.height * scale && matrix.get(mx / scale, my / scale)
            val v = ((if (dark) 35 else 215) + random.nextInt(-25, 26)).coerceIn(0, 255)
            pixels[y * width + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Triple(pixels, width, height)
    }
}
