@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.guard

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import cloud.wafflecommons.pixelbrainreader.ui.components.switchThumb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.guard.FindingKind
import cloud.wafflecommons.pixelbrainreader.data.guard.GuardFinding
import cloud.wafflecommons.pixelbrainreader.data.guard.SecondDeviceHold
import cloud.wafflecommons.pixelbrainreader.ui.components.CortexIconButton
import cloud.wafflecommons.pixelbrainreader.ui.components.SectionCard
import cloud.wafflecommons.pixelbrainreader.ui.components.TextPromptDialog
import cloud.wafflecommons.pixelbrainreader.ui.settings.LocalSegmentPosition
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsGroup
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsNote
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPage
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsPageScaffold
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsRow
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsRowPadding
import cloud.wafflecommons.pixelbrainreader.ui.utils.notForPasswordManagers
import cloud.wafflecommons.pixelbrainreader.ui.utils.rememberSay
import com.google.zxing.common.BitMatrix
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The confidentiality guard: what is held back from the git remote and why, the protected names,
 * secret detection and the exceptions the user allowed.
 */
@Composable
fun ConfidentialityScreen(
    onBack: () -> Unit,
    onOpenNote: (String) -> Unit,
    viewModel: ConfidentialityViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val held by viewModel.held.collectAsStateWithLifecycle()
    val checking by viewModel.checking.collectAsStateWithLifecycle()
    val lastCheck by viewModel.lastCheckMillis.collectAsStateWithLifecycle()
    val secondDeviceHold by viewModel.secondDeviceHold.collectAsStateWithLifecycle()
    val settingsWereReset by viewModel.settingsWereReset.collectAsStateWithLifecycle()
    val phoneListAt by viewModel.phoneListAt.collectAsStateWithLifecycle()
    val code by viewModel.code.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> viewModel.readPhoto(taken) }
    // This device's word for itself in the page's lines (15.0's SD4).
    val here = VaultWriteGate.thisDevice

    val snackbarHostState = remember { SnackbarHostState() }
    val say = rememberSay()
    LaunchedEffect(Unit) { viewModel.messages.collect { snackbarHostState.showSnackbar(it) } }

    var addingTerm by remember { mutableStateOf(false) }
    var movingPath by remember { mutableStateOf<String?>(null) }

    // 13.4 (S-k): the Settings frame, "Confidentiality guard" under Privacy & safety.
    SettingsPageScaffold(page = SettingsPage.CONFIDENTIALITY, onBack = onBack, snackbarHostState = snackbarHostState) {
        if (settingsWereReset) {
            SectionCard(
                title = "Settings were reset",
                icon = Icons.Rounded.Warning,
                tint = MaterialTheme.colorScheme.error,
                subtitle = "The guard's settings could not be read on $here and started again empty. Add your protected names again."
            )
        }

        StatusCard(held = held, secondDeviceHold = secondDeviceHold, checking = checking, lastCheck = lastCheck, onCheck = viewModel::check)

        held.groupBy { it.path }.forEach { (path, findings) ->
            HeldNote(
                path = path,
                findings = findings,
                onOpen = { onOpenNote(path) },
                // The private vault is the phone's: a second device never writes there (#18).
                canMoveToPrivate = !VaultWriteGate.secondDevice,
                onMoveToPrivate = { movingPath = path },
                onAllow = viewModel::allow
            )
        }

        // 13.4: segmented like the rest of Settings: what the names are and the + first, then each name its own row.
        SettingsGroup {
            row {
                SettingsRow(
                    title = "Protected names",
                    description = "Clients, employers, people: names that must never reach your git remote. Matched as whole " +
                        "words, ignoring case and accents, in note text and file names. Stored only on $here, encrypted.",
                    icon = Icons.Rounded.Badge,
                    trailing = {
                        CortexIconButton(onClick = { addingTerm = true }) {
                            Icon(Icons.Filled.Add, contentDescription = "Add a protected name")
                        }
                    }
                )
            }
            if (settings.terms.isEmpty()) row { SettingsNote("No protected names yet.") }
            settings.terms.forEach { term ->
                row {
                    SettingsRow(
                        title = term,
                        trailing = {
                            TextButton(onClick = { viewModel.removeTerm(term) }, shapes = ButtonDefaults.shapes()) { Text("Remove") }
                        }
                    )
                }
            }
        }

        SectionCard(
            title = "Secret detection",
            icon = Icons.Rounded.Key,
            subtitle = "Access tokens and API keys (GitHub, GitLab, AWS, Google, Slack, Stripe, AI providers…), private keys, " +
                "JSON Web Tokens, passwords in URLs, and password or token values that look generated.",
            trailing = { Switch(checked = settings.detectSecrets, thumbContent = switchThumb(settings.detectSecrets), onCheckedChange = viewModel::setDetectSecrets) }
        )

        SectionCard(
            title = "Allowed",
            icon = Icons.AutoMirrored.Rounded.PlaylistAddCheck,
            subtitle = when (val count = settings.allowed.size) {
                0 -> "Nothing allowed yet. Allowing a finding lets it through in its note or its folder."
                1 -> "1 finding allowed."
                else -> "$count findings allowed."
            }
        ) {
            if (settings.allowed.isNotEmpty()) {
                TextButton(onClick = viewModel::clearAllowed, shapes = ButtonDefaults.shapes()) { Text("Clear all") }
            }
            Text(
                "The guard stops what a change adds. Earlier versions of a note stay in the git history.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 15.0's SD4: the phone shows its list as a code, a second device photographs it.
        if (VaultWriteGate.secondDevice) {
            SectionCard(
                title = "Your phone's list",
                icon = Icons.Rounded.QrCodeScanner,
                subtitle = phoneListLine(phoneListAt)
            ) {
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            try {
                                takePhoto.launch(viewModel.photoTarget())
                            } catch (_: ActivityNotFoundException) {
                                viewModel.noCamera()
                            }
                        }
                    },
                    shapes = ButtonDefaults.shapes()
                ) { Text(if (phoneListAt == null) "Photograph your phone's code" else "Read it again") }
            }
        } else if (!VaultWriteGate.readOnly) {
            SectionCard(
                title = "A second device",
                icon = Icons.Rounded.QrCode2,
                subtitle = "A second device holds its commits to this list: show it this code once, and again after you change the list here."
            ) {
                FilledTonalButton(onClick = viewModel::showCode, shapes = ButtonDefaults.shapes()) { Text("Show the code") }
            }
        }
    }

    code?.let { shown -> GuardCodeDialog(shown, onDismiss = viewModel::hideCode) }

    if (addingTerm) {
        TextPromptDialog(
            title = "Protected name",
            label = "Name, client or project",
            confirmLabel = "Add",
            onConfirm = { term ->
                if (viewModel.addTerm(term)) addingTerm = false
            },
            onDismiss = { addingTerm = false }
        )
    }

    movingPath?.let { path ->
        MoveToPrivateDialog(
            path = path,
            onConfirm = { title, password ->
                viewModel.moveToPrivate(path, title, password, say)
                movingPath = null
            },
            onDismiss = { movingPath = null }
        )
    }
}

