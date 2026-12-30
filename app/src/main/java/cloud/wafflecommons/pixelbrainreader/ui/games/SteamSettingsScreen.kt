@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package cloud.wafflecommons.pixelbrainreader.ui.games

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cloud.wafflecommons.pixelbrainreader.data.games.steam.SteamClient
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.SectionCard
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPage
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPageScaffold
import cloud.wafflecommons.pixelbrainreader.ui.utils.notForPasswordManagers
import cloud.wafflecommons.pixelbrainreader.ui.utils.rememberSay

/**
 * Steam (15.1, ST): Connect with the owner's own key and their profile's address, the last sync, Sync now and
 * Disconnect, on the Xbox page's frame. The key is typed as a password and cleared from the clipboard at
 * Connect. Disconnected, its games leave the library, and the dialog says which first (PL). On a read-only
 * device the page only says so.
 */
@Composable
fun SteamSettingsScreen(onBack: () -> Unit, viewModel: SteamSettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var confirmLeave by remember { mutableStateOf(false) }
    val say = rememberSay()
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refresh() } }

    SettingsPageScaffold(page = SettingsPage.STEAM, onBack = onBack) {
        if (state.readOnly) ReadOnlyNotice()
        if (state.busy) LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }

        if (state.connected) {
            val status = state.status
            SectionCard(
                title = "Connected",
                icon = SettingsPage.STEAM.icon,
                subtitle = listOf(
                    // While a sync runs (the first one included), not the time of the one before.
                    when {
                        state.busy -> "Syncing…"
                        status == null -> "no sync yet"
                        status.ok -> "Last sync ${syncedLabel(status.atMillis, state.today)}"
                        else -> "Paused: ${status.message}"
                    },
                    "syncs at 23:40 and 06:00"
                ).joinToString(" · ")
            ) {
                if (!state.readOnly) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::syncNow, shapes = ButtonDefaults.shapes(), enabled = !state.busy) { Text("Sync now") }
                        OutlinedButton(onClick = { confirmLeave = true }, shapes = ButtonDefaults.shapes(), enabled = !state.busy) {
                            Text("Disconnect")
                        }
                    }
                }
            }
        }

        if (!state.readOnly && (!state.connected || state.status?.needsOwner == true)) {
            SectionCard(
                title = if (state.connected) "Connect again" else "Connect",
                icon = SettingsPage.STEAM.icon,
                subtitle = "1. On the key page, signed in to Steam, name any domain and copy your key. 2. Open your profile and " +
                    "copy its address. 3. Paste both here. The app only reads your games with them, keeps them encrypted on this " +
                    "phone, and clears the key from the clipboard after Connect."
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { open(context, SteamClient.KEY_PAGE) }, shapes = ButtonDefaults.shapes()) { Text("Key page") }
                    OutlinedButton(onClick = { open(context, SteamClient.PROFILE_PAGE) }, shapes = ButtonDefaults.shapes()) { Text("My Steam profile") }
                }
                OutlinedTextField(
                    value = viewModel.key,
                    onValueChange = { viewModel.key = it },
                    label = { Text("Steam key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().notForPasswordManagers()
                )
                OutlinedTextField(
                    value = viewModel.profile,
                    onValueChange = { viewModel.profile = it },
                    label = { Text("Profile address") },
                    placeholder = { Text("steamcommunity.com/id/yourname") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().notForPasswordManagers()
                )
                Button(
                    onClick = {
                        // Both fields: a key pasted into the wrong one is cleared too.
                        val typed = arrayOf(viewModel.key, viewModel.profile)
                        viewModel.connect()
                        clearClip(context) { clip -> clipHoldsSteamKey(clip, *typed) }
                    },
                    shapes = ButtonDefaults.shapes(),
                    enabled = !state.busy && viewModel.key.isNotBlank() && viewModel.profile.isNotBlank()
                ) { Text("Connect") }
            }
        }
        if (!state.readOnly && !state.connected) {
            PlatformLeftBehind("Steam", state.games, enabled = !state.busy, onRemove = { confirmLeave = true })
        }
    }

    if (confirmLeave) {
        val disconnects = state.connected
        PlatformLeaveDialog(
            platform = "Steam",
            games = state.games,
            disconnects = disconnects,
            onConfirm = {
                confirmLeave = false
                if (disconnects) viewModel.disconnect(say) else viewModel.removeGames(say)
            },
            onDismiss = { confirmLeave = false },
            access = "key"
        )
    }
}

/** One of Steam's pages, in the browser; nothing without one. */
private fun open(context: Context, page: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
