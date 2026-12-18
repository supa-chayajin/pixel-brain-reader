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
