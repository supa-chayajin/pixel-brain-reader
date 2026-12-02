@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.games

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.games.GameGuidesView
import cloud.wafflecommons.pixelbrainreader.data.games.GuideKind
import cloud.wafflecommons.pixelbrainreader.data.games.GuideNote
import cloud.wafflecommons.pixelbrainreader.ui.components.SectionCard
import cloud.wafflecommons.pixelbrainreader.ui.components.SegmentedGroup
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape

/**
 * A game's builds, bosses, quests and guides (13.6, GV1): the notes of its folder's subfolders of
 * each kind, a group per kind. A tap opens a note; a build can be pinned (the running session's
 * card and notification show it). On a writing device, a button per kind writes a new one through
 * its template; a read-only device lists them only, the pinned build's pin drawn still.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GameGuidesCard(
    guides: GameGuidesView,
    readOnly: Boolean,
    onOpenNote: (String) -> Unit,
    onPin: (String?) -> Unit,
    onNew: (GuideKind) -> Unit,
    modifier: Modifier = Modifier
) {
    SectionCard(title = "Builds & guides", icon = Icons.Rounded.Shield, modifier = modifier) {
        GuideKind.entries.forEach { kind ->
            val notes = guides.groups[kind].orEmpty()
            if (notes.isEmpty()) return@forEach
            Text(kind.label, style = MaterialTheme.typography.titleSmall)
            SegmentedGroup {
                notes.forEachIndexed { index, note ->
                    GuideRow(
                        note = note,
                        index = index,
                        count = notes.size,
                        readOnly = readOnly,
                        onOpen = { onOpenNote(note.path) },
                        onPin = { onPin(if (note.pinned) null else note.path) }
                    )
                }
            }
        }
        if (!readOnly) {
            if (guides.isEmpty) {
                Text(
                    "Builds, bosses, quests and guides for this game live in its folder.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GuideKind.entries.forEach { kind ->
                    FilledTonalButton(onClick = { onNew(kind) }, shapes = ButtonDefaults.shapes()) { Text(kind.newLabel) }
                }
            }
        }
    }
}

/** One note: its label and idea; a build's pin at the end (a button on a writing device). */
@Composable
private fun GuideRow(
    note: GuideNote,
    index: Int,
    count: Int,
    readOnly: Boolean,
    onOpen: () -> Unit,
    onPin: () -> Unit
) {
    val shape = segmentShape(index, count)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClickLabel = "Open", onClick = onOpen),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(note.label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                note.idea?.let { idea ->
                    Text(
                        idea,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (note.kind == GuideKind.BUILD) {
                val tint = if (note.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                if (!readOnly) {
                    IconButton(onClick = onPin, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            Icons.Rounded.PushPin,
                            contentDescription = if (note.pinned) "Unpin this build" else "Pin this build",
                            tint = tint
                        )
                    }
                } else if (note.pinned) {
                    Icon(
                        Icons.Rounded.PushPin,
                        contentDescription = "Pinned build",
                        tint = tint,
                        modifier = Modifier.padding(12.dp).size(24.dp)
                    )
                }
            }
        }
    }
}
