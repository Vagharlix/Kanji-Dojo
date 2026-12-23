package ua.syt0r.kanji.core.srs.rwkv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.SrsCardRepository
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfiguration
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.core.user_data.preferences.PreferencesSchedulerMode

/** RWKV predictions for the scheduler. Null answers mean that FSRS-7 has to be used instead. */
interface RwkvService {

    /** State of what the chosen scheduler needs, [RwkvStatus.Idle] when it's FSRS-7 */
    val status: StateFlow<RwkvStatus>

    /** Emits when predictions become available or unavailable */
    val changes: Flow<Unit>

    suspend fun recall(keys: Collection<SrsCardKey>, now: Instant): Map<SrsCardKey, Float>?
    suspend fun curvesAfterAnswer(key: SrsCardKey, deckId: Long?, now: Instant): List<RwkvCurve>?
    suspend fun currentCurves(keys: Collection<SrsCardKey>): Map<SrsCardKey, RwkvCurve>?

    /** Reads the whole review history again */
    fun rebuild()

}

fun FsrsConfiguration.rwkvRoles(): Set<RwkvRole> = buildSet {
    if (mode == PreferencesSchedulerMode.RwkvInstant) add(RwkvRole.Instant)
    if (usesCurve) add(RwkvRole.Curve)
}

class DefaultRwkvService(
    private val store: RwkvModelStore,
    private val directory: RwkvDirectory,
    private val source: RwkvReviewSource,
    private val configurationRepository: FsrsConfigurationRepository,
    databaseReplacedFlow: Flow<Unit>,
    private val scope: CoroutineScope
) : RwkvService {

    private val enginesMutex = Mutex()
    private val engines = HashMap<String, RwkvEngine>()

    private val _status = MutableStateFlow<RwkvStatus>(RwkvStatus.Idle)
    override val status: StateFlow<RwkvStatus> = _status.asStateFlow()

    override val changes: Flow<Unit> = status
        .map { it == RwkvStatus.Ready }
        .distinctUntilChanged()
        .drop(1)
        .map { }

    init {
        scope.launch {
            combine(
                configurationRepository.changes.onStart { emit(Unit) },
                store.models
            ) { _, _ -> configurationRepository.get().rwkvRoles() }
                .collectLatest { roles -> followStatus(roles) }
        }
        databaseReplacedFlow
            .onEach {
                enginesMutex.withLock { engines.values.toList() }.forEach { engine ->
                    engine.reset()
                    engine.start()
                }
            }
            .launchIn(scope)
    }

    private suspend fun followStatus(roles: Set<RwkvRole>) {
        if (roles.isEmpty()) {
            _status.value = RwkvStatus.Idle
            return
        }
        val neededEngines = roles.map { engineFor(it) }
        if (neededEngines.any { it == null }) {
            _status.value = RwkvStatus.NoModel
            return
        }
        neededEngines.forEach { it!!.start() }
        combine(neededEngines.map { it!!.status }) { statuses -> worst(statuses.toList()) }
            .collect { _status.value = it }
    }

    private fun worst(statuses: List<RwkvStatus>): RwkvStatus =
        statuses.firstOrNull { it is RwkvStatus.Failed }
            ?: statuses.filterIsInstance<RwkvStatus.Building>().minByOrNull { it.progress }
            ?: statuses.firstOrNull { it == RwkvStatus.Idle }?.let { RwkvStatus.Building(0f) }
            ?: RwkvStatus.Ready

    private suspend fun engineFor(role: RwkvRole): RwkvEngine? {
        val model = store.modelFor(role) ?: return null
        return enginesMutex.withLock {
            engines.getOrPut(model.sha256) {
                RwkvEngine(model, store, directory, source, scope)
            }
        }
    }

    override suspend fun recall(
        keys: Collection<SrsCardKey>,
        now: Instant
    ): Map<SrsCardKey, Float>? = engineFor(RwkvRole.Instant)?.recall(keys, now)

    override suspend fun curvesAfterAnswer(
        key: SrsCardKey,
        deckId: Long?,
        now: Instant
    ): List<RwkvCurve>? = engineFor(RwkvRole.Curve)?.curvesAfterAnswer(key, deckId, now)

    override suspend fun currentCurves(
        keys: Collection<SrsCardKey>
    ): Map<SrsCardKey, RwkvCurve>? = engineFor(RwkvRole.Curve)?.currentCurves(keys)

    override fun rebuild() {
        scope.launch {
            configurationRepository.get().rwkvRoles()
                .mapNotNull { engineFor(it) }
                .distinct()
                .forEach { it.rebuild() }
        }
    }

}

class DefaultRwkvReviewSource(
    private val reviewHistoryRepository: ReviewHistoryRepository,
    private val srsCardRepository: SrsCardRepository,
    private val appPreferences: PreferencesContract.AppPreferences
) : RwkvReviewSource {

    override suspend fun count(): Long = reviewHistoryRepository.getTotalReviewsCount()

    override suspend fun all(): List<ReviewHistoryItem> =
        reviewHistoryRepository.getAllReviews().sortedBy { it.timestamp }

    override suspend fun after(time: Instant): List<ReviewHistoryItem> =
        reviewHistoryRepository.getReviews(time, Instant.DISTANT_FUTURE).sortedBy { it.timestamp }

    override suspend fun resets(): Map<SrsCardKey, Instant> =
        srsCardRepository.getResets().mapValues { (_, times) -> times.max() }

    override suspend fun calendar() = StudyCalendar(appPreferences.dailyResetTime.get())

}
