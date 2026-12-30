@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.games.LeaveResult
import cloud.wafflecommons.pixelbrainreader.data.games.PlatformGames
import cloud.wafflecommons.pixelbrainreader.ui.components.EmptyHint
import cloud.wafflecommons.pixelbrainreader.ui.components.SectionCard

/**
 * Before a platform's games leave the library (15.1, PL): Disconnect ([disconnects]), or Remove its games on
 * a platform already disconnected. What goes, what stays and what the owner had added is said first.
 * [access]: what Disconnect forgets, a console's sign-in or Steam's key.
 */
@Composable
internal fun PlatformLeaveDialog(
    platform: String,
    games: PlatformGames?,
    disconnects: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    access: String = PlatformWords.SIGN_IN
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (disconnects) "Disconnect $platform?" else "Remove $platform's games?") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PlatformWords.before(platform, games, disconnects, access).forEach { Text(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, shapes = ButtonDefaults.shapes()) { Text(if (disconnects) "Disconnect" else "Remove") }
        },
        dismissButton = { TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text("Cancel") } }
    )
}

/** A platform that isn't connected (15.1, PL): its games still in the library with Remove its games, or gone. */
@Composable
internal fun PlatformLeftBehind(platform: String, games: PlatformGames?, enabled: Boolean, onRemove: () -> Unit) {
    when {
        games == null -> Unit
        games.left -> EmptyHint(PlatformWords.gone(platform))
        games.inLibrary -> SectionCard(
            title = "Its games are still here",
            icon = Icons.Rounded.LinkOff,
            subtitle = PlatformWords.stillHere(platform, games)
        ) {
            OutlinedButton(onClick = onRemove, shapes = ButtonDefaults.shapes(), enabled = enabled) { Text(PlatformWords.REMOVE) }
        }
    }
}

/** What a platform's settings page says when its games leave, and come back (15.1, PL, pure). */
internal object PlatformWords {

    const val REMOVE = "Remove its games"
    const val SIGN_IN = "sign-in"

    /** The names a dialog lists before "and N more". */
    private const val NAMES_SHOWN = 6

    /** The dialog's paragraphs; [games] null while they are being counted. */
    fun before(platform: String, games: PlatformGames?, disconnects: Boolean, access: String = SIGN_IN): List<String> = buildList {
        if (disconnects) add("The $access is forgotten and the nightly sync stops for $platform.")
        when {
            games == null -> {
                add("Its games leave your library: a page only $platform has goes, and a page another platform has too stays, without $platform's part.")
                add(KEPT)
            }
            games.unreadable -> add("Its games stay for now: $UNREADABLE.")
            games.left -> add(gone(platform))
            games.leaving + games.staying > 0 -> {
                add(pages(platform, games))
                ownWork(games.ownWork)?.let(::add)
                add(KEPT)
            }
            games.listed > 0 -> add("${count(games.listed, "game", "games")} it lists no longer ${if (games.listed == 1) "shows" else "show"} in the Games tab.")
        }
    }

    /** The card's line on a platform already disconnected. */
    fun stillHere(platform: String, games: PlatformGames): String =
        if (games.leaving + games.staying > 0) {
            "$platform isn't connected. " + listOfNotNull(
                games.leaving.takeIf { it > 0 }?.let { "${count(it, "game page", "game pages")} only $platform has" },
                games.staying.takeIf { it > 0 }?.let { "$it another platform has too" }
            ).joinToString(", ") + "."
        } else {
            "$platform isn't connected. ${count(games.listed, "game", "games")} of its list still ${if (games.listed == 1) "shows" else "show"} in the Games tab."
        }

    fun gone(platform: String): String = "$platform's games left your library. Connect again and their pages come back as they were."

    /** What Disconnect ([disconnected]) or Remove its games did. */
    fun after(platform: String, result: LeaveResult, disconnected: Boolean): String {
        val start = if (disconnected) "Disconnected: $platform no longer syncs. " else ""
        val stay = (if (disconnected) "Its" else "$platform's") + " games stay"
        val said = when (result) {
            is LeaveResult.Done -> done(platform, result, disconnected)
            LeaveResult.ReadOnly -> "$stay: your library changes on your phone."
            LeaveResult.LinksUnreadable -> "$stay for now: $UNREADABLE. Once it can, tap $REMOVE."
            is LeaveResult.Playing -> "$stay for now: a session of ${result.title} is running. End it, then tap $REMOVE."
            LeaveResult.Behind -> "$stay for now: some of their pages changed on GitHub. Sync, then tap $REMOVE."
            LeaveResult.Unreachable -> "$stay for now: GitHub can't be reached, and may have newer pages. Once it can, tap $REMOVE."
            LeaveResult.Failed -> "$stay for now: a file couldn't be read or written. Tap $REMOVE to try again."
        }
        return (start + said).trim()
    }

    /** What a sync adds to its message when the platform's pages came back; nothing when none did. */
    fun back(count: Int): String = when {
        count <= 0 -> ""
        count == 1 -> " 1 game page is back."
        else -> " $count game pages are back."
    }

    private fun done(platform: String, result: LeaveResult.Done, disconnected: Boolean): String {
        val left = result.removed.takeIf { it > 0 }?.let { "${count(it, "game page", "game pages")} left your library" }
        val stayed = result.stayed.takeIf { it > 0 }?.let { if (it == 1) "1 stays, without $platform's part" else "$it stay, without $platform's part" }
        val moved = listOfNotNull(left, stayed).joinToString(", ").takeIf { it.isNotEmpty() }?.plus(".")
        val failed = result.failed.takeIf { it > 0 }?.let { "${count(it, "page", "pages")} couldn't be written: tap $REMOVE to finish." }
        val nothing = if (moved == null && failed == null && !disconnected) "$platform's games left your library." else null
        return listOfNotNull(moved, failed, nothing).joinToString(" ")
    }

    private fun pages(platform: String, games: PlatformGames): String = listOfNotNull(
        games.leaving.takeIf { it > 0 }?.let {
            if (it == 1) "1 game is only on $platform: its page goes." else "$it games are only on $platform: their pages go."
        },
        games.staying.takeIf { it > 0 }?.let {
            if (it == 1) "1 is on another platform too: its page stays, without $platform's part."
            else "$it are on another platform too: their pages stay, without $platform's part."
        }
    ).joinToString(" ")

    private fun ownWork(names: List<String>): String? {
        if (names.isEmpty()) return null
        val shown = names.take(NAMES_SHOWN).joinToString(", ")
        val more = names.size - NAMES_SHOWN
        val list = if (more > 0) "$shown and $more more" else shown
        return if (names.size == 1) "One of the pages that go holds something you added: $list." else "${names.size} of the pages that go hold something you added: $list."
    }

    private fun count(n: Int, one: String, many: String): String = if (n == 1) "1 $one" else "$n $many"

    private const val KEPT =
        "Your notes beside a page stay, and the hours you already played still count. Connect again and the pages come back as they were."

    private const val UNREADABLE = "the list of your games' links (links.json) can't be read"
}
