package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.content.Intent
import cloud.wafflecommons.pixelbrainreader.data.daily.DayChecklistSource
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

/** The Today tile (15.1's QT): how many habits and tasks are left. A tap opens [TodayPanelActivity], the list to tick. */
@AndroidEntryPoint
class TodayTileService : LookTileService() {

    @Inject lateinit var checklist: DayChecklistSource

    override val tile = ShadeTile.TODAY

    override fun looks(): Flow<TileLook> =
        checklist.of(LocalDate.now()).map { TileWords.today(name, it.habitsLeft, it.tasksLeft, it.any) }

    override fun onClick() {
        super.onClick()
        if (!elsewhere) unlocked { open(Intent(this, TodayPanelActivity::class.java)) }
    }
}
