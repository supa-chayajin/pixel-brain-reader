package cloud.wafflecommons.pixelbrainreader.ui.settings

import cloud.wafflecommons.pixelbrainreader.data.device.DeviceKind
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.remote.PendingFile
import cloud.wafflecommons.pixelbrainreader.data.sync.ChangedFilesRepository
import cloud.wafflecommons.pixelbrainreader.data.sync.PushNowOutcome
import cloud.wafflecommons.pixelbrainreader.ui.cancelAndAwait
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/**
 * Settings › Changed files (13.6, WM4): after a refused push the page asks for a sync, made on Daily. Coming
 * back to it, through the tabs or Back, used to show the list it read before that sync (15.0's emulator check).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChangedFilesViewModelTest {

    private var viewModel: ChangedFilesViewModel? = null
    private val repository = mockk<ChangedFilesRepository>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        VaultWriteGate.readOnly = false
    }

    @After
    fun tearDown() {
        viewModel?.cancelAndAwait()
        Dispatchers.resetMain()
        VaultWriteGate.follow(DeviceKind.PHONE)
    }

    private fun viewModel() =
        ChangedFilesViewModel(repository, mockk<ModesRepository>(relaxed = true)).also { viewModel = it }

    private fun file(path: String) = PendingFile(path, PendingFile.Kind.ADDED, savedAt = 0L)

    @Test
    fun `the first showing reads nothing more than the opening did`() {
        coEvery { repository.files() } returns listOf(file("10_Journal/2026-12-19.md"))
        val vm = viewModel()

        vm.onShown()

        coVerify(exactly = 1) { repository.files() }
        assertEquals(listOf(file("10_Journal/2026-12-19.md")), vm.state.value.files)
    }

    @Test
    fun `coming back to the page after a sync reads the list again`() {
        coEvery { repository.files() } returnsMany listOf(
            listOf(file("10_Journal/2026-12-19.md"), file("10_Journal/data/health/metrics/2026-12-19.json")),
            emptyList()
        )
        val vm = viewModel()

        vm.onShown()
        vm.onShown() // back from Daily, where the sync pushed both files

        coVerify(exactly = 2) { repository.files() }
        assertEquals(emptyList<PendingFile>(), vm.state.value.files)
    }

    @Test
    fun `a return while Push now runs reads nothing, and the push's own read ends it`() {
        val pushed = CompletableDeferred<PushNowOutcome>()
        coEvery { repository.files() } returnsMany listOf(listOf(file("a.md")), emptyList())
        coEvery { repository.pushNow() } coAnswers { pushed.await() }
        val vm = viewModel()
        vm.onShown()

        vm.pushNow()
        vm.onShown() // the owner leaves and comes back while the push runs
        coVerify(exactly = 1) { repository.files() }

        pushed.complete(PushNowOutcome.PUSHED)
        coVerify(exactly = 2) { repository.files() }
        assertEquals(emptyList<PendingFile>(), vm.state.value.files)
        assertEquals(PushNowOutcome.PUSHED, vm.state.value.outcome)
        assertFalse(vm.state.value.pushing)
    }

    @Test
    fun `a second device's Push now pushes, as the phone's does (15_0's SD3)`() {
        VaultWriteGate.follow(DeviceKind.SECOND)
        coEvery { repository.files() } returnsMany listOf(listOf(file("00_Inbox/Capture.md")), emptyList())
        coEvery { repository.pushNow() } returns PushNowOutcome.PUSHED
        val vm = viewModel()

        vm.pushNow()

        coVerify(exactly = 1) { repository.pushNow() }
        assertEquals(PushNowOutcome.PUSHED, vm.state.value.outcome)
    }

    @Test
    fun `the read-only device's Push now does nothing`() {
        VaultWriteGate.follow(DeviceKind.READ_ONLY)
        coEvery { repository.files() } returns emptyList()
        val vm = viewModel()

        vm.pushNow()

        coVerify(exactly = 0) { repository.pushNow() }
        assertEquals(null, vm.state.value.outcome)
    }

    @Test
    fun `a list read before Push now never lands after the one read after it`() {
        val early = CompletableDeferred<List<PendingFile>?>()
        var reads = 0
        coEvery { repository.files() } coAnswers { if (++reads == 1) early.await() else emptyList() }
        coEvery { repository.pushNow() } returns PushNowOutcome.PUSHED
        val vm = viewModel() // its first read waits

        vm.pushNow()
        early.complete(listOf(file("a.md"))) // the first read's answer arrives late

        assertEquals(emptyList<PendingFile>(), vm.state.value.files)
    }
}
