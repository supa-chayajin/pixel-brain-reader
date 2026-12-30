package cloud.wafflecommons.pixelbrainreader.ui.ai

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cloud.wafflecommons.pixelbrainreader.data.ai.AiLanguage
import cloud.wafflecommons.pixelbrainreader.data.ai.ChatScope
import cloud.wafflecommons.pixelbrainreader.data.ai.ChatScopeRepository
import cloud.wafflecommons.pixelbrainreader.data.ai.ChatSeedRepository
import cloud.wafflecommons.pixelbrainreader.data.ai.DaysLikeQuestion
import cloud.wafflecommons.pixelbrainreader.data.ai.PlaceQuestion
import cloud.wafflecommons.pixelbrainreader.data.days.DaysLikeRepository
import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import cloud.wafflecommons.pixelbrainreader.data.ai.LocalAiManager
import cloud.wafflecommons.pixelbrainreader.data.ai.NanoException
import cloud.wafflecommons.pixelbrainreader.data.ai.NanoState
import cloud.wafflecommons.pixelbrainreader.data.ai.PromptPreset
import cloud.wafflecommons.pixelbrainreader.data.ai.PromptPresetRepository
import cloud.wafflecommons.pixelbrainreader.data.ai.NoteRetrieval
import cloud.wafflecommons.pixelbrainreader.data.ai.NoteTimeTravel
import cloud.wafflecommons.pixelbrainreader.data.ai.ScopedReading
import cloud.wafflecommons.pixelbrainreader.data.ai.ThenVsNow
import cloud.wafflecommons.pixelbrainreader.data.ai.TimeTravelQuestion
import cloud.wafflecommons.pixelbrainreader.data.places.PlaceDaysRepository
import cloud.wafflecommons.pixelbrainreader.data.utils.NoteDiff
import cloud.wafflecommons.pixelbrainreader.data.ai.ScopedContext
import cloud.wafflecommons.pixelbrainreader.data.ai.SearchHit
import cloud.wafflecommons.pixelbrainreader.data.local.entity.ChatMessageEntity
import cloud.wafflecommons.pixelbrainreader.data.repository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.cancellation.CancellationException
import javax.inject.Inject

/** UI-shape message rendered by [ChatBubble]. */
data class ChatMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val content: String,
    val isUser: Boolean,
    val isStreaming: Boolean = false,
    val sources: List<String> = emptyList(),
    /** When it was saved (epoch ms); null for the bubble still streaming. */
    val timestamp: Long? = null
)

/**
 * Three chat surfaces. ORACLE = RAG over the vault, SCRIBE = open chat, PRESET = one of the user's
 * prompt presets (`99_System/presets.md`; Boardroom and Coach by default).
 */
enum class ChatMode { SCRIBE, ORACLE, PRESET }

/**
 * The storage string of a surface's history, agreed at the data layer boundary. Each preset keeps
 * its own history; Boardroom keeps the bucket it had as a fixed mode.
 */
internal fun storageOf(mode: ChatMode, preset: PromptPreset): String = when (mode) {
    ChatMode.ORACLE -> "RAG"
    ChatMode.SCRIBE -> "CREATIVE"
    ChatMode.PRESET -> if (preset.id == "boardroom") "BOARDROOM" else "PRESET:${preset.id}"
}

private fun ChatMessageEntity.toUi(): ChatMessage = ChatMessage(
    id = id,
    content = content,
    isUser = role == "USER",
    isStreaming = false,
    sources = sources,
    timestamp = timestamp
)

/** A time-travel answer's note then against now (K4): what its sheet shows. */
data class ThenVsNowView(val path: String, val day: java.time.LocalDate, val diff: NoteDiff, val existedThen: Boolean)

/** A continuation (K2): what your turn shows, and what the model is asked (French, settled decision #5). */
private const val CONTINUE_SHOWN = "Continue"
private const val CONTINUE_ASKED =
    "Continue ta réponse précédente exactement là où elle s'est arrêtée, sans répéter ce qui est déjà écrit."

// Sliding window size injected into the Nano prompt. 6 messages = 3 turns.
// Higher values risk REQUEST_TOO_LARGE on long messages, especially with RAG context.
private const val NANO_WINDOW_SIZE = 6
// Top-K vector hits for RAG grounding.
private const val RAG_TOP_K = 6
// Overall budget for a streamed on-device answer. Tokens render as they arrive, so a partial
// answer is still shown; if nothing arrives in time we surface a timeout notice.
private const val STREAM_TIMEOUT_MS = 120_000L

