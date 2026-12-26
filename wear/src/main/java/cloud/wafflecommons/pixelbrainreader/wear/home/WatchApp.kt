package cloud.wafflecommons.pixelbrainreader.wear.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PagerScaffoldDefaults
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodFacePage
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodFlow
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodPages
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodStep
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodViewModel
import cloud.wafflecommons.pixelbrainreader.wear.mood.WatchTheme
import cloud.wafflecommons.pixelbrainreader.wear.session.SessionLook
import cloud.wafflecommons.pixelbrainreader.wear.session.SessionPage
import cloud.wafflecommons.pixelbrainreader.wear.tile.MoodTileLook
import cloud.wafflecommons.pixelbrainreader.wear.today.HabitNumberPage
import cloud.wafflecommons.pixelbrainreader.wear.today.TodayActions
import cloud.wafflecommons.pixelbrainreader.wear.today.TodayLook
import cloud.wafflecommons.pixelbrainreader.wear.today.TodayPage
import kotlinx.coroutines.launch

/**
 * The watch app (14.1, WO5; the owner's Q52): Today · Mood · Session side by side, the page dots at
 * the bottom (as it opens and while paging), opening on [startPage]. A swipe from Today's left edge leaves (the system's). A check-in
 * started on the Mood page takes the screen with its steps, and the pager comes back on the Mood page
 * once it ends (Save, or a swipe back from its first step); a habit's number page does the same.
 */
@Composable
fun WatchApp(home: HomeViewModel, mood: MoodViewModel, startPage: WatchPage) {
    WatchTheme {
        AppScaffold {
            val inputs by home.inputs.collectAsStateWithLifecycle()
            val notKept by home.tapNotKept.collectAsStateWithLifecycle()
            val draft by mood.draft.collectAsStateWithLifecycle()
            val vocabulary by mood.vocabulary.collectAsStateWithLifecycle()
            val glance = rememberGlance(inputs)
            // Above the pages, so the page shown survives a check-in or a number page.
            val pagerState = rememberPagerState(initialPage = startPage.ordinal) { WatchPage.entries.size }
            val scope = rememberCoroutineScope()
            var numberOf by rememberSaveable { mutableStateOf<String?>(null) }
            val today = remember(glance) { TodayLook.of(glance) }
            val numberHabit = numberOf?.let { id -> today.habits.firstOrNull { it.id == id } }
            val number = numberHabit?.number?.takeIf { numberHabit.tappable }

            when {
                MoodFlow.shown(draft, vocabulary) != MoodStep.FACE -> MoodPages(mood, onFirstBack = mood::finish, onSaved = mood::finish)
                numberOf != null && numberHabit != null && number != null -> HabitNumberPage(
                    title = numberHabit.title,
                    number = number,
                    onSave = { value ->
                        home.setHabitValue(numberHabit.id, value)
                        numberOf = null
                    },
                    onClose = { numberOf = null }
                )
                else -> {
                    // A number page whose habit went (another day, no longer measurable, read-only) closes.
                    if (numberOf != null) LaunchedEffect(Unit) { numberOf = null }
                    // The dots show as the app opens and while paging, then fade: a page's last line never stays under them.
                    HorizontalPagerScaffold(pagerState = pagerState, pageIndicatorAnimationSpec = PagerScaffoldDefaults.FadeOutAnimationSpec) {
                        HorizontalPager(
                            state = pagerState,
                            flingBehavior = PagerDefaults.snapFlingBehavior(
                                state = pagerState,
                                maxFlingPages = 1,
                                snapPositionalThreshold = PagerScaffoldDefaults.HighSnapPositionalThreshold,
                                snapAnimationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                            ),
                            // The crown scrolls the page's list.
                            rotaryScrollableBehavior = null
                        ) { page ->
                            AnimatedPage(pageIndex = page, pagerState = pagerState) {
                                when (WatchPage.entries[page]) {
                                    WatchPage.TODAY -> TodayPage(
                                        look = today,
                                        notKept = notKept,
                                        actions = TodayActions(
                                            tickTask = home::tickTask,
                                            tickHabit = home::tickHabit,
                                            openNumber = { numberOf = it },
                                            openMood = { scope.launch { pagerState.animateScrollToPage(WatchPage.MOOD.ordinal) } }
                                        )
                                    )
                                    WatchPage.MOOD -> {
                                        val last = remember(glance) { MoodTileLook.of(glance) }
                                        MoodFacePage(mood, last.bottom, last.bottomDescription, last.waiting)
                                    }
                                    WatchPage.SESSION -> SessionPage(remember(glance) { SessionLook.of(glance) }, notKept, home::tap)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
