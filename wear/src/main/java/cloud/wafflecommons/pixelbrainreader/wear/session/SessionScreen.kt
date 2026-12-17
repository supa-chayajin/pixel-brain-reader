package cloud.wafflecommons.pixelbrainreader.wear.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TextButton
import androidx.wear.compose.material3.TextButtonDefaults
import cloud.wafflecommons.pixelbrainreader.wear.R
import cloud.wafflecommons.pixelbrainreader.wear.home.PageAway
import cloud.wafflecommons.pixelbrainreader.wear.home.PageDotsClearance
import cloud.wafflecommons.pixelbrainreader.wear.home.PageHeader
import cloud.wafflecommons.pixelbrainreader.wear.home.PageNote
import cloud.wafflecommons.pixelbrainreader.wear.home.PageSubHeader
import cloud.wafflecommons.pixelbrainreader.wear.home.PageText
import cloud.wafflecommons.pixelbrainreader.wear.home.WaitingMark
import cloud.wafflecommons.pixelbrainreader.wear.home.rememberSecondTick
import cloud.wafflecommons.pixelbrainreader.wear.tile.SessionTileLook
import cloud.wafflecommons.pixelbrainreader.wear.tile.Tap

/**
 * The app's Session page (14.1, WO5; RFC-010 §3): the sessions running, each with its timer to the
 * second and Stop, Keep playing while "Still playing?" asks; with nothing running, Focus's lengths and
 * the game to play again. A tap shows at once, marked until the phone answers (Q48).
 */
@Composable
fun SessionPage(look: SessionLook, notKept: Boolean, onTap: (Tap) -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item(key = "title") { PageHeader(SessionLook.TITLE) }
            look.running.forEach { running ->
                when (running) {
                    is SessionLook.Focus -> {
                        item(key = "focus") {
                            Running(FOCUS, running.marked, line = "Ends at ${running.ends}") { FocusTimer(running.endsAt) }
                        }
                        running.stop?.let { stop -> item(key = "focus_stop") { StopButton("Stop Focus") { onTap(stop) } } }
                    }
                    is SessionLook.Game -> {
                        val line = running.answerBy?.let { "Still playing? Answer by $it" } ?: "Since ${running.since}"
                        item(key = "game") { Running(running.title, running.marked, line) { GameTimer(running.startedAt) } }
                        running.keep?.let { keep ->
                            item(key = "game_keep") {
                                Button(onClick = { onTap(keep) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(KEEP_PLAYING, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                                }
                            }
                        }
                        running.stop?.let { stop -> item(key = "game_stop") { StopButton("Stop playing ${running.title}") { onTap(stop) } } }
                    }
                }
            }
            look.start?.let { start ->
                if (start.focus.isNotEmpty()) {
                    item(key = "focus_head") { PageSubHeader(FOCUS) }
                    item(key = "focus_choices") { FocusChoices(start.focus, onTap) }
                }
                start.game?.let { game -> item(key = "play_again") { PlayAgain(game, onTap) } }
            }
            look.notice?.let { notice -> item(key = "notice") { PageNote(notice) } }
            if (notKept) item(key = "not_kept") { PageNote(PageText.NOT_KEPT) }
            look.away?.let { away -> item(key = "away") { PageAway(away) } }
            item(key = "dots") { PageDotsClearance() }
        }
    }
}

/** A session running: its name (marked while its start waits), its timer, a line under it. */
@Composable
private fun Running(title: String, marked: Boolean, line: String, timer: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (marked) {
                Spacer(Modifier.width(4.dp))
                WaitingMark()
            }
        }
        timer()
        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** Focus counting down to [endsAt]. */
@Composable
private fun FocusTimer(endsAt: Long) {
    val now = rememberSecondTick()
    TimerText(SessionClock.countDown(endsAt, now), SessionClock.spoken(SessionClock.secondsLeft(endsAt, now)) + " left")
}

/** A game counting up from [startedAt]. */
@Composable
private fun GameTimer(startedAt: Long) {
    val now = rememberSecondTick()
    TimerText(SessionClock.countUp(startedAt, now), SessionClock.spoken(SessionClock.secondsSince(startedAt, now)) + " played")
}

@Composable
private fun TimerText(text: String, spoken: String) {
    Text(text, style = MaterialTheme.typography.displayMedium, modifier = Modifier.semantics { contentDescription = spoken })
}

/** Stop, outlined, under the session it stops (Keep playing is the filled one). */
@Composable
private fun StopButton(description: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Text(STOP, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

/** Focus's lengths, round, the phone's default one filled. */
@Composable
private fun FocusChoices(choices: List<SessionTileLook.FocusChoice>, onTap: (Tap) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        choices.forEach { choice ->
            TextButton(
                onClick = { choice.tap?.let(onTap) },
                enabled = choice.tap != null,
                modifier = Modifier.size(CHOICE_SIZE).semantics { contentDescription = "Focus ${choice.minutes} minutes" },
                shapes = TextButtonDefaults.animatedShapes(),
                colors = if (choice.highlighted) TextButtonDefaults.filledTextButtonColors() else TextButtonDefaults.filledTonalTextButtonColors()
            ) {
                Text(choice.minutes.toString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics {})
            }
        }
    }
}

/** The game to play again, in the tertiary tone as on the tile. */
@Composable
private fun PlayAgain(game: SessionTileLook.Game, onTap: (Tap) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = { game.tap?.let(onTap) },
        enabled = game.tap != null,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.tertiaryContainer,
            contentColor = colors.onTertiaryContainer,
            secondaryContentColor = colors.onTertiaryContainer,
            iconColor = colors.onTertiaryContainer
        ),
        icon = { Icon(painterResource(R.drawable.ic_mode_games), contentDescription = null) },
        secondaryLabel = { Text(game.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        label = { Text(PLAY_AGAIN) }
    )
}

private const val FOCUS = "Focus"
private const val STOP = "Stop"
private const val KEEP_PLAYING = "Keep playing"
private const val PLAY_AGAIN = "Play again"
private val CHOICE_SIZE = 52.dp
