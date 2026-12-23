package ua.syt0r.kanji.core.srs.rwkv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlinx.io.buffered
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import ua.syt0r.kanji.core.logger.Logger
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.fsrs.cardKey
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import kotlin.coroutines.coroutineContext

sealed interface RwkvStatus {
    /** Not needed so far */
    data object Idle : RwkvStatus
    data object NoModel : RwkvStatus
    data class Building(val progress: Float) : RwkvStatus
    data object Ready : RwkvStatus
    data class Failed(val message: String?) : RwkvStatus
}

/** The reviews of the user, as the model has to read them. */
interface RwkvReviewSource {
    suspend fun count(): Long
    /** Every review from the oldest one to the latest one */
    suspend fun all(): List<ReviewHistoryItem>
    suspend fun after(time: Instant): List<ReviewHistoryItem>
    suspend fun resets(): Map<SrsCardKey, Instant>
    suspend fun calendar(): StudyCalendar
}

/**
 * Keeps the states of one model up to date with the review history and answers questions about
 * cards. Reading the whole history takes a while, so that it's done in the background and the
 * result is saved: while it runs, or if it failed, questions are answered by null.
 */
class RwkvEngine(
    val model: RwkvModelFile,
    private val store: RwkvModelStore,
    private val directory: RwkvDirectory,
    private val source: RwkvReviewSource,
    private val scope: CoroutineScope
) {

    private val mutex = Mutex()
    private var session: Session? = null
    private var buildJob: Job? = null
    private var failures = 0

    private val _status = MutableStateFlow<RwkvStatus>(RwkvStatus.Idle)
    val status: StateFlow<RwkvStatus> = _status.asStateFlow()

    private val cacheName = "states-${model.sha256}.bin"

    /** Prepares the states if needed, without waiting for them. */
    fun start() {
        if (session == null && buildJob?.isActive != true && failures <= MAX_RETRIES) {
            launchBuild(useCache = true)
        }
    }

    /** Reads the whole history again. */
    fun rebuild() {
        failures = 0
        launchBuild(useCache = false)
    }

    /** Forgets everything, for example when the user restores a backup. */
    suspend fun reset() {
        buildJob?.cancel()
        mutex.withLock {
            session = null
            failures = 0
            _status.value = RwkvStatus.Idle
        }
    }

    /** Chance to recall each card if it's shown at [now]. Cards without reviews are left out. */
    suspend fun recall(keys: Collection<SrsCardKey>, now: Instant): Map<SrsCardKey, Float>? =
        withSession { session ->
            val day = session.calendar.dayNumber(now)
            val requests = keys.distinct()
                .map { it to session.reference(it, deckId = null) }
                .filter { (_, ref) -> session.history.hasReviews(ref) }
            session.inParallel(requests) { predictor, (key, ref) ->
                val recall = predictor.recall(ref, now.toEpochMilliseconds(), day)
                check(!recall.isNaN()) { "Invalid prediction" }
                key to recall
            }.toMap()
        }

    /** Forgetting curves of the card after each possible answer, from Again to Easy. */
    suspend fun curvesAfterAnswer(
        key: SrsCardKey,
        deckId: Long?,
        now: Instant
    ): List<RwkvCurve>? = withSession { session ->
        val ref = session.reference(key, deckId)
        val day = session.calendar.dayNumber(now)
        session.predictor(0).curvesAfterAnswer(ref, now.toEpochMilliseconds(), day)
    }

    /** Forgetting curves since the last review of each card. */
    suspend fun currentCurves(keys: Collection<SrsCardKey>): Map<SrsCardKey, RwkvCurve>? =
        withSession { session ->
            keys.mapNotNull { key ->
                session.history.currentCurve(session.reference(key, null))?.let { key to it }
            }.toMap()
        }

    private suspend fun <T> withSession(block: suspend (Session) -> T): T? {
        // L'état décide, pas la tâche : elle reste active un court instant après avoir annoncé « prêt »
        if (_status.value is RwkvStatus.Building) return null
        return mutex.withLock {
            val current = session
            if (current == null) {
                start()
                return@withLock null
            }
            try {
                withContext(Dispatchers.Default) {
                    if (current.catchUp()) {
                        block(current).also { failures = 0 }
                    } else {
                        // The past changed: something was reset, imported or deleted
                        launchBuild(useCache = false)
                        null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onFailure(e)
                null
            }
        }
    }

    /** Tries once more from scratch, then gives up until the user asks for it. */
    private fun onFailure(error: Throwable) {
        Logger.d("RWKV failure: $error")
        session = null
        failures++
        if (failures <= MAX_RETRIES) launchBuild(useCache = false)
        else _status.value = RwkvStatus.Failed(error.message ?: error.toString())
    }

    private fun launchBuild(useCache: Boolean) {
        buildJob?.cancel()
        _status.value = RwkvStatus.Building(0f)
        buildJob = scope.launch(Dispatchers.Default) {
            mutex.withLock {
                try {
                    session = null
                    session = try {
                        build(useCache)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Logger.d("RWKV build failure, trying again: $e")
                        build(useCache = false)
                    }
                    // Une lecture remplacée par une autre ne doit pas s'annoncer prête
                    ensureActive()
                    _status.value = RwkvStatus.Ready
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Logger.d("RWKV build failure: $e")
                    failures = MAX_RETRIES + 1
                    _status.value = RwkvStatus.Failed(e.message ?: e.toString())
                }
            }
        }
    }

    private suspend fun build(useCache: Boolean): Session {
        val loadedModel = store.load(model)
        val calendar = source.calendar()
        val resets = source.resets()
        val reviews = source.all()

        val cached = if (useCache) readCache(loadedModel, calendar, resets, reviews) else null
        val session = cached ?: Session(RwkvHistory(loadedModel), calendar, resets)

        val alreadyRead = session.count.toInt()
        for (index in alreadyRead until reviews.size) {
            session.commit(reviews[index])
            if (index % PROGRESS_STEP == 0) {
                coroutineContext.ensureActive()
                _status.value = RwkvStatus.Building(index.toFloat() / reviews.size)
            }
        }
        if (reviews.size - alreadyRead >= REVIEWS_BETWEEN_SAVES || cached == null) {
            writeCache(session)
        }
        return session
    }

    private inner class Session(
        val history: RwkvHistory,
        val calendar: StudyCalendar,
        val resets: Map<SrsCardKey, Instant>
    ) {

        private val lastDecks = HashMap<SrsCardKey, Long>()
        private val predictors = ArrayList<RwkvHistory.Predictor>()

        /** Reviews seen so far, including the ones ignored because of a reset */
        var count = 0L
        var hash = 0L
        var lastTimestamp: Instant = Instant.DISTANT_PAST

        fun predictor(index: Int): RwkvHistory.Predictor {
            while (predictors.size <= index) predictors.add(history.Predictor())
            return predictors[index]
        }

        fun reference(key: SrsCardKey, deckId: Long?): RwkvCardRef =
            rwkvCardRef(history.entities, key, deckId ?: lastDecks[key])

        fun see(item: ReviewHistoryItem) {
            count++
            hash = nextHash(hash, item)
            if (item.timestamp > lastTimestamp) lastTimestamp = item.timestamp
            lastDecks[item.cardKey()] = item.deckId
        }

        fun commit(item: ReviewHistoryItem) {
            see(item)
            val review = rwkvReview(history.entities, item, calendar, resets) ?: return
            history.commit(review)
        }

        /** Reads the latest reviews, false when older ones changed */
        suspend fun catchUp(): Boolean {
            val currentCalendar = source.calendar()
            if (currentCalendar.dayStart != calendar.dayStart ||
                currentCalendar.timeZone.id != calendar.timeZone.id ||
                source.resets() != resets
            ) return false

            val total = source.count()
            if (total == count) return true
            val latest = if (count == 0L) source.all() else source.after(lastTimestamp)
            if (count + latest.size != total) return false
            latest.forEach { commit(it) }
            return true
        }

        suspend fun <T, R> inParallel(
            items: List<T>,
            block: (RwkvHistory.Predictor, T) -> R
        ): List<R> {
            if (items.isEmpty()) return emptyList()
            val workers = (items.size / MIN_ITEMS_PER_WORKER).coerceIn(1, MAX_WORKERS)
            val chunkSize = (items.size + workers - 1) / workers
            return coroutineScope {
                items.chunked(chunkSize).mapIndexed { index, chunk ->
                    val predictor = predictor(index)
                    async(Dispatchers.Default) {
                        chunk.map {
                            ensureActive()
                            block(predictor, it)
                        }
                    }
                }.awaitAll().flatten()
            }
        }

    }

    private suspend fun writeCache(session: Session) = withContext(Dispatchers.IO) {
        try {
            directory.write(cacheName) { sink ->
                val header = cacheHeader(session.calendar, session.resets).encodeToByteArray()
                sink.writeInt(header.size)
                sink.write(header)
                sink.writeLong(session.count)
                sink.writeLong(session.hash)
                session.history.write(sink)
                sink.writeInt(CACHE_END)
            }
        } catch (e: Exception) {
            // Only costs time at the next start
            Logger.d("Can't save RWKV states: $e")
        }
    }

    /** Null when the saved states don't match the current history anymore. */
    private suspend fun readCache(
        loadedModel: RwkvModel,
        calendar: StudyCalendar,
        resets: Map<SrsCardKey, Instant>,
        reviews: List<ReviewHistoryItem>
    ): Session? = withContext(Dispatchers.IO) {
        try {
            val file = directory.file(cacheName)
            if (!SystemFileSystem.exists(file)) return@withContext null
            SystemFileSystem.source(file).buffered().use { source ->
                val header = cacheHeader(calendar, resets).encodeToByteArray()
                if (source.readInt() != header.size) return@withContext null
                if (!source.readByteArray(header.size).contentEquals(header)) {
                    return@withContext null
                }
                val count = source.readLong()
                val hash = source.readLong()
                if (count > reviews.size) return@withContext null

                val history = RwkvHistory(loadedModel)
                val session = Session(history, calendar, resets)
                for (index in 0 until count.toInt()) session.see(reviews[index])
                if (session.hash != hash) return@withContext null

                history.read(source)
                if (source.readInt() != CACHE_END) return@withContext null
                session
            }
        } catch (e: Exception) {
            Logger.d("Can't read RWKV states: $e")
            null
        }
    }

    private fun cacheHeader(
        calendar: StudyCalendar,
        resets: Map<SrsCardKey, Instant>
    ): String {
        val resetsHash = resets.entries
            .map { (key, time) ->
                "${key.practiceType}:${key.itemKey}:${time.toEpochMilliseconds()}"
            }
            .sorted()
            .joinToString("\n")
            .let { sha256Hex(it.encodeToByteArray()) }
        return listOf(
            CACHE_VERSION,
            RwkvFeatures.VERSION,
            model.sha256,
            calendar.timeZone.id,
            calendar.dayStart,
            resetsHash
        ).joinToString("|")
    }

    companion object {

        private const val MAX_RETRIES = 1
        private const val MAX_WORKERS = 4
        private const val MIN_ITEMS_PER_WORKER = 8
        private const val PROGRESS_STEP = 64
        private const val REVIEWS_BETWEEN_SAVES = 200
        private const val CACHE_VERSION = 1
        private const val CACHE_END = 0x52574B56

        private fun nextHash(previous: Long, item: ReviewHistoryItem): Long {
            var hash = previous
            fun add(value: Long) {
                hash = (hash xor value) * 0x100000001b3L
                hash = hash xor (hash ushr 32)
            }
            item.key.forEach { add(it.code.toLong()) }
            add(item.practiceType)
            add(item.timestamp.toEpochMilliseconds())
            add(item.duration.inWholeMilliseconds)
            add(item.grade.toLong())
            return hash
        }

    }

}

/** Letters and words are the notes of the model, practice types its presets. */
internal fun rwkvCardRef(entities: RwkvEntities, key: SrsCardKey, deckId: Long?): RwkvCardRef {
    val type = if (key.practiceType < FIRST_VOCAB_PRACTICE_TYPE) "letter" else "word"
    return entities.ref(
        card = "${key.practiceType}:${key.itemKey}",
        note = "$type:${key.itemKey}",
        deck = "$type:${deckId ?: "none"}",
        preset = key.practiceType.toString()
    )
}

/** Null for a review that must be ignored, because the card was reset later. */
internal fun rwkvReview(
    entities: RwkvEntities,
    item: ReviewHistoryItem,
    calendar: StudyCalendar,
    resets: Map<SrsCardKey, Instant>
): RwkvReview? {
    val key = item.cardKey()
    if (item.grade !in 1..4) return null
    if (resets[key]?.let { item.timestamp <= it } == true) return null
    return RwkvReview(
        ref = rwkvCardRef(entities, key, item.deckId),
        answeredAtMillis = item.timestamp.toEpochMilliseconds(),
        day = calendar.dayNumber(item.timestamp),
        durationMillis = item.duration.inWholeMilliseconds.coerceIn(0, MAX_DURATION_MILLIS),
        rating = item.grade
    )
}

private const val FIRST_VOCAB_PRACTICE_TYPE = 10L
private const val MAX_DURATION_MILLIS = 60_000L
