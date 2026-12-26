package cloud.wafflecommons.pixelbrainreader.ui.utils

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Work that finishes once started, whether its page is still open or closed meanwhile (15.0). */
@OptIn(ExperimentalCoroutinesApi::class)
class ToTheEndTest {

    private class Page : ViewModel() {
        val answer = CompletableDeferred<Unit>()

        /** Whether the page was open when its work ended; null until then. */
        var openAtTheEnd: Boolean? = null

        fun work(): Job = launchToTheEnd {
            answer.await()
            openAtTheEnd = pageOpen
        }
    }

    private val store = ViewModelStore()
    private val page = Page().also { store.put("page", it) }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        page.answer.complete(Unit)
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `the page still open sees the end`() {
        val job = page.work()
        assertNull(page.openAtTheEnd)

        page.answer.complete(Unit)

        assertTrue(job.isCompleted)
        assertEquals(true, page.openAtTheEnd)
    }

    @Test
    fun `the page closed meanwhile, the work still ends`() {
        val job = page.work()
        store.clear()
        assertNull(page.openAtTheEnd)

        page.answer.complete(Unit)

        assertTrue(job.isCompleted)
        assertEquals(false, page.openAtTheEnd)
    }
}
