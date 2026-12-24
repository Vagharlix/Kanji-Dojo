package ua.syt0r.kanji.core.srs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import kotlinx.datetime.daysUntil
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfiguration
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating
import ua.syt0r.kanji.core.srs.fsrs.ReviewFuzz
import ua.syt0r.kanji.core.srs.rwkv.RwkvCurveIntervals
import ua.syt0r.kanji.core.srs.rwkv.RwkvService
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.core.user_data.preferences.PreferencesSchedulerMode
import kotlin.time.Duration.Companion.days

interface SrsScheduler {

    fun newCard(): SrsCard

    /** What happens to the card for each answer given at [reviewTime]. */
    suspend fun answers(
        key: SrsCardKey,
        deckId: Long,
        card: SrsCard,
        reviewTime: Instant
    ): SrsAnswers

    /** @param cards the ones to ask RWKV-Instant about, if it's used */
    suspend fun studyRules(cards: Collection<SrsCardKey>, now: Instant): StudyRules

}

class DefaultSrsScheduler(
    private val fsrsConfigurationRepository: FsrsConfigurationRepository,
    private val srsCardRepository: SrsCardRepository,
    private val appPreferences: PreferencesContract.AppPreferences,
    private val rwkvService: RwkvService
) : SrsScheduler {

    override fun newCard(): SrsCard = SrsCard(FsrsCard.New)

    override suspend fun studyRules(cards: Collection<SrsCardKey>, now: Instant): StudyRules {
        val configuration = fsrsConfigurationRepository.get()
        return StudyRules(
            configuration = configuration,
            due = SrsDueRules(now, configuration.learnAheadLimit, calendar()),
            recall = when (configuration.mode) {
                PreferencesSchedulerMode.RwkvInstant -> rwkvService.recall(cards, now)
                else -> null
            }
        )
    }

    override suspend fun answers(
        key: SrsCardKey,
        deckId: Long,
        card: SrsCard,
        reviewTime: Instant
    ): SrsAnswers = withContext(Dispatchers.Default) {
        val configuration = fsrsConfigurationRepository.get()
        val calendar = calendar()
        val answers = configuration.scheduler(fuzz(configuration, calendar, key, card, reviewTime))
            .schedule(
                card = card.fsrsCard,
                reviewTime = reviewTime,
                desiredRetention = configuration.desiredRetention,
                modelIntervals = curveIntervals(configuration, key, deckId, reviewTime),
                isRepeatedToday = card.lastReview
                    ?.let { calendar.date(it) == calendar.date(reviewTime) }
                    ?: false
            )

        fun answer(rating: FsrsReviewRating, card: FsrsCard) =
            SrsAnswer(grade = rating.grade, card = SrsCard(card))

        SrsAnswers(
            again = answer(FsrsReviewRating.Again, answers.again),
            hard = answer(FsrsReviewRating.Hard, answers.hard),
            good = answer(FsrsReviewRating.Good, answers.good),
            easy = answer(FsrsReviewRating.Easy, answers.easy),
            passFailMode = configuration.passFailMode
        )
    }

    /** Null to use the intervals of FSRS-7, including when RWKV-Curve can't answer */
    private suspend fun curveIntervals(
        configuration: FsrsConfiguration,
        key: SrsCardKey,
        deckId: Long,
        now: Instant
    ): List<Double>? {
        if (!configuration.usesCurve) return null
        val curves = rwkvService.curvesAfterAnswer(key, deckId, now) ?: return null
        return RwkvCurveIntervals.intervals(
            curves = curves,
            desiredRetention = configuration.desiredRetention,
            maxDays = configuration.maxInterval.inWholeDays.toDouble(),
            ordered = configuration.orderedCurveAnswers
        ).takeIf { intervals -> intervals.all { it.isFinite() } }
    }

    private suspend fun fuzz(
        configuration: FsrsConfiguration,
        calendar: StudyCalendar,
        key: SrsCardKey,
        card: SrsCard,
        now: Instant
    ): ReviewFuzz {
        val load = when {
            configuration.loadBalancing -> reviewsPerDay(key.practiceType, calendar, now)
            else -> null
        }
        return ReviewFuzz.Seeded(
            // The same card gets the same day until it's answered
            seed = key.hashCode() * 1_000_003L + card.fsrsCard.repeats,
            load = load?.let { reviews -> { days -> reviews[days] ?: 0 } }
        )
    }

    /** Reviews of the same type by number of days from today */
    private suspend fun reviewsPerDay(
        practiceType: Long,
        calendar: StudyCalendar,
        now: Instant
    ): Map<Int, Int> {
        val today = calendar.date(now)
        return srsCardRepository.getAll()
            .filter { (key, card) -> key.practiceType == practiceType && card.interval >= 1.days }
            .mapNotNull { (_, card) -> card.expectedReview }
            .groupingBy { today.daysUntil(calendar.date(it)) }
            .eachCount()
    }

    private suspend fun calendar() = StudyCalendar(appPreferences.dailyResetTime.get())

}
