package cloud.wafflecommons.pixelbrainreader.data.ai

import cloud.wafflecommons.pixelbrainreader.data.brainmap.BrainMapBuilder
import cloud.wafflecommons.pixelbrainreader.data.brainmap.NoteVector
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer
import android.content.Context
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingTableSignature
import cloud.wafflecommons.pixelbrainreader.data.local.security.CryptoManager
import cloud.wafflecommons.pixelbrainreader.data.privatevault.PrivateVaultSession
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolved top-K result. [content] is ALWAYS plaintext at this point —
 * the engine just-in-time decrypts private chunks using the cached vault
 * password from [PrivateVaultSession]. If the vault is locked at query time
 * (no password cached), private hits are silently dropped from the result
 * so the rest of the pipeline never sees encrypted bytes by accident.
 */
data class SearchHit(
    val fileId: String,
    val content: String,
    val isPrivate: Boolean
)

/**
 * On-device multilingual sentence encoder for the local RAG pipeline.
 *
 * Model: `paraphrase-multilingual-MiniLM-L12-v2` exported to TFLite by
 * `scripts/convert_minilm.py`, with mean-pooling + L2-normalize baked
 * into the graph. Two int32 inputs, `input_ids` and `attention_mask`;
 * output is a single (1, 384) FloatArray of unit-length values (cosine
 * similarity == dot product). The inputs' shape signature is read once
 * when the interpreter starts ([EncoderInput], 13.7): a variable-length
 * model (`[1, -1]`) gets each passage at its real token length, resized
 * only when the length changes; a fixed-length model (the `[1, 256]`
 * export) is padded to its length as before.
 *
 * Tokenizer: HuggingFace's unified `tokenizer.json` format, consumed via
 * DJL's [HuggingFaceTokenizer] (Rust-backed via the `tokenizer-native`
 * Android AAR). Configured to pad+truncate to 256 tokens at the source:
 * the cap for both kinds of model.
 *
 * Replaced the prior MediaPipe TextEmbedder + USE-Lite (100-dim,
 * English-only word-averaging) path which gave near-uniform cosine
 * scores for any input. See `convert_minilm.py` for the conversion
 * pipeline and the multilingual probe that validates this swap.
 */
