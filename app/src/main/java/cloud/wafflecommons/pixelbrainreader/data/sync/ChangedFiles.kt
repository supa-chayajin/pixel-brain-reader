package cloud.wafflecommons.pixelbrainreader.data.sync

import cloud.wafflecommons.pixelbrainreader.data.device.ReadOnlyDeviceException
import cloud.wafflecommons.pixelbrainreader.data.guard.CommitHeldException
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHeldException
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHold
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.remote.PendingFile
import cloud.wafflecommons.pixelbrainreader.data.remote.PushRejectedException

/** What Push now did (13.6, WM4). */
enum class PushNowOutcome {
    /** Everything the phone held went to GitHub. */
    PUSHED,

    /** The confidentiality guard holds a change: it stays on the phone until reviewed. */
    HELD,

    /** A second device's commit waits for its phone's confidentiality list (15.0's SD8). */
    WAITING_FOR_LIST,

    /** A second device's change touches a place only the phone writes (15.0's SD8). */
    OUTSIDE_PLACES,

    /** GitHub's branch moved on: a sync (pull first) is needed before a push. */
    REJECTED,

    /** A read-only device pushes nothing. */
    READ_ONLY,

    /** The commit or the push failed for another reason (no network, no token…). */
    FAILED
}

/** Changed files (13.6, WM4), pure: what a file's row may show, the rows' order and what Push now said. */
object ChangedFiles {

    /** The largest text a diff reads, on either side. */
    const val MAX_DIFF_BYTES = 256 * 1024

    private val TEXT_EXTENSIONS = setOf("md", "txt", "json", "yml", "yaml", "csv", "canvas", "base", "toml")

    enum class Shown {
        /** Its diff, word by word. */
        DIFF,

        /** An encrypted note: that it changed, never its content. */
        ENCRYPTED,

        /** Work outside Work mode, a private file it hides, or any file while the screen is shared: its path only. */
        PATH_ONLY,

        /** Not text: nothing to compare. */
        BINARY
    }

    fun shown(path: String, visibility: Visibility): Shown = when {
        path.endsWith(".enc") -> Shown.ENCRYPTED
        visibility.screenShareSafe || !visibility.isVisible(path) -> Shown.PATH_ONLY
        path.substringAfterLast('/').substringAfterLast('.', "").lowercase() !in TEXT_EXTENSIONS -> Shown.BINARY
        else -> Shown.DIFF
    }

    /**
     * What an open diff shows under [visibility] now: a diff read in Work mode falls back to its
     * path-only line once the mode, or screen-share safe, hides the file (it is never re-read here).
     */
    fun showing(diff: ChangedFileDiff?, path: String, visibility: Visibility): ChangedFileDiff? =
        if (diff is ChangedFileDiff.Text && shown(path, visibility) != Shown.DIFF) ChangedFileDiff.PathOnly else diff

    /** The newest save first, then the deleted files (no save time), each by path. */
    fun ordered(files: List<PendingFile>): List<PendingFile> =
        files.sortedWith(compareByDescending<PendingFile> { it.savedAt ?: Long.MIN_VALUE }.thenBy { it.path })

    /** What the commit and the push of Push now said, the push's refusal first. */
    fun outcome(commitError: Throwable?, pushError: Throwable?): PushNowOutcome = when {
        commitError is ReadOnlyDeviceException || pushError is ReadOnlyDeviceException -> PushNowOutcome.READ_ONLY
        pushError is PushRejectedException -> PushNowOutcome.REJECTED
        commitError is SecondDeviceHeldException -> when (commitError.reason) {
            SecondDeviceHold.WAITING_FOR_LIST -> PushNowOutcome.WAITING_FOR_LIST
            SecondDeviceHold.OUTSIDE_PLACES -> PushNowOutcome.OUTSIDE_PLACES
        }
        commitError is CommitHeldException -> PushNowOutcome.HELD
        commitError != null || pushError != null -> PushNowOutcome.FAILED
        else -> PushNowOutcome.PUSHED
    }
}
