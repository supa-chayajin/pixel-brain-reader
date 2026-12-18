package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeText
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchCheckIn
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchLimits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMeeting
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeStyle
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModes
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoodToday
import cloud.wafflecommons.pixelbrainreader.bridge.WatchNextAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchQuadrant
import cloud.wafflecommons.pixelbrainreader.bridge.WatchRecoveryKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchSessions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTagGroup
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTask
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import cloud.wafflecommons.pixelbrainreader.bridge.WatchVitals
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWord
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWork
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusSession
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionGuard
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.data.games.SessionCheck
import cloud.wafflecommons.pixelbrainreader.data.health.DailyHealthMetrics
import cloud.wafflecommons.pixelbrainreader.data.health.RecoveryStatus
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.meetings.MeetingPrep
import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.model.HabitLogEntry
import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import cloud.wafflecommons.pixelbrainreader.data.model.HabitType
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.CustodySchedule
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeBlocks
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodFeelings
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeter
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodRows
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodTagCategories
import cloud.wafflecommons.pixelbrainreader.domain.lifeos.HabitScheduler
import cloud.wafflecommons.pixelbrainreader.domain.lifeos.HabitValues
import java.time.LocalDate
import java.time.ZoneId

/** The three modes under the bridge's keys ([WatchModeKeys]). */
object WearModes {
    fun keyOf(mode: ContextMode): String = when (mode) {
        ContextMode.WORK -> WatchModeKeys.WORK
        ContextMode.PERSONAL -> WatchModeKeys.PERSONAL
        ContextMode.OFF -> WatchModeKeys.OFF
    }

    fun modeOf(key: String?): ContextMode? = when (key) {
        WatchModeKeys.WORK -> ContextMode.WORK
        WatchModeKeys.PERSONAL -> ContextMode.PERSONAL
        WatchModeKeys.OFF -> ContextMode.OFF
        else -> null
    }
}

/**
 * One of today's scheduled habits, as the Habits widget lists it; a measurable one with a target says
 * it, its unit and today's [value] (14.1).
 */
data class WatchHabitRow(
    val id: String,
    val title: String,
    val done: Boolean,
    val automatic: Boolean,
    val target: Double? = null,
    val unit: String = "",
    val value: Double = 0.0
)

/** What the mood part is made of: the device's faces and words, the tag book and its uses, today's check-ins. */
data class WatchMoodInputs(
    val faces: List<String> = emptyList(),
    val words: List<String> = emptyList(),
    /** The tag book's tags, in its order. */
    val tags: List<String> = emptyList(),
    /** Each tag's check-ins ever (`MoodTagUsage.byTag`). */
    val tagUses: Map<String, Int> = emptyMap(),
    /** Each tag's category, as the Mood pages show it (`MoodTagCategories.of`). */
    val tagCategories: Map<String, MoodTagCategory> = emptyMap(),
    val today: List<MoodEntry> = emptyList(),
    /** The Mood Meter's words as the owner set them (15.0's MW): the watch offers the phone's. */
    val meterWords: MeterWords = MeterWords.BUILT_IN
)

/** The sessions: the running focus and game ones, the game's title, "Still playing?", the game a start begins. */
data class WatchSessionInputs(
    val focus: FocusSession? = null,
    val game: RunningGame? = null,
    val gameTitle: String? = null,
    val check: SessionCheck? = null,
    val nextGame: String? = null,
    /** [nextGame]'s page (14.1, Q50): only its key ([WatchGameKeys]) travels. */
    val nextGamePage: String? = null
)

/** The Work glances' sources: today's timeline and the top project's next action (its name and line). */
data class WatchWorkInputs(
    val timeline: List<TimelineEntryEntity> = emptyList(),
    val project: String? = null,
    val nextAction: String? = null
)

/** The vitals' sources: today's metrics as the vault holds them, a sleep habit's minutes, last night's verdict. */
data class WatchHealthInputs(
    val metrics: DailyHealthMetrics? = null,
    val sleepFromHabit: Long? = null,
    val recovery: String? = null,
    /** Last night's verdict as a status (14.1, Q49): its key on the watch. */
    val recoveryStatus: RecoveryStatus? = null,
    /** When today's metrics were last written on this phone (`HealthMetricsRepository.writtenAt`). */
    val measuredAt: Long? = null
)

