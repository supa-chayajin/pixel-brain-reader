package cloud.wafflecommons.pixelbrainreader.ui.utils

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs [block] to its end once started, even when its page closes meanwhile. A tap on another tab closes
 * what was opened over Daily (15.0): a report half written, or a conflict half resolved, went with it.
 * [pageOpen] says whether the page is still there to show what came of it.
 */
internal fun ViewModel.launchToTheEnd(block: suspend CoroutineScope.() -> Unit): Job =
    viewModelScope.launch { withContext(NonCancellable, block) }

/** False once this ViewModel's page has closed for good. */
internal val ViewModel.pageOpen: Boolean get() = viewModelScope.isActive

/** Says a line over whatever is on screen, for work that outlives its page: it holds the app's context alone. */
@Composable
internal fun rememberSay(): (String) -> Unit {
    val app = LocalContext.current.applicationContext
    return remember(app) { { line -> Toast.makeText(app, line, Toast.LENGTH_LONG).show() } }
}
