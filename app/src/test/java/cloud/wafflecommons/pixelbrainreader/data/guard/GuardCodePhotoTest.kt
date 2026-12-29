package cloud.wafflecommons.pixelbrainreader.data.guard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The photo of the phone's code, as a file: what the guard's page keeps and deletes (15.1's QC). */
class GuardCodePhotoTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `the page's start keeps a photo just taken and deletes one left behind`() {
        val photo = GuardCodePhoto.prepare(temp.root)
        photo.writeText("the camera's photo")
        val taken = photo.lastModified()

        GuardCodePhoto.discardLeftBehind(temp.root, nowMillis = taken + 2 * 60_000)
        assertTrue("Android closed the app while the camera was in front", photo.isFile)

        GuardCodePhoto.discardLeftBehind(temp.root, nowMillis = taken + 11 * 60_000)
        assertFalse("left by a read that never ended", photo.exists())
        GuardCodePhoto.discardLeftBehind(temp.root) // nothing there
    }

    @Test
    fun `a new photo's place is empty, and a read deletes its photo`() {
        GuardCodePhoto.prepare(temp.root).writeText("an older photo")

        val photo = GuardCodePhoto.prepare(temp.root)
        assertFalse(photo.exists())
        assertTrue("the camera app finds its folder", photo.parentFile?.isDirectory == true)

        photo.writeText("the camera's photo")
        GuardCodePhoto.discard(temp.root)
        assertFalse(photo.exists())
    }
}
