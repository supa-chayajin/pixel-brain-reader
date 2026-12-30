package cloud.wafflecommons.pixelbrainreader.data.workers

import android.content.Context
import androidx.work.WorkManager
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.psn.PsnAccount
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamAccount
import cloud.wafflecommons.pixelbrainreader.data.games.xbox.XboxAccount
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The Games sync's two slots, kept while PlayStation, Xbox (13.3) or Steam (15.1) is connected. One worker runs
 * them all (XB6), so disconnecting one keeps the slots while another is connected; they go once none is.
 */
@Singleton
class GamesSyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val psn: PsnAccount,
    private val xbox: XboxAccount,
    private val steam: SteamAccount
) {
    /** Both slots (KEEP-based) while a platform is connected; none once none is; nothing on a read-only device. */
    suspend fun update() {
        if (VaultWriteGate.readOnly) return
        val workManager = WorkManager.getInstance(context)
        val connected = (psn.configured && psn.isConnected()) || (xbox.configured && xbox.isConnected()) || steam.isConnected()
        if (connected) GamesSyncWorker.ensureScheduled(workManager) else GamesSyncWorker.cancel(workManager)
    }
}
