@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.mood

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Battery1Bar
import androidx.compose.material.icons.rounded.Battery4Bar
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.ui.components.ConnectedButtonRow
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedChoice
import cloud.wafflecommons.pixelbrainreader.ui.components.connectedShapes

/*
 * The Mood Meter's pages of the check-in sheet (v14, MM3; the owner's Q2, Q5, Q13–Q15). The sheet's
 * title asks each page's question; these draw the answers.
 */

/** Where the sheet is: a dot per page, the current one long. Nothing while the face is the only page. */
@Composable
internal fun StepDots(steps: List<MoodSheetStep>, current: MoodSheetStep) {
    // One page shows no dots, but keeps their height: the first face adds pages without moving the sheet (MM3's review).
    if (steps.size < 2) {
        Spacer(Modifier.height(8.dp))
        return
    }
    val place = steps.indexOf(current) + 1
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "Step $place of ${steps.size}" }
    ) {
        steps.forEach { step ->
            val active = step == current
            val width by animateDpAsState(
                targetValue = if (active) 20.dp else 8.dp,
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "stepDot"
            )
            Box(
                Modifier
                    .size(width = width, height = 8.dp)
                    .clip(CircleShape)
                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
            )
        }
    }
}

/** The energy (Q5, Q7): Low · Medium · High, one choice (a radio for TalkBack); a tap on the chosen one clears it. */
@Composable
internal fun EnergyStep(energy: MoodEnergy?, onChange: (MoodEnergy?) -> Unit) {
    val levels = MoodEnergy.entries
    ConnectedButtonRow(Modifier.fillMaxWidth().selectableGroup()) {
        levels.forEachIndexed { index, level ->
            val selected = energy == level
            ToggleButton(
                checked = selected,
                onCheckedChange = { onChange(if (it) level else null) },
                shapes = connectedShapes(index, levels.size),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .connectedChoice(selected)
            ) {
                Icon(energyIcon(level), contentDescription = null, modifier = Modifier.size(ToggleButtonDefaults.IconSize))
                Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
                Text(MoodFeelings.label(level))
            }
        }
    }
}

private fun energyIcon(level: MoodEnergy): ImageVector = when (level) {
    MoodEnergy.LOW -> Icons.Rounded.Battery1Bar
    MoodEnergy.MEDIUM -> Icons.Rounded.Battery4Bar
    MoodEnergy.HIGH -> Icons.Rounded.BatteryFull
}

/**
 * "Which is closer?" (Q2, Q14): the candidates as [MoodSheetSteps.grid]'s rows, one choice (a radio for
 * TalkBack), the chosen one in its quadrant's tone (Q15); a tap on the chosen one clears it.
 */
@Composable
internal fun CloserStep(rows: List<List<MoodQuadrant>>, picked: MoodQuadrant?, onPick: (MoodQuadrant?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        rows.forEach { row ->
            ConnectedButtonRow(Modifier.fillMaxWidth()) {
                row.forEachIndexed { index, quadrant ->
                    val selected = picked == quadrant
                    val tone = MoodQuadrantTones.of(quadrant, scheme)
                    ToggleButton(
                        checked = selected,
                        onCheckedChange = { onPick(if (it) quadrant else null) },
                        shapes = connectedShapes(index, row.size),
                        colors = ToggleButtonDefaults.toggleButtonColors(
                            checkedContainerColor = tone.container,
                            checkedContentColor = tone.content
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 64.dp)
                            .connectedChoice(selected)
                    ) {
                        Text(MoodFeelings.label(quadrant), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

/** The words (Q3, Q4, Q12): [chips] as filter chips, several allowed (checkboxes for TalkBack), picked ones in [tone]. */
@Composable
internal fun WordsStep(chips: List<String>, picked: List<String>, tone: MoodPalette.Tone, onToggle: (String) -> Unit) {
    val vocabulary = LocalMeterWords.current
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        chips.forEach { key ->
            val selected = key in picked
            FilterChip(
                selected = selected,
                onClick = { onToggle(key) },
                label = { Text(vocabulary.byKey(key)?.label ?: key, style = MaterialTheme.typography.labelLarge) },
                leadingIcon = if (selected) {
                    { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                } else {
                    null
                },
                shape = MaterialTheme.shapes.large,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = tone.container,
                    selectedLabelColor = tone.content,
                    selectedLeadingIconColor = tone.content
                ),
                modifier = Modifier.heightIn(min = 40.dp)
            )
        }
    }
}
