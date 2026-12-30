package cloud.wafflecommons.pixelbrainreader.data.guard

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The guard's one notice (15.0's SD8, the owner's answer of 2026-12-19): a second device's own hold
 * says why in its own words, once per reason, and leaves when a commit passes or the phone's list is
 * read. 15.0's tablet check found such a hold said nowhere outside the guard's page.
 */
class ConfidentialityGuardNoticeTest {

    private var listRead = false
    private var gave = GuardListCode.PhoneList()
    private val store = mockk<GuardStore> {
        every { load() } returns GuardSettings(terms = listOf("Zorblax"), detectSecrets = false)
        every { wasReset } returns false
        every { save(any()) } just Runs
        every { savePhoneList(any(), any(), any()) } answers {
            listRead = true
            gave = secondArg()
        }
        every { forgetPhoneList(any(), any()) } answers {
            listRead = false
            gave = secondArg()
        }
        every { phoneGave() } answers { gave }
        every { hasPhoneList() } answers { listRead }
        every { phoneListAt() } answers { if (listRead) 1L else null }
    }
    private val guard = ConfidentialityGuard(mockk<Context>(relaxed = true), store)
    private val said = mutableListOf<SecondDeviceHold>()

    private val waiting = SecondDeviceHeldException.noPhoneList()
    private val outside = SecondDeviceHeldException.outside(listOf("10_Journal/data/habits/habits.json"))

    @Before
    fun setUp() {
        mockkObject(NotificationHelper)
        every { NotificationHelper.postSecondDeviceHold(any(), capture(said)) } just Runs
        every { NotificationHelper.postGuardHold(any(), any(), any()) } just Runs
        every { NotificationHelper.cancelGuardHold(any()) } just Runs
        VaultWriteGate.follow(DeviceKind.SECOND)
    }

    @After
    fun tearDown() {
        unmockkObject(NotificationHelper)
        VaultWriteGate.follow(DeviceKind.PHONE)
    }

    private fun staged(text: String) =
        StagedText(path = "00_Inbox/Capture.md", oldPath = null, oldText = null, newText = text, isNewPath = false)

    @Test
    fun `a wait for the phone's list is said once, however many commits it holds`() {
        repeat(3) { guard.heldOnSecondDevice(waiting) }

        assertEquals(listOf(SecondDeviceHold.WAITING_FOR_LIST), said)
    }

    @Test
    fun `another reason is said in its place`() {
        guard.heldOnSecondDevice(waiting)
        guard.heldOnSecondDevice(outside)

        assertEquals(listOf(SecondDeviceHold.WAITING_FOR_LIST, SecondDeviceHold.OUTSIDE_PLACES), said)
    }

    @Test
    fun `a commit that passes takes the notice away, and the next hold says it again`() {
        guard.heldOnSecondDevice(outside)

        assertTrue(guard.review(listOf(staged("une idée\n"))).isEmpty())
        verify(exactly = 1) { NotificationHelper.cancelGuardHold(any()) }

        guard.heldOnSecondDevice(outside)
        assertEquals(2, said.size)
    }

    @Test
    fun `a settings change judges no commit, so the hold stays said`() {
        guard.heldOnSecondDevice(waiting)

        guard.update { it.copy(detectSecrets = true) }

        verify(exactly = 0) { NotificationHelper.cancelGuardHold(any()) }
    }

    @Test
    fun `reading the phone's list takes its wait away`() {
        guard.heldOnSecondDevice(waiting)

        guard.importPhoneList(GuardListCode.PhoneList(terms = listOf("Quuxly")), atMillis = 1L)

        verify(exactly = 1) { NotificationHelper.cancelGuardHold(any()) }
        assertTrue(guard.ready())
    }

    @Test
    fun `reading the list keeps a hold in the phone's places said`() {
        guard.heldOnSecondDevice(outside)

        guard.importPhoneList(GuardListCode.PhoneList(terms = listOf("Quuxly")), atMillis = 1L)

        verify(exactly = 0) { NotificationHelper.cancelGuardHold(any()) }
    }

