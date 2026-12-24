package ua.syt0r.kanji.core.srs.fsrs

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.core.user_data.preferences.PreferencesInstantDueDates
import ua.syt0r.kanji.core.user_data.preferences.PreferencesReviewOrder
import ua.syt0r.kanji.core.user_data.preferences.PreferencesSchedulerMode
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Everything the user can choose about scheduling. */
data class FsrsConfiguration(
    val fsrs: Fsrs7,
    val parameters: List<Double>,
    val desiredRetention: Double,
    val maxInterval: Duration,
    val passFailMode: Boolean,
    val learningSteps: List<Duration> = emptyList(),
    val relearningSteps: List<Duration> = emptyList(),
    /** How early a learning card may be shown when there is nothing else to study */
    val learnAheadLimit: Duration = DEFAULT_LEARN_AHEAD_MINUTES.minutes,
    val sameDayIntervals: Boolean = true,
    val loadBalancing: Boolean = true,
    val mode: PreferencesSchedulerMode = PreferencesSchedulerMode.Fsrs7,
    val reviewOrder: PreferencesReviewOrder = PreferencesReviewOrder.DueDate,
    val instant: InstantConfiguration = InstantConfiguration(),
    val orderedCurveAnswers: Boolean = true
) {

    val usesCurve: Boolean = mode.usesCurve(instant.dueDates)

    fun scheduler(fuzz: ReviewFuzz = ReviewFuzz.None): FsrsScheduler = DefaultFsrsScheduler(
        fsrs = fsrs,
        maxInterval = maxInterval,
        learningSteps = learningSteps,
        relearningSteps = relearningSteps,
        sameDayIntervals = sameDayIntervals,
        fuzz = fuzz
    )

    /** The card waits for a delay chosen by the user, that no model can change */
    fun isOnStep(card: FsrsCard): Boolean = when (card.status) {
        FsrsCardStatus.Learning -> card.step < learningSteps.size
        FsrsCardStatus.Relearning -> card.step < relearningSteps.size
        FsrsCardStatus.New, FsrsCardStatus.Review -> false
    }

}

/** Intervals come from RWKV-Curve, directly or as the dates saved by RWKV-Instant */
fun PreferencesSchedulerMode.usesCurve(instantDueDates: PreferencesInstantDueDates): Boolean =
    when (this) {
        PreferencesSchedulerMode.Fsrs7 -> false
        PreferencesSchedulerMode.RwkvCurve -> true
        PreferencesSchedulerMode.RwkvInstant ->
            instantDueDates == PreferencesInstantDueDates.RwkvCurve
    }

data class InstantConfiguration(
    val dueDates: PreferencesInstantDueDates = PreferencesInstantDueDates.Fsrs7,
    val minAnswersBetweenRepeats: Int = 5,
    val minTimeBetweenRepeats: Duration = 30.seconds,
    val sameDayReviews: Boolean = true,
    val sameDayIgnoresLimit: Boolean = false,
    val minimumReviews: Int = 0,
    val newCardsIgnoreMinimum: Boolean = false
)

interface FsrsConfigurationRepository {
    val changes: Flow<Unit>
    suspend fun get(): FsrsConfiguration
}

