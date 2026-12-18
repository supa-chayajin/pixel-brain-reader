package cloud.wafflecommons.pixelbrainreader.data.repository

import android.util.Log
import cloud.wafflecommons.pixelbrainreader.data.ai.ChatScopeRepository
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GamePages
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionController
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.OrphanedSessions
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.vault.MovedPaths
import cloud.wafflecommons.pixelbrainreader.data.work.BoardRepository
import cloud.wafflecommons.pixelbrainreader.data.work.InboxSnooze
import cloud.wafflecommons.pixelbrainreader.data.work.MeetingRepository
import cloud.wafflecommons.pixelbrainreader.data.work.MissionLogRepository
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectArrangementRepository
import cloud.wafflecommons.pixelbrainreader.data.work.WorkshopRepository
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What follows a move (15.0's MV, the owner's R36): what names a moved note or folder by its old path.
 * In the vault: the spaced echoes, the games' links and typed sessions (and, for a renamed game page,
 * the past week's Timeline lines, which carry its name), the projects' pins, the modes' folders, the
 * boards, the mission log's and the meetings' folders. On the phone: the Inbox's snoozes, the workshop
 * draft, the running game session and Chat's scope. Each part reads the disk first and writes only
 * when something it holds moved; an unreadable file is left as it is. A part that fails is logged and
 * the others go on: the move itself is done. [NoteMoves] calls it once the git lock is released, and
 * these writers request their own push. On a second device (15.0's SD6) only the parts kept on the
 * device follow: the vault's are the phone's, which follows the move when it pulls it ([PulledMoveFollower], SD7).
 */
@Singleton
class MoveFollowers @Inject constructor(
    private val echoes: dagger.Lazy<EchoReviewStore>,
    private val games: dagger.Lazy<GamesRepository>,
    private val gameSessions: dagger.Lazy<GameSessionController>,
    private val preferences: dagger.Lazy<UserPreferencesRepository>,
    private val workshops: dagger.Lazy<WorkshopRepository>,
    private val chatScope: dagger.Lazy<ChatScopeRepository>,
    private val projects: dagger.Lazy<ProjectArrangementRepository>,
    private val modes: dagger.Lazy<ModesRepository>,
    private val boards: dagger.Lazy<BoardRepository>,
    private val missionLog: dagger.Lazy<MissionLogRepository>,
    private val meetings: dagger.Lazy<MeetingRepository>,
    private val fileRepository: FileRepository
) {

    /** What named [from] (a file or a folder) names [to]; [today] dates the games' past week. */
    suspend fun follow(from: String, to: String, today: LocalDate) {
        if (!VaultWriteGate.readOnly) followOnThePhone(from, to, today)
        part("inbox snoozes") { preferences.get().updateInboxSnoozed { InboxSnooze.follow(it, from, to) } }
        part("workshop draft") {
            workshops.get().update { draft -> draft?.let { it.copy(notePath = MovedPaths.follow(it.notePath, from, to)) } }
        }
        part("chat scope") { chatScope.get().followMove(from, to) }
    }

    /** The vault's files and the phone's own game session: a second device leaves them to the phone. */
    private suspend fun followOnThePhone(from: String, to: String, today: LocalDate) {
        part("echoes") { echoes.get().followMove(from, to) }
        part("games") { games.get().followMove(from, to) }
        part("game session") { gameSessions.get().followMove(from, to) }
        part("game days") { followGameDays(from, to, today) }
        part("projects") {
            projects.get().update {
                it.copy(pinned = MovedPaths.followAll(it.pinned, from, to), hidden = MovedPaths.followAll(it.hidden, from, to))
            }
        }
        part("modes") { modes.get().followMove(from, to) }
        part("boards") { boards.get().followMove(from, to) }
        part("mission log") { missionLog.get().followMove(from, to) }
        part("meetings") { meetings.get().followMove(from, to) }
    }

    /**
     * A game page's key is its file's name, and its Timeline lines carry it: a renamed page takes the
     * past week's lines with it. A move to another folder keeps the name, and the lines.
     */
    private suspend fun followGameDays(from: String, to: String, today: LocalDate) {
        val oldKey = OrphanedSessions.keyOfPath(from)
        if (!from.endsWith(".md") || oldKey == OrphanedSessions.keyOfPath(to)) return
        val text = fileRepository.readFile(to) ?: return
        if (GamePages.parse(to, text) == null) return
        val days = games.get().sessionsBetween(today.minusDays(GamesRepository.PAST_DAYS), today)
            .mapNotNullTo(HashSet()) { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        gameSessions.get().refreshDays(days, replacingKeys = setOf(oldKey))
    }

    private suspend fun part(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The type and frames only: a message can hold a note's path.
            Log.w(TAG, "The move's $name didn't follow: " + AppScopeErrors.describe(e))
        }
    }

    private companion object {
        const val TAG = "MoveFollowers"
    }
}
