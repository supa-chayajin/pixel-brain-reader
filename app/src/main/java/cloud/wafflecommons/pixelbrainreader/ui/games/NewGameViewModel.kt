package cloud.wafflecommons.pixelbrainreader.ui.games

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.games.GamePageCreation
import cloud.wafflecommons.pixelbrainreader.data.games.GameState
import cloud.wafflecommons.pixelbrainreader.data.games.GameTemplate
import cloud.wafflecommons.pixelbrainreader.data.games.GamesRepository
import cloud.wafflecommons.pixelbrainreader.data.games.NewGameCheck
import cloud.wafflecommons.pixelbrainreader.data.games.NewGameResult
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.di.AppScopeErrors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Why New game wrote nothing, as its dialog says it (13.7, NG): the line, and what it offers to
 * open instead: a game page ([pagePath], named [pageTitle]) or, when what is in the way isn't one,
 * the note at [notePath]. [anyway]: a question, not a refusal (the owner's A15, a title that looks
 * like a page's): Create becomes Create anyway.
 */
data class NewGameRefusal(
    val message: String,
    val pagePath: String? = null,
    val pageTitle: String? = null,
    val notePath: String? = null,
    val anyway: Boolean = false
)

/** New game's dialog (13.7, NG): a Create running, and why the last one wrote nothing. */
data class NewGameUiState(val creating: Boolean = false, val refusal: NewGameRefusal? = null)

/** New game's choices and words (13.7, NG, pure). */
internal object NewGameLines {

    /** The states a new game starts in, in the dialog's order (A10); the first is the default. */
    val STATES: List<GameState> = listOf(GameState.BACKLOG, GameState.NEXT, GameState.PLAYING)

    /** Create is offered once something of [title] makes a file name (the page's own rule). */
    fun canCreate(title: String): Boolean = GamePageCreation.keyOf(GamePageCreation.pageTitle(title), '_').isNotEmpty()

    /** What the dialog says after [result]: null once the page is written. */
    fun refusal(result: NewGameResult): NewGameRefusal? = when (result) {
        is NewGameResult.Created -> null
        is NewGameResult.LooksLike -> NewGameRefusal(
            "Looks like “${result.page.title}”. Create anyway?",
            pagePath = result.page.path,
            pageTitle = result.page.title,
            anyway = true
        )
        NewGameResult.ReadOnly -> NewGameRefusal(VaultWriteGate.onYourPhone("add games on your phone."))
        NewGameResult.Failed -> NewGameRefusal("The page couldn't be written.")
        is NewGameResult.Refused -> refusal(result.why)
    }

    private fun refusal(why: NewGameCheck.Refusal): NewGameRefusal = when (why) {
        is NewGameCheck.Answered -> why.page?.let { page ->
            NewGameRefusal("“${page.title}” already has this title.", pagePath = page.path, pageTitle = page.title)
        } ?: NewGameRefusal("A game page already has this title.")
        is NewGameCheck.Taken -> {
            val page = why.page
            val existing = why.existing
            when {
                page != null -> NewGameRefusal("The page “${page.title}” is already where this one would go.", pagePath = page.path, pageTitle = page.title)
                existing != null -> NewGameRefusal("A note is already where this page would go.", notePath = existing)
                else -> NewGameRefusal("Something with this name is already in the vault, perhaps with another case.")
            }
        }
        NewGameCheck.NoTitle -> NewGameRefusal("This title makes no file name: use letters or digits.")
    }
}

/**
 * New game on the Games tab (13.7, NG): one Create at a time, through [GamesRepository.createGame]
 * (disk first, never over a note, refused on a read-only device). Written, the page's path comes
 * once on [created] and the tab opens it; refused, [state] says why and what to open instead.
 */
@HiltViewModel
class NewGameViewModel @Inject constructor(
    private val games: GamesRepository,
    private val clock: AppClock
) : ViewModel() {

    private val _state = MutableStateFlow(NewGameUiState())
    val state: StateFlow<NewGameUiState> = _state.asStateFlow()

    private val _created = Channel<String>(Channel.BUFFERED)

    /** Each page New game wrote, by path, once: the tab opens it. */
    val created: Flow<String> = _created.receiveAsFlow()

    /** Writes the page for [title], of [kind], in [gameState] ([anyway]: past "Looks like…"); ignored while a Create runs. */
    fun create(title: String, kind: GameTemplate, gameState: GameState, anyway: Boolean = false) {
        if (_state.value.creating) return
        _state.value = NewGameUiState(creating = true)
        viewModelScope.launch {
            val result = try {
                // AppClock's day: Playing's `started` follows midnight.
                games.createGame(title, kind, gameState, clock.today.value, anyway)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The type and frames only: a message can hold the page's path.
                Log.w(TAG, "New game couldn't write its page: " + AppScopeErrors.describe(e))
                NewGameResult.Failed
            }
            _state.value = NewGameUiState(refusal = NewGameLines.refusal(result))
            if (result is NewGameResult.Created) _created.send(result.page.path)
        }
    }

    /** The dialog opened again, or its title changed: the last refusal goes. */
    fun clearRefusal() {
        _state.update { if (it.refusal == null) it else it.copy(refusal = null) }
    }

    private companion object {
        const val TAG = "NewGame"
    }
}
