package cloud.wafflecommons.pixelbrainreader.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.wrapped.Wrapped
import cloud.wafflecommons.pixelbrainreader.data.wrapped.WrappedRepository
import cloud.wafflecommons.pixelbrainreader.ui.components.SegmentedGroup
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodPalette
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodQuadrantTones
import cloud.wafflecommons.pixelbrainreader.ui.theme.NavBarClearance
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.Celebration

/** Life Stats › Your year so far (13.0, X5). */
const val WRAPPED_ROUTE = "wrapped"

/** The year read once when the page opens; nothing is kept once it closes. */
@HiltViewModel
class WrappedViewModel @Inject constructor(
    private val repository: WrappedRepository,
    private val gamificationPreferences: GamificationPreferences,
    private val appClock: AppClock
) : ViewModel() {

    data class Ready(val cards: List<Wrapped.Card>, val faces: MoodEmojiSet)

    private val _state = MutableStateFlow<Ready?>(null)
    val state: StateFlow<Ready?> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val cards = repository.cards(appClock.today.value)
            _state.value = Ready(cards, gamificationPreferences.moodEmojiSetFlow.first())
        }
    }
}

/**
 * What Wrapped shows (13.5, MD18 and the owner's answer 5): screen-share safe leaves out the health
 * cards, the mood, its Mood Meter mix (v14, MM5) and the sleep and steps, as Life Stats hides them.
 * Filtered live, so turning it on while the page is open applies at once. Pure.
 */
internal object WrappedVisibility {
    /** 15.0's EC: screen-share safe ([hidePlaces]) also leaves out the places card, as Daily's header hides them. */
    fun shown(cards: List<Wrapped.Card>, hideHealth: Boolean, hidePlaces: Boolean = false): List<Wrapped.Card> =
        cards.filterNot { card ->
            (hideHealth && (card is Wrapped.Card.Mood || card is Wrapped.Card.MoodQuadrants || card is Wrapped.Card.Body)) ||
                (hidePlaces && card is Wrapped.Card.Places)
        }
}

/** The cards' words that follow a rule, kept apart to be tested. */
internal object WrappedLines {
    /**
     * The Mood Meter card's headline (v14, MM5): "Mostly Calm" only when Calm leads; a tie of two names
     * both, a tie of more says so.
     */
    fun moodMeterHeadline(card: Wrapped.Card.MoodQuadrants): String {
        val leaders = card.leaders
        return when (leaders.size) {
            1 -> "Mostly ${MoodFeelings.label(leaders.single())}"
            2 -> "${MoodFeelings.label(leaders[0])} and ${MoodFeelings.label(leaders[1])}"
            else -> "An even mix"
        }
    }
}