@Composable
private fun StatusCard(
    held: List<GuardFinding>,
    secondDeviceHold: SecondDeviceHold?,
    checking: Boolean,
    lastCheck: Long?,
    onCheck: () -> Unit
) {
    val notes = held.map { it.path }.distinct().size
    // A second device's own hold comes first (15.0's SD8): its last commit stopped before any review.
    val clear = held.isEmpty() && secondDeviceHold == null
    SectionCard(
        title = when {
            secondDeviceHold == SecondDeviceHold.WAITING_FOR_LIST -> "Waiting for your phone's list"
            secondDeviceHold == SecondDeviceHold.OUTSIDE_PLACES -> "A change touches your phone's files"
            held.isEmpty() -> "Nothing held"
            else -> "Sync held"
        },
        icon = if (clear) Icons.Rounded.VerifiedUser else Icons.Rounded.GppMaybe,
        tint = if (clear) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        subtitle = when {
            secondDeviceHold == SecondDeviceHold.WAITING_FOR_LIST ->
                "Your changes stay on this device until it reads your phone's list: photograph its code below."
            secondDeviceHold == SecondDeviceHold.OUTSIDE_PLACES ->
                "Only your phone writes that place: your changes stay on this device. Changed files lists them."
            held.isEmpty() ->
                "Pending changes are checked before every commit. " + (lastCheck?.let { "Last check at ${it.clockTime()}." } ?: "")
            else -> heldLine(held.size, notes, VaultWriteGate.secondDevice)
        },
        trailing = {
            if (checking) {
                LoadingIndicator(modifier = Modifier.size(24.dp))
            } else {
                TextButton(onClick = onCheck, shapes = ButtonDefaults.shapes()) { Text("Check again") }
            }
        }
    )
}

/**
 * A held note (13.4: segmented like the rest of Settings): its path and actions, then each finding
 * its own segment, all in the error container.
 */
@Composable
private fun HeldNote(
    path: String,
    findings: List<GuardFinding>,
    onOpen: () -> Unit,
    canMoveToPrivate: Boolean,
    onMoveToPrivate: () -> Unit,
    onAllow: (GuardFinding, Boolean) -> Unit
) {
    // The red's own text colour: the default one was hard to read on it.
    val buttonColors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)
    val buttonBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.6f))
    SettingsGroup {
        row {
            HeldSegment {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        path,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (path.endsWith(".md")) {
                            OutlinedButton(onClick = onOpen, shapes = ButtonDefaults.shapes(), colors = buttonColors, border = buttonBorder) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open")
                            }
                            if (canMoveToPrivate && !path.startsWith("99_Private/")) {
                                OutlinedButton(onClick = onMoveToPrivate, shapes = ButtonDefaults.shapes(), colors = buttonColors, border = buttonBorder) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Move to private")
                                }
                            }
                        }
                    }
                }
            }
        }
        findings.forEach { finding ->
            row { HeldSegment { FindingRow(finding = finding, onAllow = { wholeFolder -> onAllow(finding, wholeFolder) }) } }
        }
    }
}

