package cloud.wafflecommons.pixelbrainreader.data.daily

import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.ChoreEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.HomeRoomEntity
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectFormat
import cloud.wafflecommons.pixelbrainreader.data.repository.ChoreRepository
import cloud.wafflecommons.pixelbrainreader.data.work.WorkNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads what [DueToday] lists: the notes once from the `file_contents` mirror (no private note is in
 * it), the chores and rooms from Room. The mode's [Visibility] applies: work notes hide outside
 * Work mode. Never writes.
 */
@Singleton
class DueTodayRepository @Inject constructor(
    private val fileContentDao: FileContentDao,
    private val choreRepository: ChoreRepository,
    private val fileDao: FileDao
) {
    /** What [dueFlow]'s last read was made from, and what it found. */
    private class Read(val key: DueKey, val items: List<DueItem>)

    private data class DueKey(
        val today: LocalDate,
        val visibility: Visibility,
        val chores: List<ChoreEntity>,
        val rooms: List<HomeRoomEntity>,
        val notes: String
    )

    @Volatile
    private var lastRead: Read? = null

    /**
     * [due] as it changes (15.0: the watch's Today): with a chore, a room or a note saved here or
     * brought by a sync. The first answer comes at once, from the last read while nothing has changed;
     * after it, every note is read again only once the changes have settled ([SETTLE_MS]): a sync, or a
     * note being written, is one read.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun dueFlow(today: LocalDate, visibility: Visibility): Flow<List<DueItem>> = flow {
        var answered = false
        emitAll(
            combine(
                choreRepository.getAllChoresStream(), choreRepository.getAllRoomsStream(), fileDao.notesSignatureFlow()
            ) { chores, rooms, notes -> DueKey(today, visibility, chores, rooms, notes) }
                .distinctUntilChanged()
                .mapLatest { key ->
                    val items = lastRead?.takeIf { it.key == key }?.items ?: run {
                        if (answered) delay(SETTLE_MS)
                        due(today, visibility).also { lastRead = Read(key, it) }
                    }
                    answered = true
                    items
                }
        )
    }

    suspend fun due(today: LocalDate, visibility: Visibility): List<DueItem> = withContext(Dispatchers.IO) {
        val visible = fileContentDao.contentsUnder("").filter { it.path.endsWith(".md") && visibility.isVisible(it.path) }
        // A project the mode doesn't show (Off: none, Perso: the unticked ones) keeps its actions out too.
        val roots = ProjectFormat.group(
            visible.filter { it.path.startsWith("${ProjectFormat.PROJECTS_FOLDER}/") }.map { it.path to it.content }
        ).keys
        val notes = visible
            .filter { note -> ProjectFormat.projectFor(roots, note.path)?.let(visibility::showsProject) ?: true }
            .map { WorkNote.from(it.path, it.content) }
        val rooms = choreRepository.getAllRoomsStream().first().associate { it.id to it.name }
        val chores = choreRepository.getAllChoresStream().first()
        DueToday.sorted(DueToday.fromNotes(notes, today) + DueToday.fromChores(chores, rooms, today))
    }

    private companion object {
        /** How long the notes must have been left alone before they are read again. */
        const val SETTLE_MS = 15_000L
    }
}
