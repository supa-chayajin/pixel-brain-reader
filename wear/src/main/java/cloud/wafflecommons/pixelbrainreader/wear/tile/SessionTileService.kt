package cloud.wafflecommons.pixelbrainreader.wear.tile

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders.LayoutElement
import androidx.wear.protolayout.ModifiersBuilders.Clickable
import androidx.wear.protolayout.layout.box
import androidx.wear.protolayout.layout.column
import androidx.wear.protolayout.layout.row
import androidx.wear.protolayout.layout.spacer
import androidx.wear.protolayout.material3.ButtonColors
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.buttonGroup
import androidx.wear.protolayout.material3.ButtonDefaults.filledButtonColors
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textButton
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.LayoutModifier
import androidx.wear.protolayout.modifiers.background
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.modifiers.clip
import androidx.wear.protolayout.modifiers.contentDescription
import androidx.wear.protolayout.modifiers.padding
import androidx.wear.protolayout.types.LayoutString
import cloud.wafflecommons.pixelbrainreader.wear.MainActivity
import cloud.wafflecommons.pixelbrainreader.wear.R
import java.time.Instant

/**
 * The Session tile (14.1, WO3b; the owner's Q32, Q50, Q86, Q87): idle, Focus's lengths and the game to
 * play again; running, the timer (it ticks by itself) with Stop on the edge button; "Still playing?",
 * Keep playing on the edge button and Stop above it. What [SessionTileLook] decides, drawn; its
 * timeline moves to the next look at Focus's end and at the question's deadline.
 */
class SessionTileService : GlanceTileService() {

    override val tile = WatchTile.SESSION

    override fun changesAfter(glance: TileGlance): List<Instant> = SessionTileLook.changesAfter(glance)

    override fun MaterialScope.layout(glance: TileGlance, nonce: String): LayoutElement {
        val look = SessionTileLook.of(glance)
        val away = look.away
        val now = glance.now.toEpochMilli()
        return when (val content = look.content) {
            SessionTileLook.Waiting -> plain(TileGlance.WAITING_FOR_PHONE, away)
            SessionTileLook.Nothing -> plain(NOTHING, away)
            is SessionTileLook.Idle -> idle(content, away, nonce)
            is SessionTileLook.Focus -> running(
                label = labelled(caption("Focus"), content.marked),
                timer = timer(timerText(content.endsAt - now, roundUp = true), endsAt = content.endsAt),
                line = "left · ends at ${content.ends}",
                away = away,
                button = content.stop?.let { tapClick(it, nonce) },
                buttonLabel = STOP,
                description = "Focus, ends at ${content.ends}"
            )
            is SessionTileLook.Playing -> running(
                label = labelled(text(LayoutString(content.title), typography = Typography.LABEL_MEDIUM, maxLines = 1), content.marked),
                timer = timer(timerText(now - content.startedAt, roundUp = false), startedAt = content.startedAt),
                line = "playing since ${content.since}",
                away = away,
                button = content.stop?.let { tapClick(it, nonce) },
                buttonLabel = STOP,
                description = "Playing ${content.title} since ${content.since}"
            )
            is SessionTileLook.Asked -> asked(content, away, nonce)
        }
    }

    /** Only a notice (and the phone-away line); a tap opens the app's Session page. */
    private fun MaterialScope.plain(notice: String, away: String?): LayoutElement = primaryLayout(
        titleSlot = { title(SessionTileLook.TITLE) },
        mainSlot = { column(*listOfNotNull(caption(notice, colorScheme.onSurface), away?.let { caption(it) }).toTypedArray()) },
        onClick = openSession()
    )

    /** Focus's lengths in a row of round buttons, the game to play again on its card. */
    private fun MaterialScope.idle(idle: SessionTileLook.Idle, away: String?, nonce: String): LayoutElement {
        val main: MaterialScope.() -> LayoutElement = {
            val parts = mutableListOf<LayoutElement>()
            if (idle.focus.isNotEmpty()) {
                parts += caption("Focus")
                parts += spacer(height = dp(2f))
                parts += buttonGroup(height = dp(CHOICE_DP)) {
                    idle.focus.forEach { choice -> buttonGroupItem { focusChoice(choice, nonce) } }
                }
            }
            idle.game?.let { game ->
                if (parts.isNotEmpty()) parts += spacer(height = dp(GAP_DP))
                val words = column(
                    text(LayoutString("Play again"), typography = Typography.LABEL_SMALL, color = colorScheme.onTertiaryContainer),
                    text(LayoutString(game.title), typography = Typography.LABEL_MEDIUM, color = colorScheme.onTertiaryContainer, maxLines = 1)
                )
                val content = row(drawable(R.drawable.ic_mode_games, "mode_games", GAME_ICON_DP, colorScheme.onTertiaryContainer), spacer(width = dp(8f)), words)
                parts += pill(content, colorScheme.tertiaryContainer, game.tap?.let { tapClick(it, nonce) } ?: openSession(),
                    if (game.tap != null) "Play ${game.title} again" else "Last played: ${game.title}")
            }
            column(*parts.toTypedArray(), width = expand())
        }
        return primaryLayout(
            titleSlot = { title(SessionTileLook.TITLE) },
            mainSlot = main,
            bottomSlot = when {
                idle.readOnly -> ({ caption(TileGlance.READ_ONLY) })
                away != null -> ({ awayCaption(away) })
                else -> null
            }
        )
    }

