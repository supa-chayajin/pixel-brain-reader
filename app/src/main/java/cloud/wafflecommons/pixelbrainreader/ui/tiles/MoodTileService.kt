package cloud.wafflecommons.pixelbrainreader.ui.tiles

import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.ui.mood.WidgetCheckInActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import javax.inject.Inject

/**
 * The Mood tile (15.1's QT): the day's last check-in, its time alone on the locked phone and while the
 * screen is shared. A tap opens the Mood widget's sheet on its faces ([WidgetCheckInActivity]): the one
 * tapped is saved at once, then the rest is offered.
 */
@AndroidEntryPoint
class MoodTileService : LookTileService() {

    @Inject lateinit var moods: MoodRepository

    @Inject lateinit var faces: GamificationPreferences

    @Inject lateinit var modes: ModesRepository

    override val tile = ShadeTile.MOOD

    override fun looks(): Flow<TileLook> =
        combine(moods.getDailyMood(LocalDate.now()), faces.moodScoreWordsFlow, modes.visibility) { today, words, _ ->
            TileWords.mood(name, today?.entries.orEmpty(), words, hidden = isLocked || modes.currentVisibility().screenShareSafe)
        }

    override fun onClick() {
        super.onClick()
        if (!elsewhere) unlocked { open(WidgetCheckInActivity.facesIntent(this)) }
    }
}
