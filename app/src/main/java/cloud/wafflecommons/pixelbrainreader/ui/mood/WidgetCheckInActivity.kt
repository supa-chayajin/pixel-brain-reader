package cloud.wafflecommons.pixelbrainreader.ui.mood

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cloud.wafflecommons.pixelbrainreader.BuildConfig
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSet
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagRepository
import cloud.wafflecommons.pixelbrainreader.ui.theme.PixelBrainReaderTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import javax.inject.Inject

/**
 * The Mood widget's check-in (15.0; the owner's answers of 2026-12-26): a face tapped on the widget
 * opens the app's own check-in sheet over the home screen, on its energy page, the face already saved
 * ([WidgetCheckInViewModel]). The window is see-through and holds nothing but the sheet, out of the
 * recents, and it lasts while it's on screen: Save, a swipe, Back, a tap beside the sheet, the Home
 * gesture and the screen turning off all end it, and what was picked is kept. The Mood tile (15.1's QT)
 * opens the same sheet over whatever is on screen, on its faces: the one tapped there is saved at once.
 * Not exported: only the widget and the tile open it.
 */
@AndroidEntryPoint
class WidgetCheckInActivity : ComponentActivity() {

    private val checkIn: WidgetCheckInViewModel by viewModels()

    /** What the sheet draws with: the tags, the faces and the day, as Daily's sheet reads them. */
    private val looks: MoodViewModel by viewModels()

    @Inject
    lateinit var moodTags: dagger.Lazy<MoodTagRepository>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
        val score = scoreOf(intent.action)
        if (score == null && intent.action != ACTION_FACES) {
            finish()
            return
        }
        if (VaultWriteGate.readOnly) {
            // The widget draws no tap there: one from before this device changed its role.
            say(VaultWriteGate.refusalMessage)
            finish()
            return
        }
        if (savedInstanceState == null) checkIn.open(score)
        if (checkIn.opened == null) {
            // Brought back by the system without its check-in: there is nothing to complete.
            finish()
            return
        }
        // Over the home screen as it is; over any other, as the phone's theme most likely draws it.
        val darkIcons = if (score != null) homeHasDarkIcons() else !resources.configuration.isNightModeActive
        val icons = if (darkIcons) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = icons)
        setContent {
            PixelBrainReaderTheme(fillWindow = false) { Sheet(score, darkIcons) }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Sheet(score: Int?, darkIcons: Boolean) {
        val tags by looks.availableTags.collectAsStateWithLifecycle()
        val book by looks.tagBook.collectAsStateWithLifecycle()
        val emojiSet by looks.emojiSet.collectAsStateWithLifecycle()
        val words by looks.scoreWords.collectAsStateWithLifecycle()
        val today by looks.today.collectAsStateWithLifecycle()
        val meterWords by remember { moodTags.get().meterWords }.collectAsStateWithLifecycle()
        val at by checkIn.at.collectAsStateWithLifecycle()
        val failed by checkIn.failed.collectAsStateWithLifecycle()
        LaunchedEffect(failed) {
            // Already leaving: the check-in's own end says it.
            if (failed && !isFinishing) {
                say("Couldn't save the check-in")
                finish()
            }
        }
        // The second half of a double tap on a face lands beside the sheet that just opened: it doesn't close it.
        var settled by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(DOUBLE_TAP_MS)
            settled = true
        }
        CompositionLocalProvider(LocalMeterWords provides meterWords) {
            MoodCheckInSheet(
                tags = tags,
                book = book,
                emojiSet = emojiSet,
                words = words,
                today = today,
                onSave = checkIn::picked,
                onDismiss = ::close,
                initialScore = score,
                loggedAt = at ?: checkIn.opened,
                onDraft = checkIn::picked,
                // Nothing to delete before a face is picked.
                onDelete = if (at == null) {
                    null
                } else {
                    {
                        checkIn.delete(sayer())
                        finish()
                    }
                },
                properties = ModalBottomSheetProperties(
                    isAppearanceLightStatusBars = darkIcons,
                    isAppearanceLightNavigationBars = !isSystemInDarkTheme(),
                    shouldDismissOnClickOutside = settled
                )
            )
        }
    }

    /** Left for good (Home, another app, the screen off): the sheet ends as if it was swiped away. A rotation keeps it. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) close()
    }

    /** Ends the sheet: what it holds goes into the check-in (once: a later end does nothing). */
    private fun close() {
        checkIn.end(sayer())
        finish()
    }

    /**
     * Whether the status bar's icons are dark on the home screen: the launcher asks the wallpaper. The
     * home screen shows behind the sheet, so they stay as they are.
     */
    private fun homeHasDarkIcons(): Boolean {
        val colors = try {
            WallpaperManager.getInstance(this).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        } catch (e: RuntimeException) {
            null
        }
        return colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
    }

    private fun say(line: String) = sayer()(line)

    /** Says a line over whatever is on screen; it holds the app's context alone, since it outlives this activity. */
    private fun sayer(): (String) -> Unit {
        val app = applicationContext
        return { line -> Toast.makeText(app, line, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        /** The face is in the action, so each of the widget's five taps is an intent of its own. */
        private const val ACTION_CHECK_IN = "cloud.wafflecommons.pixelbrainreader.action.WIDGET_CHECK_IN."

        private const val ACTION_FACES = "cloud.wafflecommons.pixelbrainreader.action.TILE_CHECK_IN"

        private const val DOUBLE_TAP_MS = 600L

        /** The widget's tap on the face of [score] (1 to 5). */
        fun intent(context: Context, score: Int): Intent =
            Intent(context, WidgetCheckInActivity::class.java)
                .setAction(ACTION_CHECK_IN + score)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** The Mood tile's tap: the sheet on its faces. */
        fun facesIntent(context: Context): Intent =
            Intent(context, WidgetCheckInActivity::class.java)
                .setAction(ACTION_FACES)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** The face [action] names; null for anything but one of the widget's five. */
        internal fun scoreOf(action: String?): Int? =
            action?.takeIf { it.startsWith(ACTION_CHECK_IN) }
                ?.removePrefix(ACTION_CHECK_IN)
                ?.toIntOrNull()
                ?.takeIf { it in 1..MoodEmojiSet.SCORES }
    }
}