/** What the phone knows at one moment ([WatchStateSource]); [WatchStateBuilder] turns it into the watch's state. */
data class WatchStateInputs(
    val day: LocalDate,
    val now: Long,
    val zone: ZoneId,
    val readOnly: Boolean,
    val visibility: Visibility,
    /** The phone app's version code (`BuildConfig.VERSION_CODE`): the watch sends a 14.1 kind only to a 14.1 phone. */
    val phoneVersionCode: Long = 0L,
    /** When the mode changes next on its own (`ModesRepository.nextChangeMillis`); null when nothing is due. */
    val modeUntil: Long? = null,
    /** Today's board, in its order (open ones first, by time). */
    val tasks: List<DailyTaskEntity> = emptyList(),
    /** Today's scheduled habits, in the owner's order ([WatchStateBuilder.habitRows]). */
    val habits: List<WatchHabitRow> = emptyList(),
    val mood: WatchMoodInputs = WatchMoodInputs(),
    val sessions: WatchSessionInputs = WatchSessionInputs(),
    /** Read only while the Work glances can show; null otherwise, or when it couldn't be read. */
    val work: WatchWorkInputs? = null,
    /** Read only while health can show; null otherwise, or when it couldn't be read. */
    val health: WatchHealthInputs? = null,
    /** The prompts the phone keeps for the watch (14.1, WO7), as [WatchPromptStore] holds them. */
    val prompts: List<KeptPrompt> = emptyList()
)

/**
 * The watch's state (v14, WO2), pure: what the phone reads, cut to what the watch shows, under
 * RFC-010 §4's privacy rules. Never the private journal, People, a note's content, a check-in's
 * note or the child's name; the Work glances in Work mode only (never under screen-share safe); the
 * vitals and today's check-ins never under screen-share safe. Each list capped ([WatchLimits]), each
 * text on one line.
 */
object WatchStateBuilder {

    /** The state, stamped 0: the publisher stamps the moment it sends it. */
    fun build(inputs: WatchStateInputs): WatchState {
        val visibility = inputs.visibility
        return WatchState(
            publishedAt = 0L,
            phoneVersionCode = inputs.phoneVersionCode,
            day = inputs.day.toString(),
            readOnly = inputs.readOnly,
            mode = modes(visibility, inputs.modeUntil),
            tasks = tasks(inputs.tasks),
            habits = habits(inputs.habits),
            mood = mood(inputs.mood, hideToday = visibility.hideHealth),
            sessions = sessions(inputs.sessions, visibility),
            work = if (visibility.workContextHidden) null else work(inputs.work ?: WatchWorkInputs(), inputs.day, inputs.zone, inputs.now),
            vitals = if (visibility.hideHealth) null else vitals(inputs.health ?: WatchHealthInputs()),
            // A read-only phone posts none of them (settled decision #18).
            prompts = if (inputs.readOnly) emptyList() else WatchPromptRules.forState(inputs.prompts, visibility, inputs.now)
        )
    }

    /**
     * Today's scheduled habits as the Habits widget reads them: not archived, in the owner's order,
     * scheduled on [day] ([HabitScheduler], the last completion from this year's and last year's logs),
     * done by [completion] (`HabitRepository.calculateCompletion`), automatic when Health Connect fills it.
     */
    fun habitRows(
        configs: List<HabitConfig>,
        logs: Map<String, List<HabitLogEntry>>,
        previousYear: Map<String, List<HabitLogEntry>>,
        custody: CustodySchedule?,
        day: LocalDate,
        completion: (value: Double, target: Double, type: HabitType) -> Boolean
    ): List<WatchHabitRow> {
        val dayKey = day.toString()
        return configs.filter { !it.archived }.sortedBy { it.sortOrder }.mapNotNull { habit ->
            val ownLogs = logs[habit.id].orEmpty()
            val lastCompleted = (ownLogs + previousYear[habit.id].orEmpty()).asSequence()
                .filter { it.status == HabitStatus.COMPLETED }
                .mapNotNull { dateOf(it.date) }
                .maxOrNull()
            if (!HabitScheduler.isScheduledOn(habit, day, lastCompleted, custody)) return@mapNotNull null
            val todayLog = ownLogs.find { it.date == dayKey }
            // A number to count to: the Habits screen's measurable habits with a target.
            val counted = habit.type == HabitType.MEASURABLE && habit.targetValue > 0.0
            WatchHabitRow(
                id = habit.id,
                title = habit.title,
                done = todayLog != null && completion(todayLog.value, habit.targetValue, habit.type),
                automatic = !habit.autoSource.isNullOrBlank(),
                target = if (counted) habit.targetValue else null,
                unit = if (counted) habit.unit else "",
                value = if (counted) todayLog?.value ?: 0.0 else 0.0
            )
        }
    }

