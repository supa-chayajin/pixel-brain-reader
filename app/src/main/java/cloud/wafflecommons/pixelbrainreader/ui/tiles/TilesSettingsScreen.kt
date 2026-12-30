@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.Manifest
import android.app.StatusBarManager
import android.content.Context
import android.graphics.drawable.Icon as TileIcon
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.calendar.PhoneCalendar
import cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsGroup
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsNote
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPage
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPageScaffold
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Which of the app's tiles are in the shade, as Android last told each one ([ShadeTileService]). */
@HiltViewModel
class TilesSettingsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val calendar: PhoneCalendar
) : ViewModel() {

    val inShade: StateFlow<Set<String>> = preferences.tilesInShade.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun calendarAllowed(): Boolean = calendar.allowed()

    /** Android's answer to Add, for a tile that hasn't told us itself yet. */
    fun added(tile: ShadeTile) {
        viewModelScope.launch { preferences.setTileInShade(tile.key, true) }
    }
}

/**
 * Settings › Your day › Quick Settings tiles (15.1's QT; the owner's answer of 2026-12-30): what each tile
 * does, and a button that asks Android to add it, instead of looking for it in the shade's edit view. A
 * tile leaves the shade there alone. On another device, only the tiles that work there.
 */
@Composable
fun TilesSettingsScreen(onBack: () -> Unit, viewModel: TilesSettingsViewModel = hiltViewModel()) {
    val inShade by viewModel.inShade.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    fun add(tile: ShadeTile) = askToAdd(context, tile) { answer ->
        when (answer) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> viewModel.added(tile)
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                viewModel.added(tile)
                scope.launch { snackbar.showSnackbar("${resources.getString(tile.label)} is already in the shade") }
            }
            // The owner said no: nothing to say. Anything else is Android's refusal.
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
            else -> scope.launch { snackbar.showSnackbar("Android didn't add it. The shade's edit button lists it under Cortex.") }
        }
    }
    // The Calendar tile is worth nothing without the calendar: asked first, and added whatever the answer (its tap asks again).
    val calendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { add(ShadeTile.CALENDAR) }

    SettingsPageScaffold(page = SettingsPage.TILES, onBack = onBack, snackbarHostState = snackbar) {
        SettingsGroup {
            // Seen on Android 17: its question preselects the small format, and no app can choose for the owner.
            row {
                SettingsNote(
                    "When Android asks for a size, take the large format: the small one is an icon alone, without what the tile says. " +
                        "To change it later, tap the shade's pencil, the tile, then the handle on its edge."
                )
            }
            ShadeTile.entries.filter { it.usable() }.forEach { tile ->
                row {
                    val name = stringResource(tile.label)
                    SettingsRow(
                        title = name,
                        description = tile.does,
                        icon = ImageVector.vectorResource(tile.icon),
                        anchor = tile.key,
                        trailing = {
                            if (tile.key in inShade) {
                                Text("Added", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            } else {
                                FilledTonalButton(
                                    onClick = {
                                        if (tile == ShadeTile.CALENDAR && !viewModel.calendarAllowed()) {
                                            calendar.launch(Manifest.permission.READ_CALENDAR)
                                        } else {
                                            add(tile)
                                        }
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    // Ten buttons with one word: TalkBack says which tile.
                                    modifier = Modifier.semantics { contentDescription = "Add $name" }
                                ) { Text("Add") }
                            }
                        }
                    )
                }
            }
        }
    }
}

/** Asks Android to put [tile] in the shade: it shows its own question, and [answered] gets its result. */
private fun askToAdd(context: Context, tile: ShadeTile, answered: (Int) -> Unit) {
    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
        tile.component(context),
        context.getString(tile.label),
        TileIcon.createWithResource(context, tile.icon),
        ContextCompat.getMainExecutor(context)
    ) { answered(it) }
}
