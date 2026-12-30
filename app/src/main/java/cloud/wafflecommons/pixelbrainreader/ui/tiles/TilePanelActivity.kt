@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cloud.wafflecommons.pixelbrainreader.BuildConfig
import cloud.wafflecommons.pixelbrainreader.ui.theme.PixelBrainReaderTheme

/**
 * A panel a tile opens over whatever is on screen (15.1's QT), as the Mood widget's sheet opens over the
 * home screen: a see-through window that holds nothing but a sheet, out of the recents. It lasts while it is
 * on screen: a swipe, Back, a tap beside it, Home and the screen turning off all end it. Not exported: only
 * its tile opens it, once the phone is unlocked.
 */
abstract class TilePanelActivity : ComponentActivity() {

    /** What the sheet holds, one under the other. */
    @Composable
    protected abstract fun Content()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
        // What shows behind follows the phone's theme, most likely: the status bar's icons do too.
        val bars = if (resources.configuration.isNightModeActive) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars)
        setContent {
            PixelBrainReaderTheme(fillWindow = false) {
                ModalBottomSheet(
                    onDismissRequest = ::finish,
                    sheetState = rememberBottomSheetState(
                        initialValue = SheetValue.Hidden,
                        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) { Content() }
                }
            }
        }
    }

    /** Left for good (Home, another app, the screen off). A rotation keeps it. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    /** Opens [intent] in the panel's place; [nowhere] is said when the phone has no app for it. */
    protected fun leaveFor(intent: Intent, nowhere: String) {
        try {
            startActivity(intent)
            finish()
        } catch (e: ActivityNotFoundException) {
            Log.w("TilePanel", "Nothing opens it: ${e.javaClass.simpleName}")
            Toast.makeText(applicationContext, nowhere, Toast.LENGTH_SHORT).show()
        }
    }
}

/** The panel's title, its date under it, and the button that opens the whole page. */
@Composable
internal fun PanelTitle(title: String, line: String, icon: ImageVector, opens: String, onOpen: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        PanelHeading(title, line, modifier = Modifier.weight(1f), first = true)
        FilledTonalIconButton(onClick = onOpen, shapes = IconButtonDefaults.shapes()) { Icon(icon, contentDescription = opens) }
    }
}

@Composable
internal fun PanelHeading(title: String, line: String?, modifier: Modifier = Modifier, first: Boolean = false) {
    Column(modifier) {
        Text(
            title,
            style = if (first) MaterialTheme.typography.headlineSmallEmphasized else MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )
        if (line != null) Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PanelNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
    )
}
