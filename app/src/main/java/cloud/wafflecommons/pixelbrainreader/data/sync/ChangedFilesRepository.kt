package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.remote.JGitProvider
import cloud.wafflecommons.pixelbrainreader.data.remote.PendingFile
import cloud.wafflecommons.pixelbrainreader.data.utils.NoteDiff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A changed file's diff as its page shows it (13.6, WM4). */
sealed interface ChangedFileDiff {
    data class Text(val diff: NoteDiff) : ChangedFileDiff
    data object Encrypted : ChangedFileDiff
    data object PathOnly : ChangedFileDiff
    data object Binary : ChangedFileDiff

    /** Too large to compare on the phone, or unreadable. */
    data object Unavailable : ChangedFileDiff
}

/**
 * Settings › Vault & device › Changed files (13.6, WM4): each file the phone holds that GitHub
 * doesn't ([JGitProvider.pendingFiles]), a file's diff against GitHub's side, and Push now (the
 * push scheduler's push-only path, never a pull). Reads only, but Push now.
 */
@Singleton
class ChangedFilesRepository @Inject constructor(
    private val jGitProvider: JGitProvider,
    private val pushScheduler: VaultPushScheduler
) {

    /** The files waiting, the newest save first; null when the clone can't be read. */
    suspend fun files(): List<PendingFile>? = jGitProvider.pendingFiles()?.let(ChangedFiles::ordered)

    /** [file]'s diff under [visibility]'s rules: computed off the main thread, never for an encrypted or hidden file. */
    suspend fun diff(file: PendingFile, visibility: Visibility): ChangedFileDiff {
        when (ChangedFiles.shown(file.path, visibility)) {
            ChangedFiles.Shown.ENCRYPTED -> return ChangedFileDiff.Encrypted
            ChangedFiles.Shown.PATH_ONLY -> return ChangedFileDiff.PathOnly
            ChangedFiles.Shown.BINARY -> return ChangedFileDiff.Binary
            ChangedFiles.Shown.DIFF -> Unit
        }
        val texts = jGitProvider.pendingTexts(file.path, ChangedFiles.MAX_DIFF_BYTES)
        val missingBefore = texts.before == null && file.kind != PendingFile.Kind.ADDED
        val missingNow = texts.now == null && file.kind != PendingFile.Kind.DELETED
        if (missingBefore || missingNow) return ChangedFileDiff.Unavailable
        return withContext(Dispatchers.Default) { ChangedFileDiff.Text(NoteDiff.of(texts.before.orEmpty(), texts.now.orEmpty())) }
    }

    /** Runs to its end when the page closes mid-way: a commit without its push would only wait for the next one. */
    suspend fun pushNow(): PushNowOutcome = withContext(NonCancellable) { pushScheduler.pushAtOnce() }
}
