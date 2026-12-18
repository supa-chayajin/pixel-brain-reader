package cloud.wafflecommons.pixelbrainreader.ui.main

/** The snackbar lines of a move (15.0's MV): the file list's and Inbox filing's. */
object MoveLines {

    /** "Moved · links updated in 2 notes", or [what] alone when no link changed. */
    fun done(what: String, linkedNotes: Int): String = when (linkedNotes) {
        0 -> what
        1 -> "$what · links updated in 1 note"
        else -> "$what · links updated in $linkedNotes notes"
    }

    /** A move the confidentiality guard holds: done on disk, its commit waiting for review. */
    fun held(what: String): String = "$what · held by the confidentiality guard"
}

/**
 * A move's Undo, offered while its snackbar shows (15.0's MV, R30). [id] tells two offers apart when their
 * words are the same; [at] is when the move ended (elapsedRealtime).
 */
data class MoveUndoOffer(val id: Long, val message: String, val at: Long)

/** How long a move's Undo lasts: a screen that comes back later never brings it back. */
object MoveUndoWindow {
    /** A snackbar starts this soon after its move at most: later, the screen was elsewhere meanwhile. */
    const val SHOW_WITHIN_MS = 15_000L

    /** An Undo acts this soon after its move at most: the snackbar's longest wait (two minutes with Android's "time to take action") and a margin. */
    const val ACT_WITHIN_MS = 150_000L

    fun canShow(offer: MoveUndoOffer, now: Long): Boolean = now - offer.at in 0..SHOW_WITHIN_MS

    fun canAct(offer: MoveUndoOffer, now: Long): Boolean = now - offer.at in 0..ACT_WITHIN_MS
}
