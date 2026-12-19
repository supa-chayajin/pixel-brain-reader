@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.remote.PendingFile
import cloud.wafflecommons.pixelbrainreader.data.sync.ChangedFileDiff
import cloud.wafflecommons.pixelbrainreader.data.sync.ChangedFiles
import cloud.wafflecommons.pixelbrainreader.data.sync.PushNowOutcome
import cloud.wafflecommons.pixelbrainreader.data.vault.NoteLocation
import cloud.wafflecommons.pixelbrainreader.ui.components.NoteDiffList
import cloud.wafflecommons.pixelbrainreader.ui.components.ReadOnlyNotice
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Settings › Vault & device › Changed files (13.6, WM4): each file this phone saved that GitHub
 * doesn't hold yet, newest first, with when it was saved; a tap opens its diff (an encrypted note
 * only says it changed; work outside Work mode, and what screen-share safe hides, show their path
 * only). Push now commits and pushes, never pulls: a refused push says to sync first, a change the
 * confidentiality guard holds points to its page. A read-only device sees the list without Push now,
 * and its lines never name it ([changedFilesSummaryLine], [changedFilesEmptyLine]).
 */
@Composable
fun ChangedFilesScreen(
    onBack: () -> Unit,
    onOpenGuard: () -> Unit,
    viewModel: ChangedFilesViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val visibility by viewModel.visibility.collectAsStateWithLifecycle()
    // Back from another tab, from Daily's sync or from the background: the list is read again.
    LifecycleResumeEffect(viewModel) {
        viewModel.onShown()
        onPauseOrDispose { }
    }
    val readOnly = VaultWriteGate.readOnlyDevice // a second device pushes its own (15.0's SD3)
    val files = state.files

    SettingsLazyPageScaffold(page = SettingsPage.CHANGED_FILES, onBack = onBack) {
        if (readOnly) item(key = "read-only") { ReadOnlyNotice(Modifier.padding(bottom = 12.dp)) }
        item(key = "summary") {
            SettingsRow(
                // A copy that couldn't be read says so, and keeps Push now: its commit and push don't need the list.
                title = if (state.unreadable) "Couldn't read the changes" else waitingTitle(files?.size),
                description = changedFilesSummaryLine(readOnly),
                icon = Icons.Rounded.CloudUpload,
                shape = segmentShape(0, 1),
                below = if (readOnly || (files.isNullOrEmpty() && !state.unreadable)) {
                    null
                } else {
                    {
                        Button(onClick = viewModel::pushNow, enabled = !state.pushing, shapes = ButtonDefaults.shapes()) {
                            if (state.pushing) {
                                LoadingIndicator(modifier = Modifier.size(20.dp))
                            } else {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                            }
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(if (state.pushing) "Pushing…" else "Push now")
                        }
                    }
                }
            )
        }
        state.outcome?.let { outcome ->
            item(key = "outcome") {
                SettingsRow(
                    title = outcomeTitle(outcome),
                    description = outcomeLine(outcome),
                    icon = Icons.Rounded.CloudUpload,
                    iconKey = outcome.name,
                    shape = segmentShape(0, 1),
                    modifier = Modifier.padding(top = 12.dp),
                    below = {
                        Row {
                            if (outcome == PushNowOutcome.HELD || outcome == PushNowOutcome.WAITING_FOR_LIST) {
                                TextButton(onClick = onOpenGuard, shapes = ButtonDefaults.shapes()) { Text("Open the confidentiality guard") }
                            }
                            TextButton(onClick = viewModel::dismissOutcome, shapes = ButtonDefaults.shapes()) { Text("OK") }
                        }
                    }
                )
            }
        }
        item(key = "files-head") { SettingsSubhead("Files", Modifier.padding(top = 14.dp, bottom = 6.dp)) }
        when {
            files == null -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            }
            state.unreadable -> item(key = "unreadable") {
                SettingsNote((if (VaultWriteGate.secondDevice) "This device" else "This phone") + "'s copy of the vault couldn't be read.", shape = segmentShape(0, 1))
            }
            files.isEmpty() -> item(key = "empty") {
                SettingsNote(changedFilesEmptyLine(readOnly), shape = segmentShape(0, 1))
            }
            else -> itemsIndexed(files, key = { _, file -> file.path }) { index, file ->
                FileRow(file = file, visibility = visibility, index = index, count = files.size, onOpen = { viewModel.open(file) })
            }
        }
    }

    state.open?.let { file ->
        DiffSheet(file = file, diff = state.diff, visibility = visibility, onDismiss = viewModel::close)
    }
}

/**
 * The summary's line. A read-only device never changes the vault and has no Push now, so its line
 * says what it does instead: each sync brings GitHub's changes in.
 */
internal fun changedFilesSummaryLine(readOnly: Boolean): String =
    if (readOnly) "A read-only device never changes the vault: nothing waits here, and each sync brings GitHub's changes in."
    else "Saved on ${VaultWriteGate.thisDevice}, not on GitHub yet. Push now sends them and never brings GitHub's changes in."

