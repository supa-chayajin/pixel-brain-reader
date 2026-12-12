package cloud.wafflecommons.pixelbrainreader.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodApp
import cloud.wafflecommons.pixelbrainreader.wear.mood.MoodViewModel
import kotlinx.coroutines.launch

/**
 * The watch app (v14, WO3): it opens on the Mood screen, from its face page (the owner's Q36: 14.0's
 * app is the Mood screen; its other screens come with 14.1). Its start says hello to the phone (once
 * a process) and sends what the outbox holds. It reads nothing from its intent: a check-in only ever
 * comes from a face tapped here or on the tile.
 */
class MainActivity : ComponentActivity() {

    private val model: MoodViewModel by viewModels { MoodViewModel.factory((application as WearApp).graph) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as WearApp).graph
        graph.scope.launch { graph.link.onAppStart() }
        setContent { MoodApp(model, onDone = ::finish) }
    }

    override fun onStop() {
        super.onStop()
        model.leave()
    }
}
