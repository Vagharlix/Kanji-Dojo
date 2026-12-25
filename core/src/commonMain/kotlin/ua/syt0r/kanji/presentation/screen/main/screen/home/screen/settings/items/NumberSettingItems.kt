package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.fsrs.MAX_LEARN_AHEAD_MINUTES
import ua.syt0r.kanji.core.srs.fsrs.MAX_MAX_INTERVAL_DAYS
import ua.syt0r.kanji.core.srs.fsrs.MIN_MAX_INTERVAL_DAYS
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.setting_fsrs_max_interval_description
import ua.syt0r.kanji.setting_fsrs_max_interval_invalid
import ua.syt0r.kanji.setting_fsrs_max_interval_item
import ua.syt0r.kanji.setting_fsrs_max_interval_value
import ua.syt0r.kanji.setting_learn_ahead_description
import ua.syt0r.kanji.setting_learn_ahead_item
import ua.syt0r.kanji.setting_learn_ahead_value

/** @param summary texte du réglage, avec le nombre à insérer */
abstract class NumberSettingItem(
    property: SuspendedProperty<Int>,
    title: StringResource,
    description: StringResource,
    private val summary: StringResource,
    private val range: IntRange,
    private val maxDigits: Int
) : TextInputSettingItem<Int>(
    property = property,
    title = title,
    description = description,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
) {

    @Composable
    override fun summary(value: Int): String = stringResource(summary, value)

    override fun format(value: Int): String = value.toString()

    override fun parse(text: String): Int? = text.toIntOrNull()?.takeIf { it in range }

    override fun filterInput(text: String): String = text.filter { it.isDigit() }.take(maxDigits)

}

class MaxIntervalSettingItem(
    appPreferences: PreferencesContract.AppPreferences
) : NumberSettingItem(
    property = appPreferences.fsrsMaxIntervalDays,
    title = Res.string.setting_fsrs_max_interval_item,
    description = Res.string.setting_fsrs_max_interval_description,
    summary = Res.string.setting_fsrs_max_interval_value,
    range = MIN_MAX_INTERVAL_DAYS..MAX_MAX_INTERVAL_DAYS,
    maxDigits = 5
) {

    @Composable
    override fun errorMessage(): String = stringResource(
        Res.string.setting_fsrs_max_interval_invalid,
        MIN_MAX_INTERVAL_DAYS,
        MAX_MAX_INTERVAL_DAYS
    )

}

/** Learn ahead limit, in minutes. */
class LearnAheadSettingItem(
    appPreferences: PreferencesContract.AppPreferences
) : NumberSettingItem(
    property = appPreferences.learnAheadMinutes,
    title = Res.string.setting_learn_ahead_item,
    description = Res.string.setting_learn_ahead_description,
    summary = Res.string.setting_learn_ahead_value,
    range = 0..MAX_LEARN_AHEAD_MINUTES,
    maxDigits = 4
)