    /** One Focus length: a round button, the phone's default highlighted (a plain circle on a read-only phone). */
    private fun MaterialScope.focusChoice(choice: SessionTileLook.FocusChoice, nonce: String): LayoutElement {
        val container = if (choice.highlighted) colorScheme.primaryContainer else colorScheme.surfaceContainer
        val label = if (choice.highlighted) colorScheme.onPrimaryContainer else colorScheme.onSurface
        val description = "Focus for ${choice.minutes} minutes"
        val tap = choice.tap ?: return box(
            text(LayoutString("${choice.minutes}"), typography = Typography.TITLE_MEDIUM, color = label),
            width = expand(),
            height = expand(),
            modifier = LayoutModifier.contentDescription(description).background(container).clip(shapes.full)
        )
        return textButton(
            onClick = tapClick(tap, nonce),
            labelContent = { text(LayoutString("${choice.minutes}"), typography = Typography.TITLE_MEDIUM, color = label) },
            modifier = LayoutModifier.contentDescription(description),
            width = expand(),
            height = expand(),
            shape = shapes.full,
            colors = ButtonColors(containerColor = container, labelColor = label)
        )
    }

    /** A running session: its label, the timer, a line, the phone-away line; [button] on the edge. */
    private fun MaterialScope.running(
        label: LayoutElement,
        timer: LayoutString,
        line: String,
        away: String?,
        button: Clickable?,
        buttonLabel: String,
        description: String
    ): LayoutElement {
        val main: MaterialScope.() -> LayoutElement = {
            val parts = mutableListOf(
                label,
                text(timer, typography = Typography.DISPLAY_MEDIUM, color = colorScheme.onSurface),
                caption(line)
            )
            away?.let { parts += caption(it) }
            column(*parts.toTypedArray(), modifier = LayoutModifier.contentDescription(description))
        }
        return primaryLayout(
            titleSlot = { title(SessionTileLook.TITLE) },
            mainSlot = main,
            bottomSlot = if (button != null) {
                { textEdgeButton(onClick = button, colors = filledButtonColors()) { text(LayoutString(buttonLabel)) } }
            } else {
                { caption(TileGlance.READ_ONLY) }
            },
            onClick = openSession()
        )
    }

    /** "Still playing?": the game and the deadline, Stop as a small button, Keep playing on the edge (Q87). */
    private fun MaterialScope.asked(asked: SessionTileLook.Asked, away: String?, nonce: String): LayoutElement {
        val main: MaterialScope.() -> LayoutElement = {
            val parts = mutableListOf(
                labelled(text(LayoutString("Still playing?"), typography = Typography.TITLE_MEDIUM, color = colorScheme.onSurface), asked.marked),
                caption("${asked.title} · since ${asked.since}"),
                caption("Answer by ${asked.answerBy}")
            )
            asked.stop?.let { stop ->
                parts += spacer(height = dp(GAP_DP))
                // A small button (Q87): no vertical padding, so its label fits its height; the
                // clickable area still reaches the 48 dp minimum by itself.
                parts += textButton(
                    onClick = tapClick(stop, nonce),
                    labelContent = { text(LayoutString(STOP), typography = Typography.LABEL_MEDIUM, color = colorScheme.onSurface) },
                    modifier = LayoutModifier.contentDescription("Stop playing ${asked.title}"),
                    width = dp(STOP_WIDTH_DP),
                    height = dp(STOP_HEIGHT_DP),
                    shape = shapes.full,
                    colors = ButtonColors(containerColor = colorScheme.surfaceContainer, labelColor = colorScheme.onSurface),
                    contentPadding = padding(horizontal = 12f, vertical = 0f)
                )
            }
            away?.let { parts += caption(it) }
            column(*parts.toTypedArray())
        }
        val keep = asked.keep
        return primaryLayout(
            titleSlot = { title(SessionTileLook.TITLE) },
            mainSlot = main,
            bottomSlot = if (keep != null) {
                { textEdgeButton(onClick = tapClick(keep, nonce), colors = filledButtonColors()) { text(LayoutString("Keep playing")) } }
            } else {
                { caption(TileGlance.READ_ONLY) }
            }
        )
    }

    /** Opens the app's Session page, through the app's own PendingIntent (the complication's). */
    private fun MaterialScope.openSession(): Clickable =
        protoLayoutScope.clickable(
            MainActivity.sessionIntent(this@SessionTileService),
            "session_open",
            ActionBuilders.launchAction(ComponentName(this@SessionTileService, MainActivity::class.java))
        )

    private companion object {
        const val STOP = "Stop"
        const val NOTHING = "Nothing to start in this mode"
        const val GAP_DP = 6f
        const val CHOICE_DP = 44f
        const val GAME_ICON_DP = 22f
        const val STOP_WIDTH_DP = 80f
        const val STOP_HEIGHT_DP = 40f
    }
}
