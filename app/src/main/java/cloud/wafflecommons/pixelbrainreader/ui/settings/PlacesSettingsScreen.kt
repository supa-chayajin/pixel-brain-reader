package cloud.wafflecommons.pixelbrainreader.ui.settings

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.ui.components.PhoneOnlyPage

/** What the switch and the Allow button ask: Android grants the precise location only asked with the approximate one. */
private val LOCATION = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/**
 * Settings › Your day › Places (15.0's EC, the owner's R38–R43): whether writing on Daily records
 * the day's places, the location grant, the home spot ("Home is here", kept encrypted on this
 * phone), and in plain words where nothing is recorded. Writes this phone's settings only; another
 * device never asks where it is.
 */
@Composable
fun PlacesSettingsScreen(onBack: () -> Unit, viewModel: PlacesSettingsViewModel = hiltViewModel()) {
    if (VaultWriteGate.readOnly) {
        PhoneOnlyPage(
            title = SettingsPage.PLACES.title,
            icon = SettingsPage.PLACES.icon,
            line = "The day's places are recorded on your phone only: this ${VaultWriteGate.roleName} never asks where it is.",
            onBack = onBack
        )
        return
    }
    val placesOn by viewModel.placesOn.collectAsStateWithLifecycle()
    val grant by viewModel.grant.collectAsStateWithLifecycle()
    val homeReach by viewModel.homeReach.collectAsStateWithLifecycle()
    val finding by viewModel.finding.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { viewModel.refresh() } }
    LaunchedEffect(message) {
        val shown = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(shown)
        viewModel.messageShown()
    }

    // Refused twice, the system stops asking: the button then opens the app's own page (PlaceAsking). The
    // precise location asked over the approximate one is refused on its own, and stops being asked the same way.
    var systemStopsAsking by rememberSaveable { mutableStateOf(false) }
    // Each permission's rationale as the last request found it, and whether the answer before changed nothing.
    var fineRationaleBefore by rememberSaveable { mutableStateOf(false) }
    var coarseRationaleBefore by rememberSaveable { mutableStateOf(false) }
    var unchangedBefore by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer ->
        viewModel.onPermissionAnswer()
        // Nothing answered (the dialog interrupted): nothing learned.
        if (answer.isEmpty()) return@rememberLauncherForActivityResult
        val activity = context.findActivity() ?: return@rememberLauncherForActivityResult
        val needed = when (viewModel.grant.value) {
            PlaceGrant.NONE -> LOCATION
            PlaceGrant.APPROXIMATE -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            PlaceGrant.PRECISE -> emptyList()
        }
        val before = needed.any { if (it == Manifest.permission.ACCESS_FINE_LOCATION) fineRationaleBefore else coarseRationaleBefore }
        val now = needed.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        systemStopsAsking = PlaceAsking.stopsAsking(needed.isNotEmpty(), before, now, unchangedBefore)
        unchangedBefore = PlaceAsking.unchanged(needed.isNotEmpty(), before, now)
    }
    val ask: () -> Unit = {
        if (systemStopsAsking) {
            openAppDetails(context)
        } else {
            context.findActivity()?.let { activity ->
                fineRationaleBefore = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION)
                coarseRationaleBefore = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            launcher.launch(LOCATION.toTypedArray())
        }
    }

    SettingsPageScaffold(page = SettingsPage.PLACES, onBack = onBack, appearance = appearance, snackbarHostState = snackbarHostState) {
        SettingsGroup {
            row {
                SettingsSwitchRow(
                    title = "Record the day's places",
                    checked = placesOn,
                    onCheckedChange = { on -> if (on && grant == PlaceGrant.NONE) ask() else viewModel.setPlaces(on) },
                    description = "When you write on Daily, the city where you are joins the day's note, at most every 15 minutes",
                    icon = Icons.Rounded.Place,
                    anchor = SettingsAnchors.PLACES
                )
            }
            row {
                SettingsRow(
                    title = "Location",
                    description = when (grant) {
                        PlaceGrant.PRECISE -> "Precise: the city and its neighbourhood"
                        PlaceGrant.APPROXIMATE -> "Approximate: the city only. Allow precise location for the neighbourhood."
                        PlaceGrant.NONE -> "Not allowed: nothing is recorded"
                    },
                    icon = Icons.Rounded.MyLocation,
                    anchor = SettingsAnchors.PLACES_LOCATION,
                    below = if (grant == PlaceGrant.PRECISE) {
                        null
                    } else {
                        {
                            FilledTonalButton(onClick = ask, shapes = ButtonDefaults.shapes()) {
                                Text(if (systemStopsAsking) "Open settings" else "Allow")
                            }
                        }
                    }
                )
            }
        }
        SettingsPageSection("Home") {
            row {
                SettingsRow(
                    title = "Home",
                    description = homeReach?.let {
                        "Set: nothing is recorded within about ${PlacesSettingsViewModel.reachText(it)} of it. " +
                            "Kept on this phone, encrypted, never in the vault."
                    } ?: "Not set: nothing is recorded until it is. Set it while you're at home.",
                    icon = Icons.Rounded.Home,
                    anchor = SettingsAnchors.PLACES_HOME,
                    below = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = viewModel::setHomeHere,
                                enabled = grant != PlaceGrant.NONE && !finding,
                                shapes = ButtonDefaults.shapes()
                            ) {
                                Text(if (finding) "Finding where you are…" else "Home is here")
                            }
                            if (homeReach != null) {
                                TextButton(onClick = viewModel::forgetHome, shapes = ButtonDefaults.shapes()) { Text("Forget home") }
                            }
                        }
                    }
                )
            }
        }
        SettingsPageSection("Never recorded") {
            row {
                SettingsNote(
                    "In ${appearance.label(ContextMode.WORK)} mode, on a day a child is home (Shared custody), " +
                        "near home, more than once every 15 minutes, or on another device."
                )
            }
            row {
                SettingsNote(
                    "A place is a city and, with precise location, its neighbourhood: never a street, a number " +
                        "or the location itself. The names stay in the vault's history for good."
                )
            }
            row {
                SettingsNote(
                    "Android's Geocoder names the place: it sends the location to Google each time, " +
                        "outside the privacy ledger's sight."
                )
            }
        }
    }
}

/** The app's own page in the system's settings, where a location the system stopped asking for is allowed. */
private fun openAppDetails(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    } catch (_: ActivityNotFoundException) {
        // No system page for it: the button stays.
    }
}

/** The hosting Activity: the system asks whether to explain a refusal there. */
private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