    /**
     * Today's sleep from a habit named "sleep" or "sommeil" (its value in hours), as the Health widget
     * reads it before the metrics; null without one.
     */
    fun sleepFromHabit(logs: Map<String, List<HabitLogEntry>>, day: LocalDate): Long? {
        val dayKey = day.toString()
        return logs.filterKeys { it.equals("sleep", ignoreCase = true) || it.equals("sommeil", ignoreCase = true) }
            .values.flatten()
            .find { it.date == dayKey && it.value > 0 }
            ?.let { (it.value * MINUTES_PER_HOUR).toLong() }
    }

    /** The [WatchLimits.TAGS] most used tags, most used first, a tie A to Z, as 13.7's watch card offered them. */
    fun topTags(tags: List<String>, uses: Map<String, Int>): List<String> =
        tags.distinct()
            .sortedWith(compareByDescending<String> { uses[it] ?: 0 }.thenBy { it.lowercase() })
            .take(WatchLimits.TAGS)

    /**
     * The tag book (14.1, the owner's Q66): every tag that travels back unchanged (one line, at most
     * [WatchActions.MAX_KEY] characters), the [WatchLimits.TAG_BOOK] most used if there are more, by
     * category in the check-in sheet's order ([MoodTagCategories.ORDER]: a tag without one is an
     * activity, as there), the most used first in each, a tie A to Z; a category without a tag is left out.
     */
    fun tagBook(tags: List<String>, uses: Map<String, Int>, categories: Map<String, MoodTagCategory>): List<WatchTagGroup> {
        val kept = tags.distinct()
            .filter { it.isNotEmpty() && it.length <= WatchActions.MAX_KEY && BridgeText.line(it, WatchActions.MAX_KEY) == it }
            .sortedWith(compareByDescending<String> { uses[it] ?: 0 }.thenBy { it.lowercase() })
            .take(WatchLimits.TAG_BOOK)
        return MoodTagCategories.ORDER.mapNotNull { category ->
            val inIt = kept.filter { (categories[it] ?: MoodTagCategory.ACTIVITIES) == category }
            if (inIt.isEmpty()) null else WatchTagGroup(category.key, MoodTagCategories.title(category), inIt)
        }
    }

    private fun modes(visibility: Visibility, until: Long?) = WatchModes(
        current = WearModes.keyOf(visibility.mode),
        styles = WatchModeKeys.CYCLE.mapNotNull { key ->
            val mode = WearModes.modeOf(key) ?: return@mapNotNull null
            WatchModeStyle(key, BridgeText.line(visibility.appearance.label(mode)), visibility.appearance.iconKey(mode))
        },
        screenShareSafe = visibility.screenShareSafe,
        until = until
    )

    private fun tasks(tasks: List<DailyTaskEntity>): WatchTasks {
        val items = tasks.filter { isRef(it.id) }
            // Stable: the board's order (by time, then priority) within the open ones and the done ones.
            .sortedBy { it.isDone }
            .take(WatchLimits.TASKS)
            .map { task ->
                WatchTask(
                    id = task.id,
                    label = BridgeText.line(task.label),
                    time = task.scheduledTime?.let { BridgeText.line(it, TIME_LENGTH) }?.takeIf { it.isNotEmpty() },
                    done = task.isDone
                )
            }
        return WatchTasks(open = tasks.count { !it.isDone }, done = tasks.count { it.isDone }, items = items)
    }

    private fun habits(rows: List<WatchHabitRow>) = WatchHabits(
        done = rows.count { it.done },
        total = rows.size,
        items = rows.filter { isRef(it.id) }.take(WatchLimits.HABITS).map {
            val target = it.target?.takeIf { t -> t.isFinite() && t > 0.0 }
            WatchHabit(
                it.id, BridgeText.line(it.title), done = it.done, automatic = it.automatic,
                target = target,
                unit = if (target == null) "" else BridgeText.line(it.unit, WatchLimits.UNIT),
                value = if (target == null) 0.0 else it.value.takeIf { v -> v.isFinite() && v >= 0.0 } ?: 0.0,
                step = if (target == null) 1.0 else HabitValues.stepOf(it.unit)
            )
        }
    )

    private fun mood(inputs: WatchMoodInputs, hideToday: Boolean) = WatchMood(
        faces = inputs.faces,
        words = inputs.words.map { BridgeText.line(it) },
        tags = topTags(inputs.tags, inputs.tagUses).map { BridgeText.line(it) },
        meter = MoodQuadrant.entries.map { quadrant ->
            WatchQuadrant(
                key = quadrant.key,
                label = MoodFeelings.label(quadrant),
                words = inputs.meterWords.of(quadrant).map { WatchWord(it.key, BridgeText.line(it.label)) }
            )
        },
        today = if (hideToday) null else today(inputs.today, inputs.faces),
        tagBook = tagBook(inputs.tags, inputs.tagUses, inputs.tagCategories)
    )

