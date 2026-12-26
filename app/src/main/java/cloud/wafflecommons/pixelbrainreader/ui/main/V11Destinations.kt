package cloud.wafflecommons.pixelbrainreader.ui.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.ui.components.PhoneOnlyPage
import cloud.wafflecommons.pixelbrainreader.ui.review.ReviewNoteViewModel
import cloud.wafflecommons.pixelbrainreader.ui.components.HubEmptyPane
import cloud.wafflecommons.pixelbrainreader.ui.components.HubListDetail
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import cloud.wafflecommons.pixelbrainreader.ui.guard.ConfidentialityScreen
import cloud.wafflecommons.pixelbrainreader.ui.modes.ModesSettingsScreen
import cloud.wafflecommons.pixelbrainreader.ui.settings.SettingsRoutes
import cloud.wafflecommons.pixelbrainreader.ui.settings.settingsPageDestinations
import cloud.wafflecommons.pixelbrainreader.ui.work.ActivityScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.BoardScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.BoardsScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.EvidenceScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.InboxScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.LeaveScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.LoadRecoveryScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.MeetingsScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.MissionLogScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.NextActionsScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.ObjectivesScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.RunbookPlayerScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.RunbooksScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.SnippetsScreen
import cloud.wafflecommons.pixelbrainreader.ui.work.WorkHubScreen

/** Routes added in v11, kept out of MainScreen's NavHost body. */
object V11Routes {
    const val MODES_SETTINGS = "modes_settings"
    const val CONFIDENTIALITY = "confidentiality"
    const val WORK_HUB = "work_hub"
    const val LEAVE = "leave"
    const val EVIDENCE = "evidence"
    const val BOARDS = "boards"
    const val OBJECTIVES = "objectives"
    const val MEETINGS = "meetings"
    const val LOAD = "load_recovery"
    const val SNIPPETS = "snippets"
    const val ACTIVITY = "activity"
    const val INBOX = "inbox_filing"
    const val RUNBOOKS = "runbooks"
    const val EXPLAIN_ERROR = "explain_error"
    const val RUNBOOK = "runbook?path={path}"

    fun runbook(path: String) = "runbook?path=" + android.net.Uri.encode(path)
    const val NEXT_ACTIONS = "next_actions"
    const val BOARD = "board?folder={folder}"

    fun board(folder: String) = "board?folder=" + android.net.Uri.encode(folder)
    const val PROJECTS = "projects"
    const val PROJECT = "project?root={root}"

    fun project(root: String) = "project?root=" + android.net.Uri.encode(root)
    const val MISSION_LOG = "mission_log?add={add}"
    const val HANDOFF = "handoff?root={root}&text={text}"

    /** The hand-off composer, optionally on [root] with [text] already typed (a note's link, a shared page). */
    fun handoff(root: String? = null, text: String = "") =
        "handoff?root=" + android.net.Uri.encode(root.orEmpty()) + "&text=" + android.net.Uri.encode(text)

    fun missionLog(add: Boolean = false) = "mission_log?add=$add"

    /** A calendar entry's prep (12.12, D4). */
    const val MEETING_PREP = "meeting_prep?entry={entry}"

    fun meetingPrep(entryId: String) = "meeting_prep?entry=" + android.net.Uri.encode(entryId)

    /** Where a review notification leads (12.13): `weekly` or `monthly`, the note found by the app. */
    const val REVIEW_NOTE = "review_note/{kind}"

    /** The sync conflict a pull stopped on, a choice per file (12.15, S1). */
    const val SYNC_CONFLICTS = "sync_conflicts"

    /** A meeting note run as a workshop (12.21, W2). */
    const val WORKSHOP = "workshop?path={path}"

    fun workshop(path: String) = "workshop?path=" + android.net.Uri.encode(path)
}

/**
 * The v11 destinations; [openNote] opens a vault note in the Repo pane, [onHandoffSent] leaves the
 * hand-off composer (back, or out of the app when it came from another app's share sheet).
 */