/**
 * PixelBrain Wrapped: one full card per fact, swiped sideways, each in its own Expressive shape
 * and color. The cards come in the order Wrapped lists them; one without data isn't there, nor,
 * under screen-share safe, a health one ([WrappedVisibility]).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WrappedScreen(
    onNavigateBack: () -> Unit,
    viewModel: WrappedViewModel = hiltViewModel(),
    modesViewModel: cloud.wafflecommons.pixelbrainreader.ui.modes.ModesViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val visibility by modesViewModel.visibility.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            cloud.wafflecommons.pixelbrainreader.ui.components.CortexTopAppBar(
                title = "Your year so far",
                icon = Icons.Rounded.Celebration,
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, shapes = IconButtonDefaults.shapes()) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                }
            )
        }
    ) { padding ->
        val ready = state
        if (ready == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    LoadingIndicator()
                    Text("Reading your year…", style = MaterialTheme.typography.bodyLarge)
                }
            }
            return@Scaffold
        }
        // The pager and the dots follow the cards shown: a health card leaves the moment screen-share safe is on.
        val cards = remember(ready.cards, visibility.hideHealth, visibility.screenShareSafe) {
            WrappedVisibility.shown(ready.cards, visibility.hideHealth, hidePlaces = visibility.screenShareSafe)
        }
        val pager = rememberPagerState { cards.size }
        Column(Modifier.padding(padding).fillMaxSize().padding(bottom = NavBarClearance)) {
            HorizontalPager(
                state = pager,
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
                pageSpacing = 16.dp,
                modifier = Modifier.weight(1f)
            ) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // The cap first: after fillMaxSize, the width is already fixed and widthIn can't narrow it.
                    cards.getOrNull(page)?.let { card ->
                        WrappedCard(card, ready.faces, page, Modifier.widthIn(max = 560.dp).fillMaxSize())
                    }
                }
            }
            PageDots(count = cards.size, current = pager.currentPage.coerceAtMost(cards.lastIndex))
        }
    }
}

@Composable
private fun PageDots(count: Int, current: Int) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .semantics { contentDescription = "Card ${current + 1} of $count" }
    ) {
        repeat(count) { index ->
            Box(
                Modifier
                    .size(if (index == current) 10.dp else 8.dp)
                    .background(
                        if (index == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape
                    )
            )
        }
    }
}

/**
 * A card's container and content colors, its shape and icon. [badge] colors the emblem in place of the
 * content's light tint: the Mood Meter card's, in its top quadrant's tone (v14, MM5).
 */
private data class Look(val container: Color, val content: Color, val shape: Shape, val icon: ImageVector, val badge: MoodPalette.Tone? = null)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun lookOf(card: Wrapped.Card, index: Int): Look {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (index % 3) {
        0 -> scheme.primaryContainer to scheme.onPrimaryContainer
        1 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        else -> scheme.secondaryContainer to scheme.onSecondaryContainer
    }
    return when (card) {
        is Wrapped.Card.Opening -> Look(container, content, MaterialShapes.Sunny.toShape(), Icons.Rounded.AutoAwesome)
        is Wrapped.Card.Notes -> Look(container, content, MaterialShapes.Cookie9Sided.toShape(), Icons.Rounded.Description)
        is Wrapped.Card.Tags -> Look(container, content, MaterialShapes.Clover4Leaf.toShape(), Icons.Rounded.Tag)
        is Wrapped.Card.Mood -> Look(container, content, MaterialShapes.Flower.toShape(), Icons.Rounded.Mood)
        // A neutral card: the quadrants' tones are the scheme's containers, so a coloured card would hide the one it shares.
        is Wrapped.Card.MoodQuadrants -> Look(
            scheme.surfaceContainerHigh,
            scheme.onSurface,
            MaterialShapes.PuffyDiamond.toShape(),
            Icons.Rounded.GridView,
            // The leader's tone; a tie has no leader, so the card's own badge.
            badge = card.leaders.singleOrNull()?.let { MoodQuadrantTones.of(it, scheme) }
        )
        is Wrapped.Card.Habits -> Look(container, content, MaterialShapes.Cookie12Sided.toShape(), Icons.Rounded.TaskAlt)
        is Wrapped.Card.Body -> Look(container, content, MaterialShapes.Pill.toShape(), Icons.Rounded.Bedtime)
        is Wrapped.Card.Games -> Look(container, content, MaterialShapes.Gem.toShape(), Icons.Rounded.SportsEsports)
        is Wrapped.Card.Places -> Look(container, content, MaterialShapes.Cookie6Sided.toShape(), Icons.Rounded.Place)
        is Wrapped.Card.Xp -> Look(container, content, MaterialShapes.Burst.toShape(), Icons.Rounded.WorkspacePremium)
        Wrapped.Card.Closing -> Look(scheme.surfaceContainerHighest, scheme.onSurface, MaterialShapes.Cookie4Sided.toShape(), Icons.Rounded.Lock)
    }
}