/** The empty list's line; a read-only device saved nothing, so it never says it did. */
internal fun changedFilesEmptyLine(readOnly: Boolean): String =
    if (readOnly) "Nothing waiting: this device holds nothing GitHub doesn't have."
    else "Nothing waiting: GitHub has everything ${VaultWriteGate.thisDevice} saved."

private fun waitingTitle(count: Int?): String = when (count) {
    null -> "Reading the changes…"
    0 -> "Nothing waiting"
    1 -> "1 file waiting for GitHub"
    else -> "$count files waiting for GitHub"
}

private fun outcomeTitle(outcome: PushNowOutcome): String = when (outcome) {
    PushNowOutcome.PUSHED -> "Pushed"
    PushNowOutcome.HELD -> "Held by the confidentiality guard"
    PushNowOutcome.WAITING_FOR_LIST -> "Waiting for your phone's list"
    PushNowOutcome.OUTSIDE_PLACES -> "A change touches your phone's files"
    PushNowOutcome.REJECTED -> "GitHub has newer changes"
    PushNowOutcome.READ_ONLY -> "Read-only device"
    PushNowOutcome.FAILED -> "Not pushed"
}

private fun outcomeLine(outcome: PushNowOutcome): String = when (outcome) {
    PushNowOutcome.PUSHED -> "GitHub has everything ${VaultWriteGate.thisDevice} saved."
    PushNowOutcome.HELD -> "A change holds a protected name or a secret: it stays on ${VaultWriteGate.thisDevice} until you review it."
    PushNowOutcome.WAITING_FOR_LIST ->
        "Your changes stay on this device until it reads your phone's confidentiality list: your phone shows it as a code in Settings › Confidentiality guard."
    PushNowOutcome.OUTSIDE_PLACES -> "Only your phone writes that place: your changes stay on this device."
    PushNowOutcome.REJECTED -> "Sync first (pull to refresh on Daily), then push what's left."
    PushNowOutcome.READ_ONLY -> "A read-only device pushes nothing."
    PushNowOutcome.FAILED -> "Check the network, then try again."
}

/** A file waiting: its name, where it lives and when it was saved; a tap opens its diff. */
@Composable
private fun FileRow(file: PendingFile, visibility: Visibility, index: Int, count: Int, onOpen: () -> Unit) {
    val shown = ChangedFiles.shown(file.path, visibility)
    val where = NoteLocation.label(NoteLocation.folderOf(file.path))
    val what = when (file.kind) {
        PendingFile.Kind.ADDED -> "New"
        PendingFile.Kind.MODIFIED -> "Changed"
        PendingFile.Kind.DELETED -> "Deleted"
    }
    val saved = file.savedAt?.let { savedLabel(it) }
    SettingsRow(
        title = file.path.substringAfterLast('/'),
        description = listOfNotNull(what, where, saved).joinToString(" · "),
        icon = when (file.kind) {
            PendingFile.Kind.ADDED -> Icons.Rounded.Add
            PendingFile.Kind.MODIFIED -> Icons.Rounded.Edit
            PendingFile.Kind.DELETED -> Icons.Rounded.Delete
        },
        iconKey = file.kind.name,
        shape = segmentShape(index, count),
        onClick = onOpen,
        trailing = if (shown == ChangedFiles.Shown.ENCRYPTED) {
            { Icon(Icons.Rounded.Lock, contentDescription = "Encrypted", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            null
        }
    )
}

/** "Saved today at 14:32", or "Saved Nov 28 at 14:32". */
private fun savedLabel(millis: Long): String {
    val at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val time = at.format(DateTimeFormatter.ofPattern("HH:mm"))
    return if (at.toLocalDate() == LocalDate.now()) {
        "Saved today at $time"
    } else {
        "Saved ${at.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))} at $time"
    }
}

/** A file's diff against GitHub's side, read when the row opens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiffSheet(file: PendingFile, diff: ChangedFileDiff?, visibility: Visibility, onDismiss: () -> Unit) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(file.path.substringAfterLast('/'), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                file.path,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.MiddleEllipsis
            )
            Spacer(Modifier.height(12.dp))
            // The mode can change while the sheet is open: a work file's text then gives way to its path.
            when (val current = ChangedFiles.showing(diff, file.path, visibility)) {
                null -> LoadingIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                is ChangedFileDiff.Text ->
                    if (current.diff.rows.isEmpty()) {
                        SheetLine("Its text is the same as on GitHub.")
                    } else {
                        NoteDiffList(rows = current.diff.rows, words = current.diff.words, modifier = Modifier.weight(1f))
                    }
                ChangedFileDiff.Encrypted -> SheetLine("An encrypted note: it changed, and its content stays locked.")
                ChangedFileDiff.PathOnly -> SheetLine(
                    if (visibility.screenShareSafe) {
                        "Hidden while the screen is shared: its path only."
                    } else {
                        "Work content, shown in ${visibility.workLabel} mode only: its path here."
                    }
                )
                ChangedFileDiff.Binary -> SheetLine("Not a text file: nothing to compare.")
                ChangedFileDiff.Unavailable -> SheetLine("Too large to compare on the phone, or unreadable.")
            }
        }
    }
}

@Composable
private fun SheetLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