fun NavGraphBuilder.v11Destinations(navController: NavHostController, openNote: (String) -> Unit, onHandoffSent: () -> Unit) {
    // A review notification's tap: open the note it announced, or Daily when there is none (12.13).
    composable(V11Routes.REVIEW_NOTE) { entry ->
        val kind = entry.arguments?.getString("kind")
        val viewModel: ReviewNoteViewModel = hiltViewModel()
        LaunchedEffect(kind) {
            val path = viewModel.resolve(kind)
            navController.popBackStack()
            if (path != null) openNote(path) else navController.navigate("daily_note")
        }
    }
    composable(
        V11Routes.HANDOFF,
        arguments = listOf(
            navArgument("root") { type = NavType.StringType; defaultValue = "" },
            navArgument("text") { type = NavType.StringType; defaultValue = "" }
        )
    ) { entry ->
        cloud.wafflecommons.pixelbrainreader.ui.work.HandoffScreen(
            initialRoot = entry.arguments?.getString("root"),
            initialText = entry.arguments?.getString("text").orEmpty(),
            onBack = { navController.popBackStack() },
            onSent = onHandoffSent
        )
    }
    // 13.4 (S2): the Modes hub, each of its rows opening a short page.
    composable(V11Routes.MODES_SETTINGS) {
        ModesSettingsScreen(onBack = { navController.popBackStack() }, onOpen = { navController.navigate(it) })
    }
    composable(V11Routes.CONFIDENTIALITY) {
        ConfidentialityScreen(onBack = { navController.popBackStack() }, onOpenNote = openNote)
    }
    composable(V11Routes.WORK_HUB) {
        WorkHubScreen(
            onBack = { navController.popBackStack() },
            onOpenLog = { add -> navController.navigate(V11Routes.missionLog(add)) },
            onOpen = { route -> navController.navigate(route) }
        )
    }
    // Projects, Boards and Runbooks: the list and the open page side by side on a wide window, the
    // page over the list otherwise (HubListDetail). Their own routes below still open one page directly.
    composable(V11Routes.PROJECTS) {
        // A navigation tab since 12.7.0: no back arrow, unless the toolkit or Settings opened it (13.4, S-j).
        val linked = navController.previousBackStackEntry?.destination?.route in setOf(V11Routes.WORK_HUB, Screen.Settings)
        HubListDetail(
            list = { open, onOpen ->
                cloud.wafflecommons.pixelbrainreader.ui.work.ProjectsScreen(
                    onBack = if (linked) { { navController.popBackStack() } } else null,
                    onOpenProject = onOpen,
                    selectedRoot = open
                )
            },
            detail = { root, onClose ->
                cloud.wafflecommons.pixelbrainreader.ui.work.ProjectScreen(root = root, onBack = onClose, onOpenNote = openNote)
            },
            emptyDetail = { HubEmptyPane(Icons.Rounded.RocketLaunch, "Pick a project to see its page here.") },
            tab = V11Routes.PROJECTS
        )
    }
    composable(V11Routes.PROJECT, arguments = listOf(navArgument("root") { type = NavType.StringType; defaultValue = "" })) { entry ->
        cloud.wafflecommons.pixelbrainreader.ui.work.ProjectScreen(
            root = entry.arguments?.getString("root").orEmpty(),
            onBack = { navController.popBackStack() },
            onOpenNote = openNote
        )
    }
    composable(V11Routes.BOARDS) {
        HubListDetail(
            list = { open, onOpen -> BoardsScreen(onBack = { navController.popBackStack() }, onOpenBoard = onOpen, selected = open) },
            detail = { folder, onClose -> BoardScreen(folder = folder, onBack = onClose, onOpenNote = openNote) },
            emptyDetail = { HubEmptyPane(Icons.Rounded.ViewKanban, "Pick a board to see its columns here.") }
        )
    }
    composable(V11Routes.BOARD, arguments = listOf(navArgument("folder") { type = NavType.StringType; defaultValue = "" })) { entry ->
        BoardScreen(
            folder = entry.arguments?.getString("folder").orEmpty(),
            onBack = { navController.popBackStack() },
            onOpenNote = openNote
        )
    }
    composable(V11Routes.INBOX) {
        InboxScreen(onBack = { navController.popBackStack() }, onOpenNote = openNote)
    }
    composable(V11Routes.ACTIVITY) {
        ActivityScreen(onBack = { navController.popBackStack() }, onOpenNote = openNote)
    }
    composable(V11Routes.SNIPPETS) {
        SnippetsScreen(
            onBack = { navController.popBackStack() },
            onOpenNote = openNote,
            onOpenRunbooks = { navController.navigate(V11Routes.RUNBOOKS) }
        )
    }
    composable(V11Routes.MEETING_PREP, arguments = listOf(navArgument("entry") { type = NavType.StringType; defaultValue = "" })) {
        cloud.wafflecommons.pixelbrainreader.ui.meetings.MeetingPrepScreen(onBack = { navController.popBackStack() }, onOpenNote = openNote)
    }
    composable(V11Routes.SYNC_CONFLICTS) {
        cloud.wafflecommons.pixelbrainreader.ui.sync.SyncConflictScreen(onBack = { navController.popBackStack() })
    }
    composable(V11Routes.EXPLAIN_ERROR) {
        cloud.wafflecommons.pixelbrainreader.ui.work.ExplainErrorScreen(onBack = { navController.popBackStack() }, onOpenNote = openNote)
    }
    composable(V11Routes.RUNBOOKS) {
        HubListDetail(
            list = { open, onOpen -> RunbooksScreen(onBack = { navController.popBackStack() }, onPlay = onOpen, selected = open) },
            detail = { path, onClose -> RunbookPlayerScreen(path = path, onBack = onClose, onOpenNote = openNote) },
            emptyDetail = { HubEmptyPane(Icons.AutoMirrored.Rounded.PlaylistPlay, "Pick a runbook to play it here.") }
        )
    }
    composable(V11Routes.RUNBOOK, arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" })) { entry ->
        RunbookPlayerScreen(path = entry.arguments?.getString("path").orEmpty(), onBack = { navController.popBackStack() }, onOpenNote = openNote)
    }
    composable(V11Routes.LOAD) {
        LoadRecoveryScreen(
            onBack = { navController.popBackStack() },
            onOpenLog = { navController.navigate(V11Routes.missionLog()) },
            onOpenActions = { navController.navigate(V11Routes.NEXT_ACTIONS) },
            onOpenChat = { navController.navigate(Screen.Chat) }
        )
    }
    composable(V11Routes.MEETINGS) {
        MeetingsScreen(
            onBack = { navController.popBackStack() },
            onOpenNote = openNote,
            onOpenActions = { navController.navigate(V11Routes.NEXT_ACTIONS) },
            onRunWorkshop = { path -> navController.navigate(V11Routes.workshop(path)) }
        )
    }
    composable(
        V11Routes.WORKSHOP,
        arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" })
    ) {
        cloud.wafflecommons.pixelbrainreader.ui.work.WorkshopScreen(
            onBack = { navController.popBackStack() },
            onOpenNote = openNote
        )
    }
    composable(V11Routes.NEXT_ACTIONS) {
        NextActionsScreen(onBack = { navController.popBackStack() }, onOpenNote = openNote)
    }
    composable(V11Routes.OBJECTIVES) {
        ObjectivesScreen(
            onBack = { navController.popBackStack() },
            onOpenNote = openNote,
            onOpenProject = { navController.navigate(V11Routes.project(it)) },
            onOpenChat = { navController.navigate(Screen.Chat) }
        )
    }
    composable(V11Routes.EVIDENCE) {
        EvidenceScreen(onBack = { navController.popBackStack() }, onOpenNote = openNote, onOpenChat = { navController.navigate(Screen.Chat) })
    }
    composable(V11Routes.LEAVE) {
        LeaveScreen(
            onBack = { navController.popBackStack() },
            onOpenNote = openNote,
            // 13.4 (S2): the leaves have a page of their own in the Modes hub.
            onManageLeave = { navController.navigate(SettingsRoutes.MODES_DATES) }
        )
    }
    composable(
        V11Routes.MISSION_LOG,
        arguments = listOf(navArgument("add") { type = NavType.BoolType; defaultValue = false })
    ) { entry ->
        // 15.0's SD6: the mission log stays the phone's; a second device reads none.
        if (VaultWriteGate.secondDevice) {
            PhoneOnlyPage(
                title = "Mission log",
                icon = Icons.AutoMirrored.Rounded.EventNote,
                line = "The mission log stays on your phone.",
                onBack = { navController.popBackStack() }
            )
        } else {
            MissionLogScreen(
                startWithAdd = entry.arguments?.getBoolean("add") ?: false,
                onBack = { navController.popBackStack() },
                onOpenNote = openNote
            )
        }
    }
    // 13.4: the Settings pages added with the new map (the Modes hub's short pages, Games, Privacy
    // & safety, Vault & device).
    settingsPageDestinations(navController)
}
