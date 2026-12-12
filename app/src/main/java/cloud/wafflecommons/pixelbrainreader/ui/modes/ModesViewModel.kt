package cloud.wafflecommons.pixelbrainreader.ui.modes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyChild
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyException
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodyPreset
import cloud.wafflecommons.pixelbrainreader.data.modes.KeyDate
import cloud.wafflecommons.pixelbrainreader.data.modes.LeavePeriod
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeStyle
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeResolver
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesConfig
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.repository.VaultDiscoveryRepository
import cloud.wafflecommons.pixelbrainreader.data.system.AppClock
import cloud.wafflecommons.pixelbrainreader.data.work.ProjectRepository
import cloud.wafflecommons.pixelbrainreader.data.work.projectDisplayName
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import javax.inject.Inject

/** A key date with the number of days left (0 = today). */
data class KeyDateCountdown(val keyDate: KeyDate, val daysLeft: Long)

/** A project the Perso checklist offers: its root and the name the Projects tab shows. */
data class ProjectChoice(val root: String, val name: String)

@HiltViewModel
class ModesViewModel @Inject constructor(
    private val modesRepository: ModesRepository,
    private val vaultDiscoveryRepository: VaultDiscoveryRepository,
    private val projectRepository: ProjectRepository,
    appClock: AppClock
) : ViewModel() {

    val visibility: StateFlow<Visibility> = modesRepository.visibility
    val config: StateFlow<ModesConfig> = modesRepository.config

    val countdowns: StateFlow<List<KeyDateCountdown>> =
        combine(modesRepository.config, modesRepository.visibility, appClock.today) { cfg, vis, today ->
            ModeResolver.upcomingKeyDates(cfg, today, vis).map { (key, days) -> KeyDateCountdown(key, days) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _folders = MutableStateFlow<List<String>>(emptyList())
    /** Folders that can be marked as work: top-level folders and their direct children. */
    val folders: StateFlow<List<String>> = _folders.asStateFlow()

    fun loadFolders() {
        viewModelScope.launch {
            _folders.value = vaultDiscoveryRepository.getAllFolderPaths()
                .filter { path -> path.count { it == '/' } <= 1 && !path.startsWith(".") }
                .sorted()
        }
    }

    private val _projects = MutableStateFlow<List<ProjectChoice>>(emptyList())
    /** Every project, whatever the mode; the screen leaves out the ones in work folders. */
    val projects: StateFlow<List<ProjectChoice>> = _projects.asStateFlow()

    fun loadProjects() {
        viewModelScope.launch {
            _projects.value = try {
                projectRepository.everyProject().map { ProjectChoice(it.root, projectDisplayName(it.title)) }.sortedBy { it.name.lowercase() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    fun setMode(mode: ContextMode) {
        viewModelScope.launch { modesRepository.setManualMode(mode) }
    }

    fun followSchedule() {
        viewModelScope.launch { modesRepository.clearManualMode() }
    }

    fun setScreenShareSafe(enabled: Boolean) {
        viewModelScope.launch { modesRepository.setScreenShareSafe(enabled) }
    }

    fun toggleWorkFolder(folder: String) = update { cfg ->
        val folders = if (folder in cfg.workFolders) cfg.workFolders - folder else cfg.workFolders + folder
        cfg.copy(workFolders = folders.sorted())
    }

    fun setScheduleEnabled(enabled: Boolean) = update { it.copy(scheduleEnabled = enabled) }

    fun toggleWorkDay(isoDay: Int) = update { cfg ->
        val days = if (isoDay in cfg.workDays) cfg.workDays - isoDay else cfg.workDays + isoDay
        cfg.copy(workDays = days.sorted())
    }

    fun setWorkHours(start: String, end: String) = update { it.copy(workStart = start, workEnd = end) }

    fun setOutsideHoursMode(mode: ContextMode) = update { it.copy(outsideHoursMode = mode) }

    fun setWithChildMode(mode: ContextMode) = update { it.copy(withChildMode = mode) }

    /** The custody calendar's switch; turned on with no child yet, the calendar gets its first one. */
    fun setCustodyEnabled(enabled: Boolean) = update { it.copy(custody = it.custody.switchedTo(enabled)) }

    /** A child of the calendar (13.7), named by the owner; its rhythm is set on its card. */
    fun addChild(name: String) = update { cfg -> cfg.copy(custody = cfg.custody.withNewChild(name.trim().take(ModeAppearance.MAX_LABEL))) }

    /** Removes the child [id] (the last one stays: the switch turns the calendar off). */
    fun removeChild(id: String) = update { cfg -> cfg.copy(custody = cfg.custody.withoutChild(id)) }

    fun setChildName(id: String, name: String) = updateChild(id) { it.copy(name = name.trim().take(ModeAppearance.MAX_LABEL)) }

    /** Every other week: this week the child [arrives] on its handover day, or leaves on it. Sets the rhythm. */
    fun setChildThisWeek(id: String, arrives: Boolean) = updateChild(id) { it.withThisWeek(LocalDate.now(), arrives) }

    fun setChildHandoverDay(id: String, day: DayOfWeek) = updateChild(id) { it.withHandoverDay(day) }

    /** A preset from this week, that week "on"; the owner can change any night afterwards. */
    fun setChildPreset(id: String, preset: CustodyPreset) = updateChild(id) { it.withPreset(preset, LocalDate.now()) }

    /** The cycle's length, 7 to 28 days. */
    fun setChildCycleDays(id: String, days: Int) = updateChild(id) { it.withCycleDays(days) }

    /** The night of cycle day [index] at home or away (the value the page showed, never a flip of the file's). */
    fun setChildNight(id: String, index: Int, home: Boolean) = updateChild(id) { it.withNight(index, home) }

    fun setChildStart(id: String, date: LocalDate) = updateChild(id) { it.withStart(date) }

    /** "HH:mm", or blank for the workday's end. */
    fun setChildHandoverTime(id: String, time: String) = updateChild(id) { it.withHandoverTime(time) }

    fun addCustodyException(id: String, exception: CustodyException) = updateChild(id) { it.withException(exception) }

    fun removeCustodyException(id: String, exception: CustodyException) = updateChild(id) { it.withoutException(exception) }

    fun togglePersonalProject(root: String) = update { cfg ->
        val roots = if (root in cfg.personalProjects) cfg.personalProjects - root else cfg.personalProjects + root
        cfg.copy(personalProjects = roots.sorted())
    }

    /** A blank [ModeStyle] puts the default name and icon back. */
    fun setModeStyle(mode: ContextMode, style: ModeStyle) = update { cfg ->
        val styles = if (style == ModeStyle()) cfg.modeStyles - mode else cfg.modeStyles + (mode to style)
        cfg.copy(modeStyles = styles)
    }

    fun setToolkitName(name: String) = update { cfg ->
        val trimmed = name.trim().take(ModeAppearance.MAX_LABEL)
        cfg.copy(toolkitName = if (trimmed == ModeAppearance.DEFAULT_TOOLKIT) "" else trimmed)
    }

    fun addLeave(leave: LeavePeriod) = update { cfg -> cfg.copy(leavePeriods = (cfg.leavePeriods + leave).sortedBy { it.start }) }

    fun removeLeave(leave: LeavePeriod) = update { cfg -> cfg.copy(leavePeriods = cfg.leavePeriods - leave) }

    fun addKeyDate(keyDate: KeyDate) = update { cfg -> cfg.copy(keyDates = (cfg.keyDates + keyDate).sortedBy { it.date }) }

    fun removeKeyDate(keyDate: KeyDate) = update { cfg -> cfg.copy(keyDates = cfg.keyDates - keyDate) }

    /** Every change of the modes is a vault write: refused on a read-only device (settled decision #18). */
    private fun update(transform: (ModesConfig) -> ModesConfig) {
        if (VaultWriteGate.refuses()) return
        viewModelScope.launch { modesRepository.updateConfig(transform) }
    }

    /** A change of one child, by its id: applied to the file on disk, so a child read from it is the one changed. */
    private fun updateChild(id: String, transform: (CustodyChild) -> CustodyChild) =
        update { cfg -> cfg.copy(custody = cfg.custody.updateChild(id, transform)) }
}
