package cloud.wafflecommons.pixelbrainreader.data.brainmap

import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingTableSignature
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.vault.DailyNotePaths
import cloud.wafflecommons.pixelbrainreader.data.vault.MirrorNotes
import cloud.wafflecommons.pixelbrainreader.data.vault.VaultSchema
import kotlinx.serialization.Serializable

/**
 * The brain map as drawn (15.0's BM): each note's place and group and its nearest notes by meaning,
 * for the index whose [count], [newest] and [total] it was drawn from ([EmbeddingTableSignature]).
 * Kept in `filesDir/brain_map.json` ([BrainMapCache]) so it shows at once the next time.
 */
@Serializable
data class BrainMap(
    val version: Int = VERSION,
    val count: Int = 0,
    val newest: Long? = null,
    val total: Long? = null,
    val groups: Int = 0,
    val notes: List<MapNote> = emptyList()
) {
    /** Drawn from the index as it stands: nothing to draw again. */
    fun drawnFrom(signature: EmbeddingTableSignature): Boolean =
        count == signature.count && newest == signature.newest && total == signature.total

    /**
     * Drawn from the index as it stands, [embedded] being the notes it holds now. A move keeps the
     * table's signature (the note's time is kept, and its passages come back under the new path), so
     * a map that still names a note the index no longer holds is drawn again.
     */
    fun isFor(signature: EmbeddingTableSignature, embedded: Set<String>): Boolean =
        drawnFrom(signature) && notes.all { it.path in embedded }

    companion object {
        /**
         * Bumped when what a map holds or how it is drawn changes: an older file is drawn again.
         * 2: each note keeps its [BrainMapBuilder.NEAR_KEPT] nearest notes, not 15.
         */
        const val VERSION = 2
    }
}

/**
 * One note on the map: its place, its group, and its nearest notes (indices into [BrainMap.notes],
 * nearest first, [BrainMapBuilder.NEAR_KEPT] of them: more than a held note shows, so the notes a
 * mode or a chip hides still leave five).
 */
@Serializable
data class MapNote(
    val path: String,
    val x: Float,
    val y: Float,
    val group: Int,
    val near: List<Int> = emptyList()
)

/** One note's meaning for the map: the normalised mean of its passages' vectors. */
class NoteVector(val path: String, val vector: FloatArray)

/** Which notes go on the brain map (15.0's BM, the owner's answer). */
object BrainMapNotes {

    /**
     * Every indexed note but the daily notes (live or archived) and the desktop's worklogs; never a
     * private or a People note, whatever the AI's private switch says, nor a file under a hidden
     * folder (".claude/", ".obsidian/": the tools' files, not notes).
     */
    fun onMap(path: String): Boolean =
        path.endsWith(".md", ignoreCase = true) &&
            path.split('/').none { it.startsWith('.') } &&
            !inPrivateFolder(path) &&
            !VaultSchema.isPeopleNote(path) &&
            !DailyNotePaths.isDaily(path) &&
            !MirrorNotes.isWorklog(path)

    /** The top folder a note sits in, "" at the vault's root: what the map's chips show and hide. */
    fun topFolder(path: String): String = if ('/' in path) path.substringBefore('/') else ""

    private fun inPrivateFolder(path: String): Boolean =
        path == Visibility.PRIVATE_FOLDER || path.startsWith("${Visibility.PRIVATE_FOLDER}/")
}
