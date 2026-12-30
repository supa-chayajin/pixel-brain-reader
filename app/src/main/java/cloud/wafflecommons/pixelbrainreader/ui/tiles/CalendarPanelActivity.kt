@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.calendar.CalendarPanelDay
import cloud.wafflecommons.pixelbrainreader.data.calendar.CalendarPanelRow
import cloud.wafflecommons.pixelbrainreader.data.calendar.CalendarWords
import cloud.wafflecommons.pixelbrainreader.data.calendar.PhoneCalendar
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.ui.components.segmentShape
import cloud.wafflecommons.pixelbrainreader.ui.components.toneFor
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime
import javax.inject.Inject

/** What the Calendar panel shows, read as it opens, and again when Screen-share safe changes under it. */
@HiltViewModel
class CalendarPanelViewModel @Inject constructor(
    private val calendar: PhoneCalendar,
    private val modes: ModesRepository
) : ViewModel() {

    sealed interface Panel {
        data object NotAllowed : Panel
        data object Unreadable : Panel
        data class Days(val days: List<CalendarPanelDay>) : Panel
    }

    private val _panel = MutableStateFlow<Panel?>(null)

    /** Null while it is being read. */
    val panel: StateFlow<Panel?> = _panel.asStateFlow()

    private var reading: Job? = null

    init {
        viewModelScope.launch {
            modes.visibility.map { it.screenShareSafe }.distinctUntilChanged().drop(1).collect { if (_panel.value != null) read() }
        }
    }

    fun read() {
        reading?.cancel()
        reading = viewModelScope.launch {
            if (!calendar.allowed()) {
                _panel.value = Panel.NotAllowed
                return@launch
            }
            val now = ZonedDateTime.now()
            val midnight = now.toLocalDate().atStartOfDay(now.zone)
            val events = calendar.events(midnight.toInstant(), midnight.plusDays(2).toInstant())
            _panel.value = if (events == null) {
                Panel.Unreadable
            } else {
                Panel.Days(CalendarWords.panel(events, now, hideTitles = modes.currentVisibility().screenShareSafe))
            }
        }
    }
}

/**
 * The Calendar tile's panel (15.1's QT; the owner's answer of 2026-12-30): the rest of today and tomorrow,
 * over whatever is on screen. A tap on an event opens it in the phone's calendar app. Without the calendar's
 * permission, it asks for it.
 */
@AndroidEntryPoint
class CalendarPanelActivity : TilePanelActivity() {

    private val viewModel: CalendarPanelViewModel by viewModels()

    @Composable
    override fun Content() {
        val panel by viewModel.panel.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) { viewModel.read() }
        when (val shown = panel) {
            null -> PanelTitle("Today", CalendarWords.date(ZonedDateTime.now().toLocalDate()), Icons.Rounded.CalendarMonth, OPENS, ::openCalendar)
            CalendarPanelViewModel.Panel.NotAllowed -> AskForTheCalendar()
            CalendarPanelViewModel.Panel.Unreadable -> {
                PanelTitle("Calendar", "This phone's calendar can't be read right now.", Icons.Rounded.CalendarMonth, OPENS, ::openCalendar)
            }
            is CalendarPanelViewModel.Panel.Days -> shown.days.forEachIndexed { index, day -> Day(day, today = index == 0) }
        }
    }

    @Composable
    private fun Day(day: CalendarPanelDay, today: Boolean) {
        var earlierShown by rememberSaveable { mutableStateOf(false) }
        if (today) {
            PanelTitle("Today", CalendarWords.date(day.date), Icons.Rounded.CalendarMonth, OPENS, ::openCalendar)
        } else {
            PanelHeading("Tomorrow", CalendarWords.date(day.date), modifier = Modifier.padding(start = 8.dp, top = 8.dp))
        }
        if (day.earlier.isNotEmpty() && !earlierShown) {
            TextButton(onClick = { earlierShown = true }, shapes = ButtonDefaults.shapes()) { Text("${day.earlier.size} earlier today") }
        }
        val rows = if (earlierShown) day.earlier + day.rows else day.rows
        if (rows.isEmpty()) {
            PanelNote(if (today && day.earlier.isNotEmpty()) "Nothing else today" else if (today) "Nothing today" else "Nothing tomorrow")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rows.forEachIndexed { index, row ->
                    EventRow(row, segmentShape(index, rows.size), over = row in day.earlier) {
                        leaveFor(PhoneCalendar.openIntent(row.event), NO_APP)
                    }
                }
            }
        }
    }

    private fun openCalendar() = leaveFor(PhoneCalendar.openIntent(Instant.now()), NO_APP)

    @Composable
    private fun AskForTheCalendar() {
        // Refused twice, Android no longer asks: the button then opens the app's own page in its settings.
        var stopsAsking by rememberSaveable { mutableStateOf(false) }
        var asked by rememberSaveable { mutableStateOf(false) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
            if (!allowed) stopsAsking = !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.READ_CALENDAR)
            viewModel.read()
        }
        LaunchedEffect(Unit) {
            if (!asked) {
                asked = true
                ask.launch(Manifest.permission.READ_CALENDAR)
            }
        }
        PanelHeading("Calendar", null, modifier = Modifier.padding(start = 8.dp), first = true)
        PanelNote("The tile shows your next event from this phone's calendar. It is read when you look at it: nothing of it is kept or sent.")
        FilledTonalButton(
            onClick = {
                if (stopsAsking) {
                    leaveFor(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)), "Allow it in Android's settings")
                } else {
                    ask.launch(Manifest.permission.READ_CALENDAR)
                }
            },
            shapes = ButtonDefaults.shapes()
        ) { Text(if (stopsAsking) "Open settings" else "Allow") }
    }

    private companion object {
        const val OPENS = "Open the calendar app"
        const val NO_APP = "This phone has no calendar app to open it"
    }
}

/** An event: its title, then its time and its calendar, whose colour (one of the device's) marks the row. */
@Composable
private fun EventRow(row: CalendarPanelRow, shape: Shape, over: Boolean, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = shape,
        color = if (row.running) scheme.primaryContainer else scheme.surfaceContainerHighest,
        contentColor = if (row.running) scheme.onPrimaryContainer else scheme.onSurface,
        modifier = Modifier.fillMaxWidth().alpha(if (over) OVER_ALPHA else 1f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.width(6.dp).height(36.dp).clip(CircleShape).background(toneFor(row.event.calendar).content))
            Column(Modifier.weight(1f)) {
                Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(row.time, row.calendar).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (row.running) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private const val OVER_ALPHA = 0.6f
