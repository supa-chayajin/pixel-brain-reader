package cloud.wafflecommons.pixelbrainreader.data.brainmap

import cloud.wafflecommons.pixelbrainreader.data.vault.NoteLocation
import cloud.wafflecommons.pixelbrainreader.data.work.projectDisplayName

/**
 * The brain map as one screen shows it (15.0's BM): the notes its mode and the folder chips leave,
 * numbered 0 until [size] (x at 2i and y at 2i + 1 of [xy]), the names of their groups worked out
 * from those notes alone (a hidden work note never names a group), and the chips.
 */
class ShownMap(
    val paths: List<String>,
    val titles: List<String>,
    /** The titles folded for the search ([ClusterNames.fold]). */
    val folded: List<String>,
    val xy: FloatArray,
    val groups: IntArray,
    val recent: BooleanArray,
    /** Each shown note's nearest shown notes, nearest first, at most [ShownMaps.NEIGHBOURS]. */
    val near: List<IntArray>,
    val labels: List<GroupLabel>,
    val folders: List<FolderChip>,
    /** The groups the whole map has: the colours stay the same whatever is hidden. */
    val groupCount: Int,
    /** Which drawing this is: a new one is framed again, a change of mode or chips isn't. */
    val drawing: String
) {
    val size: Int get() = paths.size

    private val byPath: Map<String, Int> by lazy { HashMap<String, Int>(paths.size * 2).also { m -> paths.forEachIndexed { i, p -> m[p] = i } } }

    /** The note at [path] as numbered here, or -1 when this screen doesn't show it. */
    fun indexOf(path: String): Int = byPath[path] ?: -1
}

/** A group's name, at the middle of its shown notes. */
data class GroupLabel(val group: Int, val name: String, val x: Float, val y: Float, val notes: Int)

/** A top folder's chip: [shown] while its notes are on the map. */
data class FolderChip(val folder: String, val label: String, val notes: Int, val shown: Boolean)

object ShownMaps {

    /** The lines a held note draws to its nearest notes (the owner's answer: five). */
    const val NEIGHBOURS = 5

    /**
     * What [map] shows: the notes [visible] accepts (the mode's visibility) whose top folder isn't in
     * [hiddenFolders]; [recent] = the paths changed lately, drawn brighter. The chips list the top
     * folders of the notes [visible] accepts, A to Z, the vault's root last.
     */
    fun of(map: BrainMap, visible: (String) -> Boolean, hiddenFolders: Set<String>, recent: Set<String>): ShownMap {
        val inMode = map.notes.indices.filter { visible(map.notes[it].path) }
        val counts = inMode.groupingBy { BrainMapNotes.topFolder(map.notes[it].path) }.eachCount()
        val folders = counts.keys
            .sortedWith(compareBy<String> { it.isEmpty() }.thenBy { it })
            .map { folder ->
                FolderChip(
                    folder = folder,
                    label = if (folder.isEmpty()) NoteLocation.ROOT else projectDisplayName(folder),
                    notes = counts.getValue(folder),
                    shown = folder !in hiddenFolders
                )
            }
        val kept = inMode.filter { BrainMapNotes.topFolder(map.notes[it].path) !in hiddenFolders }
        val shownIndex = HashMap<Int, Int>(kept.size * 2)
        kept.forEachIndexed { shown, original -> shownIndex[original] = shown }
        val notes = kept.map { map.notes[it] }
        val titles = notes.map { ClusterNames.title(it.path) }
        val xy = FloatArray(notes.size * 2)
        notes.forEachIndexed { i, note ->
            xy[2 * i] = note.x
            xy[2 * i + 1] = note.y
        }
        val near = notes.map { note ->
            note.near.asSequence().mapNotNull { shownIndex[it] }.take(NEIGHBOURS).toList().toIntArray()
        }
        val paths = notes.map { it.path }
        return ShownMap(
            paths = paths,
            titles = titles,
            folded = titles.map { ClusterNames.fold(it) },
            xy = xy,
            groups = IntArray(notes.size) { notes[it].group },
            recent = BooleanArray(notes.size) { notes[it].path in recent },
            near = near,
            labels = labels(notes, paths),
            folders = folders,
            groupCount = map.groups,
            drawing = "${map.count}/${map.newest}/${map.total}"
        )
    }

    private fun labels(notes: List<MapNote>, paths: List<String>): List<GroupLabel> {
        val byGroup = notes.indices.groupBy { notes[it].group }.toSortedMap()
        val names = ClusterNames.names(byGroup.values.map { members -> members.map { paths[it] } }, paths)
        return byGroup.entries.mapIndexed { place, (group, members) ->
            GroupLabel(
                group = group,
                name = names[place],
                x = members.map { notes[it].x }.average().toFloat(),
                y = members.map { notes[it].y }.average().toFloat(),
                notes = members.size
            )
        }
    }
}