@Composable
private fun WrappedCard(card: Wrapped.Card, faces: MoodEmojiSet, index: Int, modifier: Modifier) {
    val look = lookOf(card, index)
    Surface(color = look.container, contentColor = look.content, shape = MaterialTheme.shapes.extraLarge, modifier = modifier) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = look.shape,
                color = look.badge?.container ?: look.content.copy(alpha = 0.12f),
                contentColor = look.badge?.content ?: look.content,
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(look.icon, contentDescription = null, modifier = Modifier.size(34.dp)) }
            }
            Spacer(Modifier.height(8.dp))
            when (card) {
                is Wrapped.Card.Opening -> Opening(card)
                is Wrapped.Card.Notes -> Notes(card)
                is Wrapped.Card.Tags -> Tags(card)
                is Wrapped.Card.Mood -> Mood(card, faces)
                is Wrapped.Card.MoodQuadrants -> MoodQuadrants(card)
                is Wrapped.Card.Habits -> Habits(card)
                is Wrapped.Card.Body -> Body(card)
                is Wrapped.Card.Games -> Games(card)
                is Wrapped.Card.Places -> Places(card)
                is Wrapped.Card.Xp -> Xp(card)
                Wrapped.Card.Closing -> Closing()
            }
        }
    }
}

@Composable
private fun Kicker(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@Composable
private fun Big(text: String) = Text(text, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold)

@Composable
private fun Line(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge)

@Composable
private fun Ranked(rows: List<Wrapped.Count>, unit: (Int) -> String) {
    Spacer(Modifier.height(4.dp))
    rows.forEachIndexed { index, row ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${index + 1}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Column(Modifier.weight(1f)) {
                Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(unit(row.count), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private val DAY = DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH)

@Composable
private fun Opening(card: Wrapped.Card.Opening) {
    Kicker("Your ${card.year} so far")
    Big("${card.days} days")
    Line("From January 1 to ${card.to.format(DAY)}. Swipe through what this phone saw.")
}

@Composable
private fun Notes(card: Wrapped.Card.Notes) {
    Kicker("Notes")
    Big(grouped(card.created))
    Line(if (card.created == 1) "note written" else "notes written")
    if (card.edited > 0) Line("and ${grouped(card.edited)} more edited")
    if (card.topFolders.isNotEmpty()) Ranked(card.topFolders) { count -> if (count == 1) "1 note" else "${grouped(count)} notes" }
    if (card.workNotes > 0) Line("Plus ${grouped(card.workNotes)} in your work folders, not named outside Work mode.")
}

@Composable
private fun Tags(card: Wrapped.Card.Tags) {
    Kicker("Your tags")
    Line("The tags on the notes you wrote or edited")
    Ranked(card.top.map { it.copy(name = "#${it.name}") }) { count -> if (count == 1) "1 note" else "${grouped(count)} notes" }
}

@Composable
private fun Mood(card: Wrapped.Card.Mood, faces: MoodEmojiSet) {
    Kicker("Mood")
    Big(faces.forAverage(card.average))
    Line("%.1f out of 5 on average, over %d days with a mood".format(Locale.ENGLISH, card.average, card.days))
    if (card.bestMonth != null && card.bestMonthAverage != null) {
        val month = card.bestMonth.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        Line("Your best month: $month, at %.1f".format(Locale.ENGLISH, card.bestMonthAverage))
    }
}

/**
 * The year on the Mood Meter (v14, MM5): the most common quadrant, how many check-ins have one, then
 * each quadrant's share in its tone (the owner's Q10 and Q15, from the dynamic scheme).
 */
@Composable
private fun MoodQuadrants(card: Wrapped.Card.MoodQuadrants) {
    val scheme = MaterialTheme.colorScheme
    Kicker("Mood Meter")
    Big(WrappedLines.moodMeterHeadline(card))
    Line("${grouped(card.placed)} of ${grouped(card.checkIns)} ${if (card.checkIns == 1) "check-in" else "check-ins"} on the Meter")
    // The mix at a glance, each quadrant as wide as its check-ins. Decorative: the rows below say it in words.
    Row(
        modifier = Modifier.fillMaxWidth().height(12.dp).clip(CircleShape),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        card.shares.filter { it.count > 0 }.forEach { share ->
            Box(
                Modifier
                    .weight(share.count.toFloat())
                    .fillMaxHeight()
                    .background(MoodQuadrantTones.of(share.quadrant, scheme).container)
            )
        }
    }
    SegmentedGroup(Modifier.fillMaxWidth()) {
        card.shares.forEach { share -> QuadrantShareRow(share, MoodQuadrantTones.of(share.quadrant, scheme)) }
    }
}

/** One quadrant's row: its name and check-ins, its share as a whole percent rounded down, in its [tone]; read as one by TalkBack. */
@Composable
private fun QuadrantShareRow(share: Wrapped.QuadrantShare, tone: MoodPalette.Tone) {
    Surface(color = tone.container, contentColor = tone.content, shape = MaterialTheme.shapes.extraSmall, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(MoodFeelings.label(share.quadrant), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(if (share.count == 1) "1 check-in" else "${grouped(share.count)} check-ins", style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                if (share.belowOnePercent) "<1%" else "${share.percent}%",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun Habits(card: Wrapped.Card.Habits) {
    Kicker("Habits")
    Big(grouped(card.checkIns))
    Line(if (card.checkIns == 1) "check-in" else "check-ins, across ${card.habitsKept} habit${if (card.habitsKept == 1) "" else "s"}")
    card.bestStreak?.takeIf { it.count > 1 }?.let { Line("Longest run: ${it.name}, ${it.count} planned days in a row") }
}

@Composable
private fun Body(card: Wrapped.Card.Body) {
    Kicker("Sleep and steps")
    val sleep = card.sleepMinutes?.roundToInt()
    val steps = card.steps?.roundToInt()
    if (sleep != null) {
        Big("${sleep / 60} h ${"%02d".format(Locale.ROOT, sleep % 60)}")
        Line("of sleep a night on average, over ${grouped(card.nights)} nights")
        if (steps != null) Line("${grouped(steps)} steps a day on average, over ${grouped(card.stepDays)} days")
    } else if (steps != null) {
        Big(grouped(steps))
        Line("steps a day on average, over ${grouped(card.stepDays)} days")
    }
    card.bestSteps?.let { (date, best) -> Line("Your best day: ${grouped(best)} steps on ${date.format(DAY)}") }
}

@Composable
private fun Games(card: Wrapped.Card.Games) {
    Kicker("Games")
    Big(hours(card.minutes))
    Line("played, in ${grouped(card.sessions)} session${if (card.sessions == 1) "" else "s"}")
    card.top?.let { Line("Most played: ${it.name}, ${hours(it.count)}") }
}

@Composable
private fun Places(card: Wrapped.Card.Places) {
    Kicker("Places")
    Big(grouped(card.cities))
    Line("${if (card.cities == 1) "city" else "cities"}, on the ${grouped(card.days)} day${if (card.days == 1) "" else "s"} you wrote on Daily away from home")
    Ranked(card.top) { count -> if (count == 1) "1 day" else "${grouped(count)} days" }
}

@Composable
private fun Xp(card: Wrapped.Card.Xp) {
    Kicker("Experience")
    Big("Level ${card.level}")
    Line(listOf(card.className, "${grouped(card.total)} XP in all").filter { it.isNotBlank() }.joinToString(" · "))
}

@Composable
private fun Closing() {
    Kicker("Kept on this phone")
    Line("None of this was written to your vault or sent anywhere: it was read for these cards, then let go.")
}

private fun grouped(value: Int): String = "%,d".format(Locale.ENGLISH, value)

private fun hours(minutes: Int): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${"%02d".format(Locale.ROOT, minutes % 60)}"