    @Test
    fun `the guard page's first card follows the hold the notice says`() {
        assertNull(guard.secondDeviceHold.value)

        guard.heldOnSecondDevice(waiting)
        assertEquals(SecondDeviceHold.WAITING_FOR_LIST, guard.secondDeviceHold.value)

        guard.update { it.copy(detectSecrets = true) }
        assertEquals("a settings change judges no commit", SecondDeviceHold.WAITING_FOR_LIST, guard.secondDeviceHold.value)

        guard.importPhoneList(GuardListCode.PhoneList(terms = listOf("Quuxly")), atMillis = 1L)
        assertNull("the list read ends the wait", guard.secondDeviceHold.value)

        guard.heldOnSecondDevice(outside)
        guard.importPhoneList(GuardListCode.PhoneList(terms = listOf("Quuxly")), atMillis = 2L)
        assertEquals("a change in the phone's places outlives the list", SecondDeviceHold.OUTSIDE_PLACES, guard.secondDeviceHold.value)

        guard.review(listOf(staged("une idée\n")))
        assertNull("a commit that passes clears it", guard.secondDeviceHold.value)
    }

    @Test
    fun `findings take the notice over, and a later hold says itself again`() {
        guard.heldOnSecondDevice(outside)

        assertEquals(1, guard.review(listOf(staged("Zorblax, the launch\n"))).size)
        verify(exactly = 1) { NotificationHelper.postGuardHold(any(), 1, 1) }

        guard.heldOnSecondDevice(outside)
        assertEquals(2, said.size)
    }

    @Test
    fun `a fresh copy takes the old one's hold and its notice away`() {
        guard.review(listOf(staged("Zorblax, the launch\n")))
        guard.heldOnSecondDevice(outside)

        guard.afterCopyReset()

        assertTrue(guard.held.value.isEmpty())
        assertNull(guard.secondDeviceHold.value)
        assertNull("nothing was checked in the new copy", guard.lastCheckMillis.value)
        verify(exactly = 1) { NotificationHelper.cancelGuardHold(any()) }

        guard.heldOnSecondDevice(outside)
        assertEquals("the new copy's own hold is said", 2, said.size)
    }

    @Test
    fun `a list read from the old vault's phone never stands for the new one's`() {
        val allowed = AllowEntry(scope = "00_Inbox/", ruleKey = "secrets")
        guard.importPhoneList(GuardListCode.PhoneList(terms = listOf("Quuxly"), allowed = listOf(allowed)), atMillis = 1L)
        assertTrue(guard.ready())

        guard.afterCopyReset()

        assertFalse("it waits for the new vault's phone", guard.ready())
        assertEquals("the names stay protected", setOf("Zorblax", "Quuxly"), guard.settings.value.terms.toSet())
        assertTrue("what the old phone allowed doesn't", guard.settings.value.allowed.isEmpty())
        verify(exactly = 1) { store.forgetPhoneList(guard.settings.value, GuardListCode.PhoneList(terms = listOf("Quuxly"))) }

        assertEquals("the new phone's list takes the old one's place", 1, guard.importPhoneList(GuardListCode.PhoneList(terms = listOf("Vantage")), atMillis = 2L))
        assertEquals(listOf("Vantage", "Zorblax"), guard.settings.value.terms)
    }

    @Test
    fun `a name the phone dropped stops holding here once its code is read again (GL)`() {
        guard.importPhoneList(GuardListCode.PhoneList(terms = listOf("Quuxly")), atMillis = 1L)
        guard.review(listOf(staged("Quuxly and Zorblax\n")))
        assertEquals(2, guard.held.value.size)

        val gone = guard.importPhoneList(GuardListCode.PhoneList(), atMillis = 2L)

        assertEquals(1, gone)
        assertEquals("this device's own name still holds", listOf("term:zorblax"), guard.held.value.map { it.ruleKey })
        assertEquals(listOf("Zorblax"), guard.settings.value.terms)
    }

    @Test
    fun `a phone keeps what it allowed`() {
        guard.update { it.copy(allowed = listOf(AllowEntry(scope = "00_Inbox/", ruleKey = "secrets"))) }

        guard.afterCopyReset()

        assertEquals(1, guard.settings.value.allowed.size)
        verify(exactly = 0) { store.forgetPhoneList(any(), any()) }
    }
}