/** A segment of a held note's group: its place's shape, the error container, the kit's inner margin. */
@Composable
private fun HeldSegment(content: @Composable () -> Unit) {
    Surface(
        shape = LocalSegmentPosition.current.shape,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.padding(SettingsRowPadding)) { content() }
    }
}

@Composable
private fun FindingRow(finding: GuardFinding, onAllow: (Boolean) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val folder = ConfidentialityViewModel.folderOf(finding.path)
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
        Icon(
            if (finding.kind == FindingKind.SECRET) Icons.Rounded.Key else Icons.Rounded.Badge,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(top = 2.dp).size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                finding.label + if (finding.line == 0) " · file name" else " · line ${finding.line}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                finding.excerpt,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
        Box {
            TextButton(onClick = { menuOpen = true }, shapes = ButtonDefaults.shapes()) { Text("Allow") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("In this note") },
                    onClick = { menuOpen = false; onAllow(false) }
                )
                if (folder != null) {
                    DropdownMenuItem(
                        text = { Text("Everywhere in $folder/") },
                        onClick = { menuOpen = false; onAllow(true) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MoveToPrivateDialog(path: String, onConfirm: (String, CharArray) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(path.substringAfterLast('/').removeSuffix(".md")) }
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
        title = { Text("Move to the private vault") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "The note is encrypted with your private vault password, then its clear copy is deleted. " +
                        "Earlier versions stay in the git history.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    // Beside a password, it would be offered as the name that goes with it.
                    modifier = Modifier.fillMaxWidth().notForPasswordManagers()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Private vault password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().notForPasswordManagers()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && password.isNotEmpty(), shapes = ButtonDefaults.shapes(),
                onClick = { onConfirm(title, password.toCharArray()) }
            ) { Text("Move") }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

/** What the second device's row says of its phone's list. */
internal fun phoneListLine(readAt: Long?): String =
    if (readAt == null) {
        "Not read yet: this device's changes wait, held, until it is. On your phone: Settings › Confidentiality guard › Show the code."
    } else {
        "Read on ${Instant.ofEpochMilli(readAt).atZone(ZoneId.systemDefault()).format(READ_DATE)}. " +
            "Read it again after you change the list on your phone: a name you removed there leaves this device too."
    }

/** What the page says once the phone's code is read (15.1's GL): its [names], and those [gone] from the phone since the last read. */
internal fun phoneListRead(names: Int, gone: Int): String {
    val read = if (names == 1) "1 protected name" else "$names protected names"
    val left = when (gone) {
        0 -> ""
        1 -> " 1 name you removed on your phone is gone from this device too."
        else -> " $gone names you removed on your phone are gone from this device too."
    }
    return "Your phone's list is read: $read.$left Your changes will sync."
}

/** What is held, and what lets it go: a second device has no private vault to move a note to (15.0's SD8). */
internal fun heldLine(items: Int, notes: Int, secondDevice: Boolean): String {
    val what = if (items == 1) "1 item" else "$items items"
    val where = if (notes == 1) "1 note" else "$notes notes"
    val ways = if (secondDevice) "edited or allowed" else "edited, moved to the private vault, or allowed"
    return "$what in $where. Nothing reaches your git remote until each one is $ways."
}

private val READ_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", java.util.Locale.ENGLISH)

@Composable
private fun GuardCodeDialog(shown: GuardCodeShown, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.fillMaxWidth(0.92f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        confirmButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Done") } },
        icon = { Icon(Icons.Rounded.QrCode2, contentDescription = null) },
        title = { Text("Your list, as a code") },
        text = {
            when (shown) {
                is GuardCodeShown.Ready -> Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val image = remember(shown.matrix) { shown.matrix.toImageBitmap() }
                    // A code reads only dark on light: white and black whatever the theme. It takes the height
                    // the words leave: as wide as the dialog, it covered them on a square window (the Fold open).
                    Image(
                        bitmap = image,
                        contentDescription = "Your confidentiality list as a QR code",
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.weight(1f, fill = false).aspectRatio(1f).background(Color.White)
                    )
                    Text(
                        "On your second device: Settings › Confidentiality guard › Photograph your phone's code. " +
                            if (shown.names == 1) "It carries 1 protected name and your allowed findings." else "It carries ${shown.names} protected names and your allowed findings.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                GuardCodeShown.TooLong -> Text(
                    "Your list is too long for one code. Remove the names you no longer need, or clear the allowed findings, then show it again."
                )
            }
        }
    )
}

/** One pixel a module: FilterQuality.None scales it up with sharp edges. */
private fun BitMatrix.toImageBitmap(): ImageBitmap {
    val pixels = IntArray(width * height) { i -> if (get(i % width, i / width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun Long.clockTime(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(CLOCK)
