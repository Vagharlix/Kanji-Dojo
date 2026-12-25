package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.SettingsScreenContract
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.SettingsSwitchRow

/** A simple on/off preference shown with a switch. */
class BooleanPreferenceSettingItem(
    private val property: SuspendedProperty<Boolean>,
    private val title: StringResource,
    private val description: StringResource
) : SettingsScreenContract.ConfigurableListItem {

    private lateinit var enabled: MutableState<Boolean>
    private lateinit var scope: CoroutineScope

    override suspend fun prepare(coroutineScope: CoroutineScope) {
        scope = coroutineScope
        enabled = mutableStateOf(property.get())
        property.onModified
            .onEach { enabled.value = it }
            .launchIn(coroutineScope)
    }

    @Composable
    override fun content(mainNavigationState: MainNavigationState) {
        SettingsSwitchRow(
            title = stringResource(title),
            message = stringResource(description),
            isEnabled = enabled.value,
            onToggled = {
                val newValue = !enabled.value
                enabled.value = newValue
                scope.launch { property.set(newValue) }
            }
        )
    }

}
