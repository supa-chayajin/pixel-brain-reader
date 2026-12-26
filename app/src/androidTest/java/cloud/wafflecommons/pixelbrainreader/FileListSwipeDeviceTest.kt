package cloud.wafflecommons.pixelbrainreader

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.remote.model.GithubFileDto
import cloud.wafflecommons.pixelbrainreader.ui.main.FileListPane
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The file list's swipe on a device (13.6, SM2): it acts through `onDismiss` now, once per swipe,
 * and the row slides back. Toward the end opens Rename or Move; toward the start asks to delete
 * (MainScreen confirms). Draws the list alone with a made-up note: no vault, no app state is
 * touched, and the read-only gate is never flipped. Emulator only.
 */
@RunWith(AndroidJUnit4::class)
class FileListSwipeDeviceTest {

    @get:Rule
    val compose = createComposeRule()

    private var deletes = 0

    @Before
    fun writingDevice() {
        // A read-only device turns the swipe off: nothing to check there. A second device keeps it for a note.
        assumeTrue(VaultWriteGate.allowsNote("00_Inbox/$NAME"))
    }

    @Test
    fun towardTheEndOpensRenameOrMove() {
        showList()

        swipeAcross(towardEnd = true)
        compose.waitForIdle()

        compose.onNodeWithText("Rename or Move").assertIsDisplayed()
        assertEquals(0, deletes)
    }

    @Test
    fun towardTheStartAsksOncePerSwipeAndTheRowComesBack() {
        showList()

        swipeAcross(towardEnd = false)
        compose.waitForIdle()
        assertEquals(1, deletes)

        swipeAcross(towardEnd = false)
        compose.waitForIdle()
        assertEquals(2, deletes)
        compose.onNodeWithText(NAME).assertIsDisplayed()
    }

    private fun showList() {
        compose.setContent {
            MaterialTheme {
                FileListPane(
                    files = listOf(GithubFileDto(name = NAME, path = "00_Inbox/$NAME", type = "file", downloadUrl = null)),
                    isLoading = false,
                    isRefreshing = false,
                    error = null,
                    currentPath = "00_Inbox",
                    showMenuIcon = false,
                    onFileClick = {},
                    onFolderClick = {},
                    onNavigateUp = {},
                    onMenuClick = {},
                    onRefresh = {},
                    onCreateFile = {},
                    onRenameFile = { _, _ -> },
                    onDeleteFile = { deletes++ },
                    onAnalyzeFolder = {}
                )
            }
        }
    }

    /** Across the row, from a tenth of the width to nine tenths (or back), in 200 ms. */
    private fun swipeAcross(towardEnd: Boolean) {
        val y = compose.onNodeWithText(NAME).fetchSemanticsNode().boundsInRoot.center.y
        compose.onRoot().performTouchInput {
            val near = width * 0.1f
            val far = width * 0.9f
            swipe(
                start = Offset(if (towardEnd) near else far, y),
                end = Offset(if (towardEnd) far else near, y),
                durationMillis = 200
            )
        }
    }

    private companion object {
        const val NAME = "Alpha.md"
    }
}
