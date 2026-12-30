package cloud.wafflecommons.pixelbrainreader.data.guard

import android.content.Context
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.notifications.NotificationHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The confidentiality guard (fail-closed): before every commit, the staged additions are checked
 * against the on-device deny-list and the secret patterns. Anything found holds the commit —
 * nothing is recorded, so nothing can be pushed — until the user edits the note, moves it to the
 * private vault, or allows the finding.
 *
 * [held] is the last check's result; a hold also posts a notification that names no content.
 */
@Singleton
class ConfidentialityGuard @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: GuardStore
) : CommitGuard {

    private val lock = Any()

    @Volatile
    private var loaded = false

    private val _settings = MutableStateFlow(GuardSettings())
    val settings: StateFlow<GuardSettings> = _settings.asStateFlow()

    private val _held = MutableStateFlow<List<GuardFinding>>(emptyList())
    val held: StateFlow<List<GuardFinding>> = _held.asStateFlow()

    /**
     * Why the last commit or check on a second device was held before the review (15.0's SD8); null
     * once one passes it. The guard's page says it, as its notice does.
     */
    private val _secondDeviceHold = MutableStateFlow<SecondDeviceHold?>(null)
    val secondDeviceHold: StateFlow<SecondDeviceHold?> = _secondDeviceHold.asStateFlow()

    /** When the guard last checked pending changes (a commit or a manual check); null since start. */
    private val _lastCheckMillis = MutableStateFlow<Long?>(null)
    val lastCheckMillis: StateFlow<Long?> = _lastCheckMillis.asStateFlow()

    /** What the notice says now: the findings' signature, a [SecondDeviceHold], or null. */
    private var notifiedSignature: Any? = null
    private var notificationCleared = false

    val settingsWereReset: Boolean get() = store.wasReset

    /** The settings, loaded on first use. Keystore-backed: call off the main thread. */
    fun current(): GuardSettings = synchronized(lock) {
        if (!loaded) {
            _settings.value = store.load()
            loaded = true
        }
        _settings.value
    }

    override fun review(changes: List<StagedText>): List<GuardFinding> {
        val findings = ConfidentialityScanner.review(changes, current())
        publish(findings)
        return findings
    }

    override fun mentionsProtectedTerm(message: String): Boolean =
        ConfidentialityScanner.mentionsAny(message, current().terms)

    /** A second device judges nothing before it holds the phone's list (15.0's SD3). Keystore-backed: off the main thread. */
    override fun ready(): Boolean = !VaultWriteGate.secondDevice || store.hasPhoneList()

    /**
     * A second device's commit held before the review (15.0's SD8, the owner's answer of 2026-12-19):
     * the guard's notice says why in its own words, once per reason. The next commit that passes, or
     * the phone's list read, takes it away.
     */
    override fun heldOnSecondDevice(hold: SecondDeviceHeldException) {
        _secondDeviceHold.value = hold.reason
        synchronized(lock) {
            notificationCleared = false
            if (notifiedSignature != hold.reason) {
                NotificationHelper.postSecondDeviceHold(context, hold.reason)
                notifiedSignature = hold.reason
            }
        }
    }

    /** When this device last read its phone's list (15.0's SD4); null before the first read. Keystore-backed. */
    fun phoneListAt(): Long? = store.phoneListAt()

    /**
     * A second device reads its phone's [list] (15.0's SD4): the phone's names and exceptions join this
     * device's own in the place of those the last read gave (15.1's GL), kept with the moment; findings
     * nothing holds any more stop holding. Returns how many names left: the phone no longer has them.
     */
    fun importPhoneList(list: GuardListCode.PhoneList, atMillis: Long): Int {
        val followed = synchronized(lock) {
            val next = GuardListCode.follow(current(), store.phoneGave(), list)
            store.savePhoneList(next.settings, next.gave, atMillis)
            _settings.value = next.settings
            // The wait it ends goes with its notice; the push the page asks next says what holds then.
            if (notifiedSignature == SecondDeviceHold.WAITING_FOR_LIST) notifiedSignature = null
            _secondDeviceHold.compareAndSet(SecondDeviceHold.WAITING_FOR_LIST, null)
            next
        }
        publish(ConfidentialityScanner.stillHeld(_held.value, followed.settings), checked = false)
        return followed.gone
    }

    /**
     * A fresh clone ([cloud.wafflecommons.pixelbrainreader.data.device.LocalCopyReset]): what the old copy
     * held back goes with it, so the hold leaves this page and its notice. A list read from the old vault's
     * phone says nothing of the new one's: a second device waits for its own phone's again. The names it
     * brought stay protected until then; what it allowed, in the old vault's notes, doesn't.
     * Keystore-backed: off the main thread.
     */
    fun afterCopyReset() {
        synchronized(lock) {
            if (store.hasPhoneList()) {
                val kept = current().copy(allowed = emptyList())
                store.forgetPhoneList(kept, store.phoneGave().copy(allowed = emptyList()))
                _settings.value = kept
            }
            notifiedSignature = null
            notificationCleared = true
        }
        _held.value = emptyList()
        _secondDeviceHold.value = null
        _lastCheckMillis.value = null
        NotificationHelper.cancelGuardHold(context)
    }

    /** Applies [transform] to the stored settings; findings it clears stop holding right away. */
    fun update(transform: (GuardSettings) -> GuardSettings) {
        val next = synchronized(lock) {
            val updated = transform(current())
            store.save(updated)
            _settings.value = updated
            updated
        }
        publish(ConfidentialityScanner.stillHeld(_held.value, next), checked = false)
    }

    private fun publish(findings: List<GuardFinding>, checked: Boolean = true) {
        _held.value = findings
        if (checked) {
            _lastCheckMillis.value = System.currentTimeMillis()
            _secondDeviceHold.value = null // a review runs only for a commit the second device's test let through
        }
        synchronized(lock) {
            // A settings change judges no commit: a second device's hold, said by the last one, stays said.
            if (!checked && notifiedSignature is SecondDeviceHold) return
            if (findings.isEmpty()) {
                if (!notificationCleared) NotificationHelper.cancelGuardHold(context)
                notificationCleared = true
                notifiedSignature = null
                return
            }
            notificationCleared = false
            val signature = findings.map { it.path to it.ruleKey }.toSet().hashCode()
            if (signature != notifiedSignature) {
                NotificationHelper.postGuardHold(context, findings.size, findings.map { it.path }.distinct().size)
                notifiedSignature = signature
            }
        }
    }
}
