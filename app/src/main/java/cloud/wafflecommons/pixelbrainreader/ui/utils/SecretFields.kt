package cloud.wafflecommons.pixelbrainreader.ui.utils

import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.semantics

/**
 * A field no password manager fills or offers to save (15.1). Android's offers each masked field once its page is
 * done with it: one tap, and a key the app says it keeps on this phone is in the owner's Google account. The field
 * beside a secret takes it too, or it's offered as the name that goes with it.
 */
fun Modifier.notForPasswordManagers(): Modifier = semantics { contentDataType = ContentDataType.None }
