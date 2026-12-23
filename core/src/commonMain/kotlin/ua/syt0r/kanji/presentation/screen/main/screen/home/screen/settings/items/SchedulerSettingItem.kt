package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.core.user_data.preferences.PreferencesSchedulerMode
import ua.syt0r.kanji.presentation.screen.main.MainDestination
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.SettingsScreenContract
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.SettingsTextButton
import ua.syt0r.kanji.setting_scheduler_item

/** Opens the choice between FSRS-7 and RWKV. */
class SchedulerSettingItem(
    private val appPreferences: PreferencesContract.AppPreferences
) : SettingsScreenContract.ConfigurableListItem {

    private lateinit var mode: MutableState<PreferencesSchedulerMode>

    override suspend fun prepare(coroutineScope: CoroutineScope) {
        mode = mutableStateOf(appPreferences.schedulerMode.get())
        appPreferences.schedulerMode.onModified
            .onEach { mode.value = it }
            .launchIn(coroutineScope)
    }

    @Composable
    override fun content(mainNavigationState: MainNavigationState) {
        SettingsTextButton(
            title = stringResource(Res.string.setting_scheduler_item),
            subtitle = when (mode.value) {
                PreferencesSchedulerMode.Fsrs7 -> "FSRS-7"
                PreferencesSchedulerMode.RwkvInstant -> "RWKV-Instant"
                PreferencesSchedulerMode.RwkvCurve -> "RWKV-Curve"
            },
            onClick = { mainNavigationState.navigate(MainDestination.Scheduler) }
        )
    }

}
