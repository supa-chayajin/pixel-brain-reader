package cloud.wafflecommons.pixelbrainreader.data.modes

/**
 * Per-mode widgets (13.6, WM2: the widgets' half of E1, [ModeTabs] the tabs'): each mode hides the
 * widgets chosen for it on Settings › Navigation ([ModesConfig.hiddenWidgets], in
 * `context_modes.json`). A hidden widget shows the mode's emblem and no data; a tap opens the app.
 * The keys are persisted: never rename one. The Toolkit widget has no key: it keeps its own
 * Work-only rule. Pure.
 */
object ModeWidgets {

    const val COMPANION = "companion"
    const val TODAY = "today"
    const val HABITS = "habits"
    const val MOOD = "mood"
    const val HEALTH = "health"
    const val CHORES = "chores"
    const val PROJECTS = "projects"
    const val ECHO = "echo"
    const val NOW_PLAYING = "now_playing"
    const val QUICK_ACTIONS = "quick_actions"

    /** Every key a mode can hide, in the order Settings lists them. */
    val KEYS: List<String> = listOf(COMPANION, TODAY, HABITS, MOOD, HEALTH, CHORES, PROJECTS, ECHO, NOW_PLAYING, QUICK_ACTIONS)

    /**
     * [config] with [key] shown in the modes of [shown] and hidden in every other one. Each mode's
     * list keeps [KEYS]' order, a key this version doesn't know after them; a mode left hiding
     * nothing is removed (the tabs' rule).
     */
    fun withShownIn(config: ModesConfig, key: String, shown: Set<ContextMode>): ModesConfig {
        var hiddenWidgets = config.hiddenWidgets
        ContextMode.entries.forEach { mode ->
            val hidden = hiddenWidgets[mode].orEmpty()
            val next = if (mode in shown) hidden.filterNot { it == key } else (hidden + key).distinct()
            val ordered = KEYS.filter { it in next } + next.filterNot { it in KEYS }
            hiddenWidgets = if (ordered.isEmpty()) hiddenWidgets - mode else hiddenWidgets + (mode to ordered)
        }
        return config.copy(hiddenWidgets = hiddenWidgets)
    }

    fun hiddenIn(config: ModesConfig, mode: ContextMode): Set<String> = config.hiddenWidgets[mode].orEmpty().toSet()

    /** The modes [key] shows in. */
    fun shownIn(config: ModesConfig, key: String): Set<ContextMode> =
        ContextMode.entries.filterTo(LinkedHashSet()) { key !in hiddenIn(config, it) }
}
