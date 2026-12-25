package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.fsrs.FsrsSteps
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.setting_fsrs_steps_description
import ua.syt0r.kanji.setting_fsrs_steps_invalid
import ua.syt0r.kanji.setting_fsrs_steps_none

/** Learning or relearning steps, e.g. "1m 10m". Empty lets FSRS-7 decide. */
class FsrsStepsSettingItem(
    property: SuspendedProperty<String>,
    title: StringResource,
    placeholder: String
) : TextInputSettingItem<String>(
    property = property,
    title = title,
    description = Res.string.setting_fsrs_steps_description,
    placeholder = placeholder
) {

    @Composable
    override fun summary(value: String): String =
        format(value).ifEmpty { stringResource(Res.string.setting_fsrs_steps_none) }

    override fun format(value: String): String =
        FsrsSteps.format(FsrsSteps.parse(value).orEmpty())

    override fun parse(text: String): String? = FsrsSteps.parse(text)?.let { FsrsSteps.format(it) }

    @Composable
    override fun errorMessage(): String = stringResource(Res.string.setting_fsrs_steps_invalid)

}
