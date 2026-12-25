package ua.syt0r.kanji.core.user_data.database.sqldelight

import kotlin.concurrent.Volatile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.user_data.database.CachedUserDataState
import ua.syt0r.kanji.core.user_data.database.FsrsCardRepository
import ua.syt0r.kanji.core.user_data.database.ObservableRepository
import ua.syt0r.kanji.core.user_data.database.ObservableUserDataRepository
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import ua.syt0r.kanji.core.user_data.database.UserDataDatabaseContract
import ua.syt0r.kanji.core.user_data.db.Fsrs_card
import ua.syt0r.kanji.core.user_data.db.UserDataQueries
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

class SqlDelightFsrsCardRepository private constructor(
    observableRepository: ObservableUserDataRepository,
    private val cachedUserDataState: CachedUserDataState<RepoData>
) : FsrsCardRepository,
    ObservableRepository by observableRepository,
    UserDataDatabaseContract.TransactionScope by observableRepository {

    constructor(
        userDataDatabaseManager: UserDataDatabaseContract.Manager
    ) : this(
        ObservableUserDataRepository(userDataDatabaseManager),
        CachedUserDataState(
            debugTitle = "fsrs_cards",
            resetFlow = userDataDatabaseManager.databaseChangeEvents,
            provider = { userDataDatabaseManager.readTransaction { loadRepoDataFromDB() } }
        )
    )

    private val cacheMutex = Mutex()

    override suspend fun get(key: SrsCardKey): FsrsCard? {
        return getRepoData().cardsMap[key]
    }

    override suspend fun getAll(): Map<SrsCardKey, FsrsCard> {
        return getRepoData().cardsMap
    }

    override suspend fun saveAnswer(card: FsrsCard, review: ReviewHistoryItem) {
        val key = SrsCardKey(review.key, review.practiceType)
        updateCache { it + (key to card) }
        writeTransaction {
            upsertFsrsCard(covert(key, card))
            saveReview(review)
        }
    }

    override suspend fun updateAll(cards: Map<SrsCardKey, FsrsCard>) {
        updateCache { it + cards }
        writeTransaction { cards.forEach { (key, card) -> upsertFsrsCard(covert(key, card)) } }
    }

    override suspend fun reset(keys: Collection<SrsCardKey>, time: Instant) {
        updateCache { it - keys.toSet() }
        writeTransaction {
            keys.forEach { key ->
                deleteFsrsCard(key.itemKey, key.practiceType)
                insertFsrsCardReset(key.itemKey, key.practiceType, time.toEpochMilliseconds())
            }
        }
    }

    override suspend fun getResets(): Map<SrsCardKey, List<Instant>> = readTransaction {
        getFsrsCardResets().executeAsList()
            .groupBy(
                keySelector = { SrsCardKey(it.key, it.practice_type) },
                valueTransform = { Instant.fromEpochMilliseconds(it.timestamp) }
            )
            .mapValues { (_, times) -> times.sorted() }
    }

    private suspend fun getRepoData(): RepoData {
        return cachedUserDataState.data.value.await()
    }

    private suspend fun updateCache(
        change: (Map<SrsCardKey, FsrsCard>) -> Map<SrsCardKey, FsrsCard>
    ) {
        val repoData = getRepoData()
        cacheMutex.withLock { repoData.cardsMap = change(repoData.cardsMap) }
    }

    private fun covert(key: SrsCardKey, card: FsrsCard): Fsrs_card {
        card.params as FsrsCardParams.Existing
        return Fsrs_card(
            key = key.itemKey,
            practice_type = key.practiceType,
            status = card.status.ordinal.toLong(),
            stability = card.params.stability,
            difficulty = card.params.difficulty,
            lapses = card.lapses.toLong(),
            repeats = card.repeats.toLong(),
            last_review = card.lastReview!!.toEpochMilliseconds(),
            interval = card.interval.inWholeMilliseconds,
            short_stability = card.params.shortStability,
            step = card.step.toLong()
        )
    }

    /** La liste est remplacée, jamais modifiée : d'autres écrans peuvent être en train de la lire. */
    private class RepoData(
        @Volatile var cardsMap: Map<SrsCardKey, FsrsCard>
    )

    companion object {

        private val dbValueToSrcCardStatus: Map<Int, FsrsCardStatus> = FsrsCardStatus.entries
            .associateBy { it.ordinal }

        private fun UserDataQueries.loadRepoDataFromDB(): RepoData {
            val cardsMap = getFsrsCards().executeAsList()
                .associate { SrsCardKey(it.key, it.practice_type) to it.convert() }
            return RepoData(cardsMap)
        }

        private fun Fsrs_card.convert(): FsrsCard = FsrsCard(
            params = FsrsCardParams.Existing(
                difficulty = difficulty,
                stability = stability,
                // Negative value means the short-term stability was never calculated
                shortStability = short_stability.takeIf { it > 0 } ?: stability,
                reviewTime = Instant.fromEpochMilliseconds(last_review)
            ),
            status = dbValueToSrcCardStatus.getValue(status.toInt()),
            interval = interval.milliseconds,
            lapses = lapses.toInt(),
            repeats = repeats.toInt(),
            step = step.toInt()
        )

    }

}