class DefaultFsrsConfigurationRepository(
    private val appPreferences: PreferencesContract.AppPreferences
) : FsrsConfigurationRepository {

    private var cached: Pair<List<Double>, Fsrs7>? = null

    override val changes: Flow<Unit> = with(appPreferences) {
        listOf(
            fsrsParameters,
            desiredRetentionPercent,
            fsrsMaxIntervalDays,
            passFailMode,
            fsrsLearningSteps,
            fsrsRelearningSteps,
            learnAheadMinutes,
            sameDayIntervals,
            loadBalancing,
            schedulerMode,
            reviewOrder,
            instantDueDates,
            instantMinAnswersBetweenRepeats,
            instantMinSecondsBetweenRepeats,
            instantSameDayReviews,
            instantSameDayIgnoresLimit,
            instantMinimumReviews,
            instantNewCardsIgnoreMinimum,
            curveOrderedAnswers
        )
    }.map { property -> property.onModified.map { } }.merge()

    override suspend fun get(): FsrsConfiguration {
        val parsed = FsrsParameters.parse(appPreferences.fsrsParameters.get())
        val parameters = parsed ?: Fsrs7.DEFAULT_PARAMETERS
        val fsrs = cached?.takeIf { it.first == parameters }?.second
            ?: Fsrs7(parameters).also { cached = parameters to it }
        return FsrsConfiguration(
            fsrs = fsrs,
            parameters = parameters,
            desiredRetention = (appPreferences.desiredRetentionPercent.get() / 100.0)
                .coerceIn(MIN_DESIRED_RETENTION, MAX_DESIRED_RETENTION),
            maxInterval = appPreferences.fsrsMaxIntervalDays.get()
                .coerceIn(MIN_MAX_INTERVAL_DAYS, MAX_MAX_INTERVAL_DAYS)
                .days,
            passFailMode = appPreferences.passFailMode.get(),
            learningSteps = FsrsSteps.parse(appPreferences.fsrsLearningSteps.get()).orEmpty(),
            relearningSteps = FsrsSteps.parse(appPreferences.fsrsRelearningSteps.get()).orEmpty(),
            learnAheadLimit = appPreferences.learnAheadMinutes.get()
                .coerceIn(0, MAX_LEARN_AHEAD_MINUTES)
                .minutes,
            sameDayIntervals = appPreferences.sameDayIntervals.get(),
            loadBalancing = appPreferences.loadBalancing.get(),
            mode = appPreferences.schedulerMode.get(),
            reviewOrder = appPreferences.reviewOrder.get(),
            instant = InstantConfiguration(
                dueDates = appPreferences.instantDueDates.get(),
                minAnswersBetweenRepeats = appPreferences.instantMinAnswersBetweenRepeats.get()
                    .coerceAtLeast(0),
                minTimeBetweenRepeats = appPreferences.instantMinSecondsBetweenRepeats.get()
                    .coerceAtLeast(0)
                    .seconds,
                sameDayReviews = appPreferences.instantSameDayReviews.get(),
                sameDayIgnoresLimit = appPreferences.instantSameDayIgnoresLimit.get(),
                minimumReviews = appPreferences.instantMinimumReviews.get().coerceAtLeast(0),
                newCardsIgnoreMinimum = appPreferences.instantNewCardsIgnoreMinimum.get()
            ),
            orderedCurveAnswers = appPreferences.curveOrderedAnswers.get()
        )
    }

}

/** Délais éprouvés : un rappel presque immédiat, puis un second avant la révision en jours */
const val DEFAULT_LEARNING_STEPS = "1m 10m"
const val DEFAULT_RELEARNING_STEPS = "10m"

const val DEFAULT_LEARN_AHEAD_MINUTES = 20
const val MAX_LEARN_AHEAD_MINUTES = 120

const val MIN_MAX_INTERVAL_DAYS = 1
const val MAX_MAX_INTERVAL_DAYS = 36500

object FsrsParameters {

    /** Parses comma/space separated parameters, null if invalid or empty. */
    fun parse(text: String): List<Double>? {
        val values = text.split(',', ' ', '\n', '\t', ';')
            .filter { it.isNotBlank() }
            .map { it.trim().toDoubleOrNull() ?: return null }
        if (values.size != Fsrs7.PARAMETERS_COUNT) return null
        if (values.any { it.isNaN() || it.isInfinite() }) return null
        // Store the clipped values so they are exactly what the model uses
        return Fsrs7.clip(values).toList()
    }

    /** Fixed-point with up to 4 decimals (never scientific notation, e.g. 0.0006). */
    fun format(parameters: List<Double>): String {
        return parameters.joinToString(", ") { value ->
            val scaled = (kotlin.math.abs(value) * 10000).roundToLong()
            val sign = if (value < 0 && scaled != 0L) "-" else ""
            val fraction = (scaled % 10000).toString().padStart(4, '0').trimEnd('0')
            "$sign${scaled / 10000}.${fraction.ifEmpty { "0" }}"
        }
    }

}

/** Step lists, e.g. "1m 10m 1h". A number without unit means minutes. */
object FsrsSteps {

    private const val MAX_STEPS = 20
    private val MIN_STEP = 1.seconds
    private val MAX_STEP = 365.days

    private val stepRegex = Regex("""^(\d+(?:\.\d+)?)([smhd]?)$""")

    /** Empty list for blank text, null if any step is invalid. */
    fun parse(text: String): List<Duration>? {
        return text.split(' ', ',', '\n', '\t')
            .filter { it.isNotBlank() }
            .map { token ->
                val match = stepRegex.matchEntire(token.trim().lowercase()) ?: return null
                val value = match.groupValues[1].toDouble()
                val duration = when (match.groupValues[2]) {
                    "s" -> value.seconds
                    "h" -> value.hours
                    "d" -> value.days
                    else -> value.minutes
                }
                if (duration < MIN_STEP || duration > MAX_STEP) return null
                duration
            }
            .takeIf { steps -> steps.size <= MAX_STEPS }
    }

    fun format(steps: List<Duration>): String = steps.joinToString(" ") { step ->
        val seconds = step.inWholeSeconds
        when {
            seconds % 86400 == 0L -> "${seconds / 86400}d"
            seconds % 3600 == 0L -> "${seconds / 3600}h"
            seconds % 60 == 0L -> "${seconds / 60}m"
            else -> "${seconds}s"
        }
    }

}