@Singleton
class VectorSearchEngine @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val embeddingDao: EmbeddingDao,
    private val cryptoManager: CryptoManager,
    private val privateVaultSession: PrivateVaultSession,
    private val modesRepository: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository>,
    private val userPreferences: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.repository.UserPreferencesRepository>,
    /** Wipes the days' vectors with the notes' on an embedder change (13.6, SB4); deletes only. */
    private val dayVectorReset: dagger.Lazy<cloud.wafflecommons.pixelbrainreader.data.days.DayVectorReset>
) {
    private class Engine(
        val interpreter: Interpreter,
        val tokenizer: HuggingFaceTokenizer,
        // Resolved at init by reading the TFLite graph's input tensor names.
        // The Python signature declares (input_ids, attention_mask), but the
        // TF→TFLite converter has been observed to re-emit inputs alphabetically
        // — silently swapping the two and producing near-uniform embeddings.
        // Resolving by NAME makes the engine robust to converter reorderings.
        val inputIdsIndex: Int,
        val attentionMaskIndex: Int,
        /** Variable or fixed length, read from the inputs' shape signatures at init (13.7, SB1). */
        val shape: EncoderInput.Shape,
    ) {
        /** The sequence length the tensors are allocated for. Read and written under the inference lock only. */
        var allocatedLength: Int = EncoderInput.UNALLOCATED
    }

    /** Parsed vectors, valid while the embeddings table keeps the same [signature]. */
    private class ChunkIndex(val signature: EmbeddingTableSignature, val chunks: List<IndexedChunk>, val paths: Set<String>)

    @Volatile private var engine: Engine? = null
    @Volatile private var multilingualProbeDone = false
    @Volatile private var schemaCheckDone = false

    // TFLite's Interpreter (and the tokenizer feeding it) are NOT thread-safe, and the indexing
    // worker and a chat search used to run inference on the same instance at the same time: a
    // native crash or silently corrupted vectors. Fair (12.19): indexing takes it passage after
    // passage, and an unfair monitor let it win again and again while a search waited (17 minutes
    // on the emulator); a waiting search now goes right after the passage being embedded.
    private val inferenceLock = ReentrantLock(true)

    // Every search used to load the whole embeddings table and re-parse each stored vector from its
    // comma-separated text (hundreds of float parses per chunk, for every chunk, per query).
    @Volatile private var chunkIndex: ChunkIndex? = null
    private val chunkIndexMutex = Mutex()

    /**
     * Memory-map an uncompressed asset directly from the APK via [android.content.res.AssetFileDescriptor].
     * Avoids copying the 448 MB `sentences_encoder.tflite` into `cacheDir`, saving ~448 MB of
     * internal storage and eliminating first-run copy latency. Also deletes any legacy cached copy.
     */
    private fun loadModelBuffer(name: String): java.nio.MappedByteBuffer {
        runCatching {
            val legacyCacheFile = java.io.File(context.cacheDir, name)
            if (legacyCacheFile.exists()) {
                legacyCacheFile.delete()
                Log.i("Cortex", "Deleted legacy cached model file: ${legacyCacheFile.name}")
            }
        }
        return context.assets.openFd(name).use { afd ->
            java.io.FileInputStream(afd.fileDescriptor).channel.use { channel ->
                channel.map(
                    java.nio.channels.FileChannel.MapMode.READ_ONLY,
                    afd.startOffset,
                    afd.declaredLength
                )
            }
        }
    }

    /**
     * Stage an asset (tokenizer) into `cacheDir` and return the
     * cached file. Re-copies when the cached size disagrees with the
     * bundled asset — without this, swapping the asset between installs
     * silently keeps the old asset alive forever.
     */
    private fun setupAsset(name: String): java.io.File {
        val file = java.io.File(context.cacheDir, name)

        val assetSize: Long = try {
            context.assets.open(name).use { it.available().toLong() }
        } catch (e: Exception) {
            Log.w("Cortex", "Asset stat failed for $name: ${e.message}")
            -1L
        }

        if (file.exists()) {
            val cachedSize = file.length()
            val stale = cachedSize < 1024 || (assetSize > 0 && cachedSize != assetSize)
            if (stale) {
                Log.w(
                    "Cortex",
                    "Stale cached $name (cached=$cachedSize asset=$assetSize). Deleting and re-copying."
                )
                file.delete()
            }
        }

        if (!file.exists()) {
            Log.d("Cortex", "Copying $name to cache (size=$assetSize)…")
            context.assets.open(name).use { inputStream ->
                if (inputStream.available() < 1024) {
                    throw java.io.IOException("Asset $name is corrupted/empty (<1KB). Cannot copy.")
                }
                file.outputStream().use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
        }

        if (file.length() < 1024) {
            file.delete()
            throw java.io.IOException("Asset copy failed for $name: resulting file too small.")
        }

        return file
    }

    private fun getEngineSafe(): Engine? {
        engine?.let { return it }
        synchronized(this) {
            engine?.let { return it }

            val tokFile = try {
                setupAsset(TOKENIZER_FILE)
            } catch (e: Exception) {
                Log.e("Cortex", "Tokenizer asset setup failed: ${e.message}")
                return null
            }

            val interpreter = try {
                val options = Interpreter.Options().apply { setNumThreads(INFERENCE_THREADS) }
                val modelBuffer = try {
                    loadModelBuffer(MODEL_FILE)
                } catch (mmapError: Exception) {
                    Log.w("Cortex", "Asset mmap failed (${mmapError.message}); falling back to cached file")
                    null
                }
                if (modelBuffer != null) {
                    Interpreter(modelBuffer, options)
                } else {
                    val modelFile = setupAsset(MODEL_FILE)
                    Interpreter(modelFile, options)
                }
            } catch (e: Exception) {
                Log.e("Cortex", "TFLite Interpreter init failed", e)
                return null
            }

            // Diagnostic: shapes that came out of the TFLite metadata. If these
            // disagree with our constants, something is wrong with the converted
            // model — fail loudly here rather than at the first embed() call.
            val inCount = interpreter.inputTensorCount
            val outCount = interpreter.outputTensorCount
            val outShape = interpreter.getOutputTensor(0).shape()
            val inputNames = (0 until inCount).map { interpreter.getInputTensor(it).name() }
            Log.i(
                "RAG_DEBUG",
                "TFLite init: inputs=$inCount outputs=$outCount  inputNames=$inputNames " +
                    "outShape=${outShape.toList()}"
            )
            if (inCount != 2) {
                Log.e(
                    "RAG_DEBUG",
                    "Model expects $inCount inputs; this engine assumes 2 (input_ids, attention_mask). " +
                        "Re-run scripts/convert_minilm.py."
                )
                interpreter.close()
                return null
            }

            // Resolve input slots by NAME. TFLite tensor names typically arrive
            // suffixed (e.g. "serving_default_input_ids:0") so we match by
            // substring rather than exact equality.
            val idsIdx = inputNames.indexOfFirst { it.contains("input_ids") }
            val maskIdx = inputNames.indexOfFirst { it.contains("attention_mask") }
            if (idsIdx < 0 || maskIdx < 0 || idsIdx == maskIdx) {
                Log.e(
                    "RAG_DEBUG",
                    "Cannot locate input_ids/attention_mask in TFLite inputs=$inputNames. " +
                        "Re-run scripts/convert_minilm.py with the documented signature."
                )
                interpreter.close()
                return null
            }
            if (idsIdx != 0 || maskIdx != 1) {
                Log.w(
                    "RAG_DEBUG",
                    "TFLite input order is NOT (input_ids, attention_mask). " +
                        "Resolved indices: input_ids=$idsIdx attention_mask=$maskIdx. " +
                        "Feeding by name — this would have silently corrupted embeddings under positional feed."
                )
            }

            // Variable or fixed length (13.7, SB1): a `[1, -1]` model gets each passage at its own
            // length, a `[1, n]` model is padded to n as before.
            val idsSignature = interpreter.getInputTensor(idsIdx).shapeSignature()
            val maskSignature = interpreter.getInputTensor(maskIdx).shapeSignature()
            val shape = EncoderInput.shapeOf(idsSignature, maskSignature)
            if (shape == null) {
                Log.e(
                    "RAG_DEBUG",
                    "TFLite inputs aren't one row of tokens alike: input_ids=${idsSignature.toList()} " +
                        "attention_mask=${maskSignature.toList()}. Re-run scripts/convert_minilm.py."
                )
                interpreter.close()
                return null
            }
            Log.i("RAG_DEBUG", "Sentence encoder: ${EncoderInput.describe(shape, MAX_SEQ_LEN)}")

            val tokenizer = try {
                HuggingFaceTokenizer.builder()
                    .optTokenizerPath(tokFile.toPath())
                    .optMaxLength(MAX_SEQ_LEN)
                    .optPadToMaxLength()
                    .optTruncation(true)
                    .build()
            } catch (t: Throwable) {
                Log.e(
                    "Cortex",
                    "HuggingFaceTokenizer init failed — likely missing libdjl_tokenizer.so. " +
                        "Confirm the `ai.djl.android:tokenizer-native` AAR is in dependencies.",
                    t
                )
                interpreter.close()
                return null
            }

            engine = Engine(interpreter, tokenizer, inputIdsIndex = idsIdx, attentionMaskIndex = maskIdx, shape = shape)
            Log.d(
                "Cortex",
                "Sentence encoder ready (mmap=true, " +
                    "tokenizer=${tokFile.length() / 1000}KB, seqLen=$MAX_SEQ_LEN, dim=$EMBED_DIM, threads=$INFERENCE_THREADS)"
            )
        }
        engine?.let { runMultilingualProbeOnce(it) }
        return engine
    }

    /**
     * Phase-1 diagnostic. Runs ONCE per process on the first successful
     * encoder init. Embeds three sentences and compares cosines so we
     * can see at a glance whether the swap actually fixed the
     * "every chunk is equally similar" failure mode.
     */
    private fun runMultilingualProbeOnce(eng: Engine) {
        if (multilingualProbeDone) return
        multilingualProbeDone = true
        try {
            val en = embedInternal(eng, "What did I think about Dune 2?")
            val fr = embedInternal(eng, "Qu'est-ce que j'ai pensé de Dune 2 ?")
            val unrelated = embedInternal(eng, "The mitochondrion is the powerhouse of the cell")

            val crossLang = RagRanking.cosine(en, fr)
            val unrelatedSim = RagRanking.cosine(en, unrelated)
            val spread = crossLang - unrelatedSim

            Log.i(
                "RAG_DEBUG",
                "MULTILINGUAL PROBE: dim=${en.size} enMag=${"%.4f".format(RagRanking.magnitude(en))} " +
                    "frMag=${"%.4f".format(RagRanking.magnitude(fr))} unrelatedMag=${"%.4f".format(RagRanking.magnitude(unrelated))}"
            )
            Log.i(
                "RAG_DEBUG",
                "MULTILINGUAL PROBE: cosine(EN, FR-same-meaning)=${"%.3f".format(crossLang)}  " +
                    "cosine(EN, unrelated-EN)=${"%.3f".format(unrelatedSim)}  spread=${"%.3f".format(spread)}"
            )
            Log.i(
                "RAG_DEBUG",
                "MULTILINGUAL PROBE: VERDICT — healthy multilingual: EN-FR > 0.80, unrelated < 0.30, spread > 0.50"
            )
            if (en.size != EMBED_DIM) {
                Log.w(
                    "RAG_DEBUG",
                    "MULTILINGUAL PROBE: dim=${en.size} (expected $EMBED_DIM) — model/schema mismatch"
                )
            }
        } catch (e: Exception) {
            Log.w("RAG_DEBUG", "MULTILINGUAL PROBE failed: ${e.message}")
        }
    }

    /**
     * One-shot per process: if the persisted embedder-schema version
     * doesn't match the current model contract, wipe the embeddings
     * table and re-stamp. The IndexingWorker backfill (via
     * `FileDao.getFilesWithoutEmbeddings`) then picks up every `.md`
     * row on the next index pass, re-embedding under the new model.
     *
     * Bump [EMBEDDER_SCHEMA_VERSION] whenever the model or its output
     * shape changes — that's the migration signal.
     */
    suspend fun ensureSchemaVersion() {
        if (schemaCheckDone) return
        schemaCheckDone = true

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getString(PREFS_KEY_VERSION, null)
        if (stored == EMBEDDER_SCHEMA_VERSION) return

        val staleCount = runCatching { embeddingDao.count() }.getOrDefault(-1)
        Log.i(
            "RAG_DEBUG",
            "Embedder schema migration: '$stored' -> '$EMBEDDER_SCHEMA_VERSION'. " +
                "Wiping $staleCount embedding(s); next IndexingWorker run will re-embed."
        )
        runCatching { embeddingDao.deleteAll() }
            .onFailure { Log.w("RAG_DEBUG", "deleteAll failed: ${it.message}") }
        // The days' vectors came from the same model: none may be compared with a new one (13.6, SB4).
        try {
            dayVectorReset.get().clear()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RAG_DEBUG", "The days' vectors weren't cleared: ${e.javaClass.simpleName}")
        }
        prefs.edit { putString(PREFS_KEY_VERSION, EMBEDDER_SCHEMA_VERSION) }
    }

    /**
     * Synchronous embed. Caller must already be off the main thread.
     * `tokenizer` is configured with [optPadToMaxLength] + truncation, so
     * DJL's ids/mask arrays are [MAX_SEQ_LEN] long; [EncoderInput.feed]
     * keeps the real tokens for a variable-length model and pads to the
     * window for a fixed one. Output is a unit-length vector (the TFLite
     * graph ends in `tf.math.l2_normalize`, so cosine == dot product on these).
     *
     * A variable-length model is resized, and its tensors allocated, only when
     * the length differs from the last run's. A passage with no token, or a
     * failed resize or allocation, throws like a passage the model rejects:
     * the indexer leaves it out, a search returns nothing, and the next
     * passage resizes again.
     */
    private fun embedInternal(eng: Engine, text: String): FloatArray = inferenceLock.withLock {
        val encoding = eng.tokenizer.encode(text)
        val feed = EncoderInput.feed(encoding.ids, encoding.attentionMask, eng.shape, MAX_SEQ_LEN)
        require(feed.length > 0) { "The passage has no token" }
        if (EncoderInput.needsResize(eng.shape, eng.allocatedLength, feed.length)) {
            // Half-resized until the allocation succeeds: a failure leaves the next passage to start over.
            eng.allocatedLength = EncoderInput.UNALLOCATED
            val dims = intArrayOf(1, feed.length)
            eng.interpreter.resizeInput(eng.inputIdsIndex, dims, true)
            eng.interpreter.resizeInput(eng.attentionMaskIndex, dims, true)
            eng.interpreter.allocateTensors()
            eng.allocatedLength = feed.length
        }

        // Build the inputs array indexed by the model's ACTUAL tensor order
        // (resolved by name at init). Under positional feed this code silently
        // swapped input_ids ↔ attention_mask whenever the TFLite converter
        // emitted inputs alphabetically, collapsing every embedding to nearly
        // the same vector and turning RAG retrieval into DB-insertion order.
        val inputs = arrayOfNulls<Any>(2)
        inputs[eng.inputIdsIndex] = arrayOf(feed.ids)
        inputs[eng.attentionMaskIndex] = arrayOf(feed.mask)

        val output = Array(1) { FloatArray(EMBED_DIM) }
        eng.interpreter.runForMultipleInputsOutputs(
            inputs,
            mapOf<Int, Any>(0 to output)
        )
        output[0]
    }

    /**
     * One passage's vector. Throws [EmbedderUnavailableException] when the model can't start (a
     * missing asset, a failed init): the indexer then stops instead of failing every passage.
     */
    suspend fun embed(text: String): FloatArray = withContext(Dispatchers.Default) {
        ensureSchemaVersion()
        val eng = getEngineSafe()
            ?: throw EmbedderUnavailableException("Vector Engine not ready (asset missing or init failed)")
        embedInternal(eng, text)
    }

    /**
     * The parsed vectors of every stored chunk, re-read only when the embeddings table changed. Read
     * [VECTOR_PAGE] rows at a time, each vector's text parsed straight into a FloatArray, the previous
     * index dropped first, one path string per note. The whole table used to arrive at once as boxed
     * `List<Float>`s (several KB a passage) next to the old index: Measure retrieval ran the Fold out
     * of its 256 MB heap at the first question (12.19).
     *
     * A reload runs to its end even when the search that asked for it is cancelled: Related while
     * writing (K5) restarts its search at each pause in the typing, and a reload thrown away each
     * time would never finish on a large vault. The next search then finds the index ready.
     *
     * [embedded], when given, is the notes the table holds now (the brain map asks with it): a move
     * keeps the table's signature (the note's time is kept, its passages come back under the new
     * path), so an index that still names a note the table no longer holds is read again.
     */
    private suspend fun loadChunkIndex(embedded: Set<String>? = null): List<IndexedChunk> = withContext(NonCancellable) { chunkIndexMutex.withLock {
        val signature = embeddingDao.signature()
        chunkIndex
            ?.takeIf { it.signature == signature && (embedded == null || embedded.containsAll(it.paths)) }
            ?.let { return@withLock it.chunks }

        chunkIndex = null
        val started = SystemClock.elapsedRealtime()
        var reading = 0L
        val chunks = ArrayList<IndexedChunk>(signature.count)
        val paths = HashMap<String, String>()
        var unreadable = 0
        var after = 0L
        while (true) {
            val asked = SystemClock.elapsedRealtime()
            val page = embeddingDao.vectorPage(after, VECTOR_PAGE)
            reading += SystemClock.elapsedRealtime() - asked
            for (row in page) {
                val vector = VectorText.parse(row.vector)
                if (vector == null) {
                    unreadable++
                    continue
                }
                chunks += IndexedChunk(row.id, paths.getOrPut(row.fileId) { row.fileId }, row.isPrivate, vector)
            }
            if (page.size < VECTOR_PAGE) break
            after = page.last().rowId
        }
        if (unreadable > 0) Log.w("RAG_DEBUG", "loadChunkIndex: $unreadable stored vector(s) unreadable, left out")
        // Counts and times only: the first search after a start, and the brain map, wait for this.
        Log.i("RAG_DEBUG", "Chunk index: ${chunks.size} passages read in ${SystemClock.elapsedRealtime() - started} ms ($reading ms in the database)")
        chunkIndex = ChunkIndex(signature, chunks, paths.keys)
        chunks
    } }

    /**
     * Each note's meaning for the brain map (15.0's BM): the normalised mean of its passages, read
     * from the index the search uses (loaded once while the table is unchanged and still names only
     * the notes in [embedded], the ones the table holds now); private passages never, the notes
     * [accept] refuses left out, sorted by path. No model is loaded.
     */
    suspend fun noteMeans(accept: (String) -> Boolean, embedded: Set<String>): List<NoteVector> {
        // loadChunkIndex runs where it is called: the index is parsed off the main thread.
        val chunks = withContext(Dispatchers.IO) {
            ensureSchemaVersion()
            loadChunkIndex(embedded)
        }
        return withContext(Dispatchers.Default) { BrainMapBuilder.means(chunks, accept) }
    }

    /**
     * Search for relevant notes using cosine similarity.
     * Returns up to [limit] top-scoring chunks with plaintext content.
     * Private chunks are decrypted just-in-time using the cached vault password;
     * if the vault is locked, those hits are dropped from the result. [within], when given, keeps
     * only the passages of the notes it accepts (K2's scopes, 12.20): ranked among themselves.
     */
    suspend fun search(
        query: String,
        limit: Int = 6,
        ignoreVisibility: Boolean = false,
        within: ((String) -> Boolean)? = null
    ): List<SearchHit> = withContext(Dispatchers.IO) {
        Log.d("RAG_DEBUG", "search: query='${query.take(80).replace("\n", " ")}' (len=${query.length})")
        ensureSchemaVersion()

        // Every failure below returns EMPTY: the assistant then says the notes don't cover the
        // question. Handing it unrelated notes as "context" is the bug the relevance floor fixed.
        val eng = getEngineSafe()
        if (eng == null) {
            Log.w("RAG_DEBUG", "search skipped: Vector Engine not ready")
            return@withContext emptyList()
        }
        val queryVector = try {
            embedInternal(eng, query)
        } catch (e: Exception) {
            Log.w("RAG_DEBUG", "Query embedding failed: ${e.message}")
            return@withContext emptyList()
        }
        val queryMag = RagRanking.magnitude(queryVector)
        if (queryMag < 0.99f || queryMag > 1.01f) {
            Log.w(
                "RAG_DEBUG",
                "search: query vector NOT unit-length (mag=${"%.4f".format(queryMag)}). " +
                    "Model should L2-normalize internally — check the conversion script."
            )
        }

        // Notes the current mode hides (work outside Work mode, private while sharing the screen)
        // are never candidates — not even as sources the answer could quote. Nor private notes
        // while the owner keeps them out of the AI (settled decision #20): vectors the indexer has
        // not purged yet still never reach an answer.
        val visibility = modesRepository.get().visibility.value
        val includePrivate = userPreferences.get().privateNotesInAi.first()
        // The golden-set harness measures the retriever, not the mode: it asks with every folder visible.
        val visible: ((String) -> Boolean)? =
            if (!ignoreVisibility && (visibility.hideWork || visibility.hidePrivate)) visibility::isVisible else null
        val chunks = RagRanking.eligible(
            loadChunkIndex(),
            isVisible = when {
                visible != null && within != null -> { fileId -> visible(fileId) && within(fileId) }
                else -> visible ?: within
            },
            includePrivate = includePrivate
        )
        val ranking = RagRanking.rank(queryVector, chunks)
        if (ranking.scored.isNotEmpty()) {
            val best = ranking.scored.first().similarity
            val worst = ranking.scored.last().similarity
            val mean = ranking.scored.sumOf { it.similarity.toDouble() } / ranking.scored.size
            Log.d(
                "RAG_DEBUG",
                "search: score dist over ${ranking.scored.size} chunks  min=${"%.3f".format(worst)} " +
                    "mean=${"%.3f".format(mean)} max=${"%.3f".format(best)}"
            )
            ranking.scored.take(5).forEachIndexed { idx, scored ->
                Log.d(
                    "RAG_DEBUG",
                    "  #${idx + 1} sim=${"%.3f".format(scored.similarity)} private=${scored.chunk.isPrivate} " +
                        "id=${scored.chunk.id.take(8)} file=${scored.chunk.fileId}"
                )
            }
        }
        if (ranking.rejection != null) {
            Log.i("RAG_DEBUG", "search: nothing relevant — ${ranking.rejection}")
            return@withContext emptyList()
        }

        // Only the candidates' text is loaded (with slack for private chunks dropped below).
        val candidates = ranking.relevant.take(maxOf(limit, 1) * CANDIDATE_SLACK)
        val contentById = embeddingDao.getContents(candidates.map { it.chunk.id })
            .associate { it.id to it.content }

        // Private chunks only while the private journal is unlocked: its session holds the only
        // readable copy of the password (12.18, V3).
        val sessionPassword = privateVaultSession.password()
        var privateDecrypted = 0
        var privateDropped = 0
        val hits = mutableListOf<SearchHit>()
        try {
            for (scored in candidates) {
                if (hits.size >= limit) break
                val chunk = scored.chunk
                val content = contentById[chunk.id] ?: continue // removed since the index was loaded

                if (chunk.isPrivate) {
                    if (sessionPassword == null) {
                        privateDropped++
                        continue
                    }
                    val plaintext = try {
                        val ciphertext = Base64.decode(content, Base64.NO_WRAP)
                        cryptoManager.decrypt(ciphertext, sessionPassword)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(
                            "RAG_DEBUG",
                            "Failed to decrypt private chunk for ${chunk.fileId}: ${e.message}"
                        )
                        privateDropped++
                        continue
                    }
                    privateDecrypted++
                    hits.add(SearchHit(chunk.fileId, plaintext, isPrivate = true))
                } else {
                    hits.add(SearchHit(chunk.fileId, content, isPrivate = false))
                }
            }
        } finally {
            sessionPassword?.fill('\u0000')
        }

        Log.d(
            "RAG_DEBUG",
            "search: returning ${hits.size} hit(s); privateDecrypted=$privateDecrypted privateDropped=$privateDropped " +
                "files=${hits.map { it.fileId }.distinct()}"
        )

        return@withContext hits
    }

    companion object {
        /** Output of `scripts/convert_minilm.py`. Drop this in via the same path. */
        private const val MODEL_FILE = "sentences_encoder.tflite"
        private const val TOKENIZER_FILE = "tokenizer.json"

        /**
         * The tokenizer's cap, `MAX_SEQ_LEN` in `scripts/convert_minilm.py`: a variable-length model
         * reads at most this many tokens, and the fixed-length export was this long.
         */
        private const val MAX_SEQ_LEN = 256

        /** MiniLM-L12 hidden size; output of the L2-normalized mean-pool. */
        private const val EMBED_DIM = 384

        /**
         * Stored vectors read per query when the index is (re)built: a page fits in one cursor window
         * (2 MB, about 4.8 KB a passage), so no row is read twice. A page past the window is filled
         * again for its next rows, the query stepped once more from the page's start (15.0).
         */
        private const val VECTOR_PAGE = 300

        /**
         * Measured with TFLite's benchmark_model on a Snapdragon 865 (4 big + 4 little cores, like
         * the Fold's Tensor G4), 2026-11-11: 1 thread 290 ms per passage, 2 → 224 ms, 4 → 110 ms,
         * 6 → 126 ms, 8 → 122 ms. Four threads keep to the big cores; more spill onto the little ones.
         */
        private val INFERENCE_THREADS = minOf(4, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)

        /**
         * Bump when the model OR output dimension changes. Mismatch triggers
         * a one-shot `embeddings` table wipe; IndexingWorker then re-embeds
         * every `.md` via the existing `getFilesWithoutEmbeddings` backfill.
         * The days' vectors (Days like this) are wiped with them, and every
         * day's signature hashes this version, so each day is embedded again.
         */
        const val EMBEDDER_SCHEMA_VERSION = "minilm-multilingual-v4-code-aware"
        private const val PREFS_NAME = "embedder_state"
        private const val PREFS_KEY_VERSION = "schema_version"

        /** Candidates whose text is loaded per requested hit (private chunks may be dropped). */
        private const val CANDIDATE_SLACK = 4
    }
}