// Retrieved notes injected into the prompt, in characters. Gemini Nano's WHOLE input window is
// ~4,000 tokens (persona + notes + history + question), so the notes get a fixed share of it.
private const val RAG_CONTEXT_BUDGET_CHARS = 3_000
private const val RAG_CONTEXT_SEPARATOR = "\n---\n"

/*
 * Personas. Answers stay SHORT on purpose: Nano is slow on the device, and a long, heavily
 * formatted reply keeps the user waiting on a spinner — or runs into STREAM_TIMEOUT_MS. Each one
 * ends with AiLanguage.SYSTEM_DIRECTIVE (the French-answer contract).
 */

/** Cortex (RAG over the vault): grounded — says the notes don't cover it rather than improvising. */
private const val CORTEX_PERSONA = """
Tu es Cortex, l'assistant du deuxième cerveau de l'utilisateur (ses notes Obsidian).

RÔLE : analytique, pragmatique et bienveillant. Valide brièvement, puis ramène les choses aux faits.

CONCISION (OBLIGATOIRE) : réponds directement, en un court paragraphe ou quelques puces — 120 mots maximum, sauf si l'utilisateur demande explicitement plus de détails.

RÉFÉRENCES :
- Pour toute question sur ses notes, sa vie ou ses projets, appuie-toi UNIQUEMENT sur les INFORMATIONS DE RÉFÉRENCE. Tu peux citer une note par son titre entre [[crochets doubles]].
- Si elles sont absentes ou ne contiennent pas la réponse, dis simplement que ses notes ne couvrent pas ce sujet. N'invente rien.
- Pour une simple conversation, réponds naturellement.

${AiLanguage.SYSTEM_DIRECTIVE}
"""

/** Spark (open chat): creative, and honest that it can't see the notes in this mode. */
private const val SPARK_PERSONA = """
Tu es Spark, le partenaire créatif de l'utilisateur : brainstorming, idées, reformulations, plans.

STYLE : vivant, concret et concis — quelques puces ou un court paragraphe, 150 mots maximum sauf demande explicite.

Tu n'as pas accès à ses notes dans ce mode : ne prétends pas les connaître.

${AiLanguage.SYSTEM_DIRECTIVE}
"""

internal fun personaFor(mode: ChatMode, preset: PromptPreset): String = when (mode) {
    ChatMode.ORACLE -> CORTEX_PERSONA
    ChatMode.SCRIBE -> SPARK_PERSONA
    ChatMode.PRESET -> preset.systemPrompt
}

/**
 * Joins the retrieved chunks (each already starts with its "[Note: title (folder) > heading]"
 * header) until [budget] characters, best first. Returns the context and the hits it actually
 * used — the source chips must list only what the model saw.
 */
