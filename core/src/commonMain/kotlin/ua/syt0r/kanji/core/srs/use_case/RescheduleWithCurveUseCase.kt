package ua.syt0r.kanji.core.srs.use_case

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ua.syt0r.kanji.core.srs.SrsCard
import ua.syt0r.kanji.core.srs.SrsCardRepository
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.rwkv.RwkvCurveIntervals
import ua.syt0r.kanji.core.srs.rwkv.RwkvService
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days

/**
 * Moves the due date of review cards to the day when RWKV-Curve expects their recall to reach
 * the desired retention, counted from their last review. Nothing is added to the history.
 */
class RescheduleWithCurveUseCase(
    private val rwkvService: RwkvService,
    private val fsrsConfigurationRepository: FsrsConfigurationRepository,
    private val srsCardRepository: SrsCardRepository
) {

    /** @return number of moved cards, null when RWKV-Curve can't answer */
    suspend operator fun invoke(): Int? = withContext(Dispatchers.Default) {
        val configuration = fsrsConfigurationRepository.get()
        val maxDays = configuration.maxInterval.inWholeDays.coerceAtLeast(1)
        val cards = srsCardRepository.getAll()
            .filterValues { it.fsrsCard.status == FsrsCardStatus.Review }
        val curves = rwkvService.currentCurves(cards.keys) ?: return@withContext null

        val updated = curves.mapNotNull { (key, curve) ->
            val card = cards.getValue(key)
            val interval = RwkvCurveIntervals
                .interval(curve, configuration.desiredRetention, maxDays.toDouble())
                .takeIf { it.isFinite() }
                ?.roundToInt()
                ?.coerceIn(1, maxDays.toInt())
                ?.days
            if (interval == null || interval == card.interval) null
            else key to SrsCard(card.fsrsCard.copy(interval = interval))
        }.toMap()
        srsCardRepository.updateAll(updated)
        updated.size
    }

}
