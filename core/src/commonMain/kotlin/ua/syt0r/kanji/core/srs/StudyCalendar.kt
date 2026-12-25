package ua.syt0r.kanji.core.srs

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Study days, which start at the time chosen by the user instead of midnight. */
class StudyCalendar(
    val dayStart: LocalTime,
    val timeZone: TimeZone = TimeZone.currentSystemDefault()
) {

    fun date(instant: Instant): LocalDate {
        val local = instant.toLocalDateTime(timeZone)
        return if (local.time < dayStart) local.date.minus(1, DateTimeUnit.DAY) else local.date
    }

    fun start(date: LocalDate): Instant =
        LocalDateTime(date, dayStart).toInstant(timeZone)

    fun dayNumber(instant: Instant): Int = date(instant).toEpochDays().toInt()

}