internal fun buildRagContext(
    hits: List<cloud.wafflecommons.pixelbrainreader.data.ai.SearchHit>,
    budget: Int = RAG_CONTEXT_BUDGET_CHARS
): Pair<String?, List<cloud.wafflecommons.pixelbrainreader.data.ai.SearchHit>> {
    val parts = mutableListOf<String>()
    val used = mutableListOf<cloud.wafflecommons.pixelbrainreader.data.ai.SearchHit>()
    var length = 0
    for (hit in hits) {
        val text = hit.content.trim()
        if (text.isEmpty()) continue
        val cost = text.length + if (parts.isEmpty()) 0 else RAG_CONTEXT_SEPARATOR.length
        if (length + cost > budget) {
            // Never send nothing just because the best chunk alone is over budget.
            if (parts.isEmpty()) {
                parts += text.take(budget)
                used += hit
            }
            break
        }
        parts += text
        used += hit
        length += cost
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(RAG_CONTEXT_SEPARATOR) to used
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val localAiManager: LocalAiManager,
    private val chatRepository: ChatRepository,
    private val noteRetrieval: NoteRetrieval,
    private val presetRepository: PromptPresetRepository,
    private val chatSeedRepository: ChatSeedRepository,
    private val chatScopeRepository: ChatScopeRepository,
    private val scopedContext: ScopedContext,
    private val noteTimeTravel: NoteTimeTravel,
    /** "Days like today" (13.6, SB4). */
    private val daysLikeRepository: DaysLikeRepository,
    /** "What was I thinking in Tokyo?" (15.0's EC, R44). */
    private val placeDaysRepository: PlaceDaysRepository
) : ViewModel() {

    // --- Mode (UI-only state) ------------------------------------------------

    private val _currentMode = MutableStateFlow(ChatMode.ORACLE)
    val currentMode: StateFlow<ChatMode> = _currentMode.asStateFlow()

    // --- Presets (from the vault) --------------------------------------------

    val presets: StateFlow<List<PromptPreset>> = presetRepository.presets
    private val selectedPresetId = MutableStateFlow(presets.value.first().id)

    /** The preset the PRESET surface uses: the selected one, else the first (the list is never empty). */
    val activePreset: StateFlow<PromptPreset> = combine(presets, selectedPresetId, ::presetOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, presetOf(presets.value, selectedPresetId.value))

    private fun presetOf(list: List<PromptPreset>, id: String): PromptPreset = list.firstOrNull { it.id == id } ?: list.first()

    private fun currentPreset(): PromptPreset = presetOf(presets.value, selectedPresetId.value)

    init {
        viewModelScope.launch { presetRepository.reload() }
    }

    // --- Persisted history (per-mode Flow) -----------------------------------

    /**
     * Full chronological history for the currently-selected mode, mapped to UI shape.
     * `flatMapLatest` swaps the upstream Flow whenever the user toggles modes —
     * old subscriptions cancel cleanly so we never blend the two histories.
     */
    val chatHistory: StateFlow<List<ChatMessage>> = combine(_currentMode, presets, selectedPresetId) { mode, list, id ->
        storageOf(mode, presetOf(list, id))
    }
        .distinctUntilChanged()
        .flatMapLatest { storage -> chatRepository.streamMessages(storage) }
        // Map at the boundary so the bubble composable stays Room-agnostic. Mapping in the
        // pipeline (instead of an extra MutableStateFlow fed by a permanent collector) keeps
        // WhileSubscribed meaningful — the Room query actually stops ~5s after the Chat
        // screen is backgrounded instead of running for the ViewModel's whole life.
        .map { entities -> entities.map { it.toUi() } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    // --- Ambient state -------------------------------------------------------

    var loadingStage by mutableStateOf<String?>(null)
        private set

    val nanoState: StateFlow<NanoState> = localAiManager.nanoState

    /**
     * Transient streaming bubble appended after [chatHistory] while a response streams in.
     * Cleared once the final answer is persisted to Room.
     */
    private val _streamingMessage = MutableStateFlow<ChatMessage?>(null)
    val streamingMessage: StateFlow<ChatMessage?> = _streamingMessage.asStateFlow()

    /** The in-flight generation launched by [sendMessage], so [resetChat] can cancel it. */
    private var generationJob: Job? = null

    // --- Scope (K2, 12.20): one note or a folder, from its header or its menu ---

    /** What the grounded surfaces answer from until it is cleared; null = the whole vault. */
    val scope: StateFlow<ChatScope?> = chatScopeRepository.scope

    fun clearScope() = chatScopeRepository.clear()

    /** The answer that stopped at the model's output cap, which the Continue chip extends. */
    var continuableAnswerId by mutableStateOf<String?>(null)
        private set

    /** What the last answer read, so a continuation reads the same. */
    private var lastContext: String? = null
    private var lastSources: List<String> = emptyList()

    /** A time-travel answer's note, as it stood then against now (K4), while its sheet is open. */
    var thenVsNow by mutableStateOf<ThenVsNowView?>(null)
        private set

    fun openThenVsNow(path: String, day: java.time.LocalDate) {
        viewModelScope.launch {
            val then = noteTimeTravel.asOf(path, day)
            val now = noteTimeTravel.now(path).orEmpty()
            val diff = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                NoteDiff.of(ScopedReading.body(then.orEmpty()), ScopedReading.body(now))
            }
            thenVsNow = ThenVsNowView(path = path, day = day, diff = diff, existedThen = then != null)
        }
    }

    fun closeThenVsNow() {
        thenVsNow = null
    }

    fun setMode(mode: ChatMode) {
        _currentMode.value = mode
    }

    fun toggleMode() {
        _currentMode.value = when (_currentMode.value) {
            ChatMode.ORACLE -> ChatMode.PRESET
            ChatMode.PRESET -> ChatMode.SCRIBE
            ChatMode.SCRIBE -> ChatMode.ORACLE
        }
    }

    /** Switches to the PRESET surface on [id]. */
    fun selectPreset(id: String) {
        selectedPresetId.value = id
        _currentMode.value = ChatMode.PRESET
    }

    /** Re-reads `99_System/presets.md` (edited in Obsidian, then synced). */
    fun reloadPresets() {
        viewModelScope.launch { presetRepository.reload() }
    }

    /** Opens the presets file, writing the defaults there first if it doesn't exist. */
    fun editPresets(open: (String) -> Unit) {
        viewModelScope.launch { open(presetRepository.ensureFile()) }
    }

    // --- Send pipeline -------------------------------------------------------

    /**
     * 1. Persist user turn to Room (atomic — never lost on crash mid-call).
     * 2. Derive the *prior* sliding-window history.
     * 3. In ORACLE mode, and for a preset grounded on notes, run one vector search for grounding
     *    context + citations.
     * 4. Generate on-device via Gemini Nano.
     * 5. On success: persist the model turn. On failure: persist an inline error turn
     *    (there is no cloud fallback — the app is 100% on-device).
     */
    fun sendMessage(query: String) {
        if (query.isBlank()) return
        send(shown = query, asked = query, continuation = false)
    }

    /** Your "Continue", then the model goes on from what the stopped answer read (K2). */
    fun continueAnswer() {
        if (continuableAnswerId == null) return
        send(shown = CONTINUE_SHOWN, asked = CONTINUE_ASKED, continuation = true)
    }

    private fun send(shown: String, asked: String, continuation: Boolean) {
        // One answer at a time: a second send used to start a parallel generation that wrote into
        // the same streaming bubble.
        if (generationJob?.isActive == true) return
        continuableAnswerId = null

        generationJob = viewModelScope.launch {
            val mode = _currentMode.value
            val preset = currentPreset()
            val modeStorage = storageOf(mode, preset)
            val grounded = mode == ChatMode.ORACLE || (mode == ChatMode.PRESET && preset.useNotes)
            // A scope applies to the grounded surfaces only (K2).
            val scope = chatScopeRepository.scope.value?.takeIf { grounded && !continuation }
            // "Days like today" (13.6, SB4): the past days most like today, on the whole vault. Never on a
            // read-only device: the AI is off there.
            val daysLike = grounded && scope == null && !continuation && !VaultWriteGate.readOnly &&
                DaysLikeQuestion.matches(asked)
            var nanoQuery = asked

            // 1. Persist user turn immediately, with its scope so the history shows it (D7).
            chatRepository.addMessage(
                ChatMessageEntity(
                    mode = modeStorage,
                    role = "USER",
                    content = shown,
                    sources = scope?.let { listOf(it.encode()) } ?: emptyList()
                )
            )

            // 2. Sliding window = last NANO_WINDOW_SIZE messages, minus the one just saved.
            val window = chatRepository.recentForPrompt(modeStorage, NANO_WINDOW_SIZE + 1)
            val priorHistory = if (window.isNotEmpty()) window.dropLast(1) else emptyList()

            // A place the daily notes list, asked about my own time there (15.0's EC, R44, R46): "what was I
            // thinking in Tokyo?" reads the days spent there; "who's my dentist in Tokyo?" asks the notes. Looked
            // for once the question shows, since it reads the daily notes. Never under screen-share safe, which
            // hides the places, nor on a read-only device.
            val place = if (grounded && scope == null && !continuation && !daysLike && !VaultWriteGate.readOnly &&
                PlaceQuestion.aboutOwnTime(asked)
            ) {
                loadingStage = "🔎 Searching your Second Brain…"
                try {
                    placeDaysRepository.match(asked, java.time.LocalDate.now())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("RAG_DEBUG", "Place question: ${e.javaClass.simpleName}")
                    null
                }
            } else {
                null
            }
            // No day there in the month the question names (15.1's CM, the owner's answer): said as it is.
            if (place != null && place.days.isEmpty()) {
                lastContext = null
                lastSources = emptyList()
                chatRepository.addMessage(ChatMessageEntity(mode = modeStorage, role = "MODEL", content = PlaceQuestion.none(place)))
                loadingStage = null
                return@launch
            }
            // A question about the past (K4, D9): "il y a un an", "en mars 2025"… on the whole vault.
            val travel = if (grounded && scope == null && !continuation && !daysLike && place == null) {
                TimeTravelQuestion.parse(asked, java.time.LocalDate.now())
            } else {
                null
            }

            // 3. RAG context (single search call, reuse for both grounding + citations).
            var sources = emptyList<String>()
            var ragContext: String? = null
            when {
                continuation -> {
                    ragContext = lastContext
                    sources = lastSources
                }
                daysLike -> {
                    loadingStage = "🗓️ Finding days like today…"
                    // Today built now, the past days from their vectors; the days' notes are the sources, so
                    // each chip opens its day. No day like it: nothing to read, as an empty retrieval.
                    val found = try {
                        daysLikeRepository.chatContext(java.time.LocalDate.now())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("RAG_DEBUG", "Days like today: ${e.javaClass.simpleName}")
                        null
                    }
                    ragContext = found?.context
                    sources = found?.sources.orEmpty()
                    if (found != null) nanoQuery = DaysLikeQuestion.ask(asked)
                }
                place != null -> {
                    loadingStage = "📍 Reading your days in ${place.place}${place.asked?.let { ", ${it.inEnglish()}" }.orEmpty()}…"
                    // The days spent there, the latest first, a month's only when the question names one (15.1's CM);
                    // their notes are the sources, so each chip opens its day.
                    val found = try {
                        placeDaysRepository.chatContext(place, java.time.LocalDate.now())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("RAG_DEBUG", "Place days: ${e.javaClass.simpleName}")
                        null
                    }
                    if (found != null) {
                        ragContext = found.context
                        sources = found.sources
                        nanoQuery = PlaceQuestion.ask(asked, found.place, place.asked)
                    } else {
                        // No day there could be read (R46): the notes, as for any other question.
                        loadingStage = "🔎 Searching your Second Brain…"
                        val (context, used) = retrieved(noteRetrieval.search(asked, limit = RAG_TOP_K))
                        ragContext = context
                        sources = used
                    }
                }
                travel != null -> {
                    loadingStage = "🕰️ Looking back to " +
                        travel.then.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM)) + "…"
                    // The notes about the question today, each read as it stood then and as it is now.
                    val paths = noteRetrieval.search(travel.topic, limit = RAG_TOP_K)
                        .map { it.fileId }.distinct().take(ThenVsNow.NOTES)
                    val notes = paths.map { path ->
                        ThenVsNow.Note(path, then = noteTimeTravel.asOf(path, travel.then), now = noteTimeTravel.now(path))
                    }
                    ragContext = ThenVsNow.context(notes, travel.then)
                    sources = if (ragContext == null) emptyList() else listOf(ThenVsNow.mark(travel.then)) + paths
                    if (ragContext != null) nanoQuery = ThenVsNow.ask(asked, travel.then)
                }
                grounded -> {
                    loadingStage = if (scope == null) "🔎 Searching your Second Brain…" else "🔎 Reading ${scope.label}…"
                    // Hybrid when switched on (R2, 12.20): words re-rank, never add a note.
                    val (context, used) = when {
                        scope == null -> retrieved(noteRetrieval.search(asked, limit = RAG_TOP_K))
                        scope.isFolder -> retrieved(noteRetrieval.search(asked, limit = RAG_TOP_K, scope = scope))
                        // A note: whole or in chained summaries (D6); too long for that, its closest passages.
                        else -> scopedContext.readNote(scope, asked) { loadingStage = it }
                            ?.let { it.context to it.sources }
                            ?: retrieved(noteRetrieval.search(asked, limit = RAG_TOP_K, scope = scope))
                    }
                    ragContext = context
                    sources = used
                    Log.d(
                        "RAG_DEBUG",
                        "ChatViewModel.send($mode, scoped=${scope != null}): " +
                            "sources=${sources.size} contextLen=${ragContext?.length ?: 0}"
                    )
                }
                else -> Log.d("RAG_DEBUG", "ChatViewModel.send($mode): RAG search skipped")
            }
            lastContext = ragContext
            lastSources = sources

            // 4. On-device Nano STREAMING call. The saved answer keeps the streaming bubble's id,
            // so it replaces it in place.
            loadingStage = "🔒 Asking Gemini Nano (on-device)…"
            val answerId = java.util.UUID.randomUUID().toString()
            _streamingMessage.value =
                ChatMessage(id = answerId, content = "", isUser = false, isStreaming = true, sources = sources)
            val sb = StringBuilder()
            val persona = personaFor(mode, preset)
            try {
                withTimeout(STREAM_TIMEOUT_MS) {
                    localAiManager.generateAugmentedResponseStream(
                        systemPrompt = persona,
                        ragContext = ragContext,
                        chatHistory = priorHistory,
                        currentQuery = nanoQuery
                    ).collect { delta ->
                        // First token: drop the "Asking…" label — the bubble takes over.
                        if (loadingStage != null) loadingStage = null
                        sb.append(delta)
                        _streamingMessage.value = _streamingMessage.value?.copy(content = sb.toString())
                    }
                }
                loadingStage = null
                val finalText = sb.toString()
                chatRepository.addMessage(
                    ChatMessageEntity(
                        id = answerId,
                        mode = modeStorage,
                        role = "MODEL",
                        content = finalText.ifBlank { "⚠️ The on-device model returned no response." },
                        sources = if (finalText.isBlank()) emptyList() else sources
                    )
                )
                if (finalText.isNotBlank() && localAiManager.lastStreamStoppedAtCap) continuableAnswerId = answerId
                _streamingMessage.value = null
            } catch (e: TimeoutCancellationException) {
                loadingStage = null
                val partial = sb.toString()
                chatRepository.addMessage(
                    ChatMessageEntity(
                        id = answerId,
                        mode = modeStorage,
                        role = "MODEL",
                        content = if (partial.isNotBlank()) "$partial\n\n⚠️ (response interrupted — timed out)"
                            else "⚠️ Gemini Nano didn't respond in time.",
                        sources = if (partial.isBlank()) emptyList() else sources
                    )
                )
                _streamingMessage.value = null
            } catch (e: CancellationException) {
                // e.g. resetChat cancelled us mid-stream: drop the overlay, persist nothing.
                _streamingMessage.value = null
                throw e
            } catch (e: Exception) {
                loadingStage = null
                val partial = sb.toString()
                chatRepository.addMessage(
                    ChatMessageEntity(
                        id = answerId,
                        mode = modeStorage,
                        role = "MODEL",
                        content = if (partial.isNotBlank()) partial else "⚠️ " + describeFailure(e),
                        sources = if (partial.isBlank()) emptyList() else sources
                    )
                )
                _streamingMessage.value = null
            }
        }
    }

    /** Retrieved passages as the context the model reads and the notes they came from. */
    private fun retrieved(hits: List<SearchHit>): Pair<String?, List<String>> =
        buildRagContext(hits).let { (context, used) -> context to used.map { it.fileId }.distinct() }

    private fun describeFailure(e: Throwable): String = when (e) {
        is NanoException.ContextExceeded -> "Your message is too long for the on-device model."
        is NanoException.Unavailable ->
            "Gemini Nano is unavailable on this device (${e.reason}). Download it in Settings."
        is NanoException.BadInput -> "The on-device model rejected the request (${e.reason})."
        is NanoException.EmptyResponse -> "The on-device model returned no response."
        is NanoException.Generation -> "Gemini Nano failed: ${e.cause?.message ?: e.message}"
        else -> "On-device AI unavailable: ${e.message ?: "unknown error"}"
    }

    /**
     * Clear the active mode's history. Cancels any in-flight generation first so a clear
     * pressed mid-answer can't re-persist a model turn afterwards. The other mode's history
     * is untouched (Room delete is keyed by mode).
     */
    fun resetChat() {
        val modeStorage = storageOf(_currentMode.value, currentPreset())
        val job = generationJob
        generationJob = null
        loadingStage = null
        continuableAnswerId = null
        _streamingMessage.value = null
        viewModelScope.launch {
            job?.cancelAndJoin()
            chatRepository.clear(modeStorage)
        }
    }

    // Last in the class on purpose: viewModelScope dispatches immediately on the main thread, so a
    // seed already waiting is taken during construction — every property above must exist by then.
    init {
        // "Ask Coach" from a work screen: take its seed once, switch to its preset (read from the
        // vault first, so a customised Coach answers) and send it, after any answer in flight.
        viewModelScope.launch {
            chatSeedRepository.seed.filterNotNull().collect {
                val seed = chatSeedRepository.take() ?: return@collect
                presetRepository.reload()
                generationJob?.join()
                selectPreset(seed.presetId)
                sendMessage(seed.message)
            }
        }
        // "Ask this note / folder" (K2): a new scope opens Cortex, which answers from it.
        viewModelScope.launch {
            chatScopeRepository.scope.filterNotNull().collect {
                _currentMode.value = ChatMode.ORACLE
            }
        }
    }
}
