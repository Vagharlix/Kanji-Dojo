package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.presentation.common.MultiplatformDialog
import ua.syt0r.kanji.presentation.common.resources.string.resolveString
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.SettingsScreenContract

/** Réglage modifié dans une fenêtre avec un champ de texte. */
abstract class TextInputSettingItem<T : Any>(
    private val property: SuspendedProperty<T>,
    private val title: StringResource,
    private val description: StringResource,
    private val keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    private val placeholder: String? = null
) : SettingsScreenContract.ConfigurableListItem {

    private lateinit var value: MutableState<T>
    private lateinit var scope: CoroutineScope

    @Composable
    protected abstract fun summary(value: T): String

    protected abstract fun format(value: T): String

    /** `null` quand le texte n'est pas valable. */
    protected abstract fun parse(text: String): T?

    protected open fun filterInput(text: String): String = text

    /** Remplace la description quand le texte n'est pas valable ; `null` la garde. */
    @Composable
    protected open fun errorMessage(): String? = null

    override suspend fun prepare(coroutineScope: CoroutineScope) {
        scope = coroutineScope
        value = mutableStateOf(property.get())
        property.onModified
            .onEach { value.value = it }
            .launchIn(coroutineScope)
    }

    @Composable
    override fun content(mainNavigationState: MainNavigationState) {
        var showDialog by remember { mutableStateOf(false) }

        ListItem(
            headlineContent = { Text(stringResource(title)) },
            supportingContent = { Text(summary(value.value)) },
            modifier = Modifier.clip(MaterialTheme.shapes.medium)
                .fillMaxWidth()
                .clickable { showDialog = true }
        )

        if (showDialog) InputDialog(onDismiss = { showDialog = false })
    }

    @Composable
    private fun InputDialog(onDismiss: () -> Unit) {
        var text by remember { mutableStateOf(format(value.value)) }
        val parsed = parse(text)

        MultiplatformDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(title)) },
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = filterInput(it) },
                        singleLine = true,
                        isError = parsed == null,
                        placeholder = placeholder?.let { { Text(it) } },
                        keyboardOptions = keyboardOptions,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val error = if (parsed == null) errorMessage() else null
                    Text(
                        text = error ?: stringResource(description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (error != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            buttons = {
                TextButton(onClick = onDismiss) {
                    Text(resolveString { settings.pickerDialogCancel })
                }
                TextButton(
                    enabled = parsed != null,
                    onClick = {
                        val newValue = parsed ?: return@TextButton
                        value.value = newValue
                        scope.launch { property.set(newValue) }
                        onDismiss()
                    }
                ) {
                    Text(resolveString { settings.pickerDialogApply })
                }
            }
        )
    }

}
