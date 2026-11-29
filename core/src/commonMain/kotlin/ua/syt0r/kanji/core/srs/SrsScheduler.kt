package ua.syt0r.kanji.core.srs

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating
import ua.syt0r.kanji.core.srs.fsrs.FsrsScheduler
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract

interface SrsScheduler {
    fun newCard(): SrsCard
    suspend fun answers(data: SrsCard, reviewTime: Instant): SrsAnswers
    suspend fun dueRules(now: Instant): SrsDueRules
}

class DefaultSrsScheduler(
    private val fsrsScheduler: FsrsScheduler,
    private val fsrsConfigurationRepository: FsrsConfigurationRepository,
    private val srsCardRepository: SrsCardRepository,
    private val appPreferences: PreferencesContract.AppPreferences
) : SrsScheduler {

    override fun newCard(): SrsCard = SrsCard(fsrsScheduler.newCard())

    override suspend fun dueRules(now: Instant): SrsDueRules {
        val configuration = fsrsConfigurationRepository.get()
        return SrsDueRules.create(
            now = now,
            learnAhead = configuration.learnAheadLimit,
            dayBoundaryScheduling = configuration.dayBoundaryScheduling,
            dailyResetTime = appPreferences.dailyResetTime.get()
        )
    }

    override suspend fun answers(
        data: SrsCard,
        reviewTime: Instant
    ): SrsAnswers {
        val configuration = fsrsConfigurationRepository.get()
        val dayLoad = scheduledReviewsPerDay(reviewTime)
        val answers = configuration.scheduler(dayLoad = { dayLoad[it] ?: 0 })
            .schedule(data.fsrsCard, reviewTime, configuration.desiredRetention)

        fun answer(rating: FsrsReviewRating, card: ua.syt0r.kanji.core.srs.fsrs.FsrsCard) =
            SrsAnswer(
                grade = rating.grade,
                card = SrsCard(card),
                displayInterval = answers.previewIntervals[rating] ?: card.interval
            )

        return SrsAnswers(
            again = answer(FsrsReviewRating.Again, answers.again),
            hard = answer(FsrsReviewRating.Hard, answers.hard),
            good = answer(FsrsReviewRating.Good, answers.good),
            easy = answer(FsrsReviewRating.Easy, answers.easy),
            passFailMode = configuration.passFailMode
        )
    }

    /** Reviews already scheduled after [now] per local day, for load balancing (like jiten.moe). */
    private suspend fun scheduledReviewsPerDay(now: Instant): Map<LocalDate, Int> {
        val timeZone = TimeZone.currentSystemDefault()
        return srsCardRepository.getAll().values
            .mapNotNull { card -> card.expectedReview?.takeIf { it > now } }
            .groupingBy { it.toLocalDateTime(timeZone).date }
            .eachCount()
    }

}