    /** How many check-ins today and the latest (by time, then its place in the day): never its note, tags or words. */
    private fun today(entries: List<MoodEntry>, faces: List<String>): WatchMoodToday {
        val last = entries.maxWithOrNull(compareBy<MoodEntry>({ MoodRows.normalizedTime(it.time) }, { it.position }))
        return WatchMoodToday(
            count = entries.size,
            last = last?.let { entry ->
                WatchCheckIn(
                    time = MoodRows.normalizedTime(entry.time),
                    score = entry.score,
                    face = faces.getOrNull(entry.score - 1).orEmpty(),
                    quadrant = MoodMeter.quadrantOf(entry)?.key
                )
            }
        )
    }

    private fun sessions(inputs: WatchSessionInputs, visibility: Visibility) = WatchSessions(
        focus = inputs.focus?.let { WatchFocus(it.startMillis, it.minutes) },
        game = inputs.game?.let { game ->
            // "Still playing?" asked about this session (as the Now playing widget reads it).
            val askedAt = inputs.check?.takeIf { it.sessionStart == game.startMillis }?.askedAt
            WatchGame(
                startedAt = game.startMillis,
                title = BridgeText.line(inputs.gameTitle ?: titleOf(game.page)),
                askedAt = askedAt,
                answerBy = askedAt?.plus(GameSessionGuard.ANSWER_MS)
            )
        },
        focusMinutes = FocusSession.DURATIONS,
        focusOffered = ModeBlocks.FOCUS !in visibility.hiddenBlocks,
        nextGame = inputs.nextGame?.let { BridgeText.line(it) }?.takeIf { it.isNotEmpty() },
        nextGameKey = inputs.nextGamePage?.takeIf { inputs.nextGame?.isNotBlank() == true }?.let(WatchGameKeys::of)
    )

    /** Today's meetings (calendar entries) still to come, the next first, and the top project's next action. */
    private fun work(inputs: WatchWorkInputs, day: LocalDate, zone: ZoneId, now: Long): WatchWork {
        val meetings = inputs.timeline.asSequence()
            .filter { it.googleEventId != null && it.date == day }
            .map { it to day.atTime(it.time).atZone(zone).toInstant().toEpochMilli() }
            .filter { (_, startsAt) -> startsAt > now }
            .sortedBy { (_, startsAt) -> startsAt }
            .take(WatchLimits.MEETINGS)
            .map { (entry, startsAt) -> WatchMeeting(startsAt, BridgeText.line(MeetingPrep.topic(entry.content))) }
            .toList()
        val project = inputs.project?.let { BridgeText.line(it) }.orEmpty()
        val action = inputs.nextAction?.let { BridgeText.line(it) }.orEmpty()
        val next = if (project.isNotEmpty() && action.isNotEmpty()) WatchNextAction(project, action) else null
        return WatchWork(meetings = meetings, next = next)
    }

    private fun vitals(inputs: WatchHealthInputs): WatchVitals {
        val sleep = inputs.sleepFromHabit?.takeIf { it > 0 } ?: inputs.metrics?.sleepDurationMinutes?.takeIf { it > 0 }
        return WatchVitals(
            sleepMinutes = sleep?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt(),
            steps = inputs.metrics?.steps?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt(),
            recovery = inputs.recovery?.let { BridgeText.line(it) }?.takeIf { it.isNotEmpty() },
            recoveryLevel = when (inputs.recoveryStatus) {
                RecoveryStatus.STRAINED -> WatchRecoveryKeys.BELOW
                RecoveryStatus.IN_RANGE -> WatchRecoveryKeys.USUAL
                RecoveryStatus.RESTED -> WatchRecoveryKeys.BETTER
                RecoveryStatus.NO_DATA, RecoveryStatus.BUILDING_BASELINE, null -> null
            },
            // The time of what was read: none without today's metrics.
            measuredAt = inputs.measuredAt?.takeIf { it > 0L && inputs.metrics != null }
        )
    }

    /** A game page's file name, when its title can't be read: "Games/A game/A game.md" → "A game". */
    private fun titleOf(page: String): String = page.substringAfterLast('/').removeSuffix(".md")

    private fun isRef(id: String): Boolean = id.isNotBlank() && id.length <= WatchActions.MAX_REF

    private fun dateOf(text: String): LocalDate? = try {
        LocalDate.parse(text)
    } catch (e: java.time.format.DateTimeParseException) {
        null
    }

    private const val MINUTES_PER_HOUR = 60
    private const val TIME_LENGTH = 8
}
