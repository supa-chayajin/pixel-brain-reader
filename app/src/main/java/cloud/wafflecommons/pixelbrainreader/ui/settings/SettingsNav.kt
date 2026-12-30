package cloud.wafflecommons.pixelbrainreader.ui.settings

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import cloud.wafflecommons.pixelbrainreader.ui.modes.CustodyScreen
import cloud.wafflecommons.pixelbrainreader.ui.modes.LeaveDatesScreen
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModesNamesScreen
import cloud.wafflecommons.pixelbrainreader.ui.modes.PersonalProjectsScreen
import cloud.wafflecommons.pixelbrainreader.ui.modes.ScheduleScreen
import cloud.wafflecommons.pixelbrainreader.ui.modes.WorkFoldersScreen
import cloud.wafflecommons.pixelbrainreader.ui.tiles.TilesSettingsScreen

/** The Settings pages added in 13.4 (S-c to S-i), one group per concern. */
fun NavGraphBuilder.settingsPageDestinations(navController: NavHostController) {
    val back: () -> Unit = { navController.popBackStack() }
    // 15.0's EC, Your day
    composable(SettingsRoutes.PLACES) { PlacesSettingsScreen(onBack = back) }
    // 15.1's QT, Your day
    composable(SettingsRoutes.TILES) { TilesSettingsScreen(onBack = back) }

    // S-c, Modes
    composable(SettingsRoutes.MODES_NAMES) { ModesNamesScreen(onBack = back) }
    composable(SettingsRoutes.MODES_WORK) { WorkFoldersScreen(onBack = back) }
    composable(SettingsRoutes.MODES_PROJECTS) { PersonalProjectsScreen(onBack = back) }
    composable(SettingsRoutes.MODES_SCHEDULE) { ScheduleScreen(onBack = back) }
    composable(SettingsRoutes.MODES_CUSTODY) { CustodyScreen(onBack = back) }
    composable(SettingsRoutes.MODES_DATES) { LeaveDatesScreen(onBack = back) }

    // S-g, Games
    composable(SettingsRoutes.GAMES) { GamesSettingsScreen(onBack = back, onOpen = { navController.navigate(it) }) }

    // S-h, Privacy & safety
    composable(SettingsRoutes.PRIVATE_JOURNAL) { PrivateJournalSettingsScreen(onBack = back) }
    composable(SettingsRoutes.PERMISSIONS) { PermissionsScreen(onBack = back) }

    // S-i, Vault & device
    composable(SettingsRoutes.REPAIR) { RepairScreen(onBack = back) }
    composable(SettingsRoutes.CHANGED_FILES) {
        ChangedFilesScreen(onBack = back, onOpenGuard = { navController.navigate(SettingsRoutes.CONFIDENTIALITY) })
    }
    composable(SettingsRoutes.DEVICE) { DeviceScreen(onBack = back) }
}
