package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.presentation.common.AppFilterChip
import ua.syt0r.kanji.presentation.common.MultiplatformDialog
import ua.syt0r.kanji.presentation.common.resources.string.resolveString
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.SettingsSwitchRow

@Composable
internal fun SectionTitle(title: StringResource) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp)
    )
}

/** Null until the saved value is read */
@Composable
internal fun <T> SuspendedProperty<T>.collectValue(): State<T?> =
    produceState<T?>(initialValue = null, this) {
        value = get()
        onModified.collect { value = it }
    }

@Composable
internal fun SwitchRow(
    property: SuspendedProperty<Boolean>,
    title: StringResource,
    description: StringResource
) {
    val scope = rememberCoroutineScope()
    val isEnabled by property.collectValue()
    SettingsSwitchRow(
        title = stringResource(title),
        message = stringResource(description),
        isEnabled = isEnabled == true,
        onToggled = { scope.launch { property.set(!property.get()) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceRow(
    property: SuspendedProperty<T>,
    title: StringResource,
    description: StringResource,
    options: List<T>,
    name: (T) -> StringResource
) {
    val scope = rememberCoroutineScope()
    val selected by property.collectValue()
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = {
            Column {
                Text(stringResource(description))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { option ->
                        AppFilterChip(
                            selected = option == selected,
                            onClick = { scope.launch { property.set(option) } },
                            label = stringResource(name(option))
                        )
                    }
                }
            }
        }
    )
}

@Composable
internal fun NumberRow(
    property: SuspendedProperty<Int>,
    title: StringResource,
    description: StringResource,
    range: IntRange
) {
    val scope = rememberCoroutineScope()
    val current by property.collectValue()
    var showDialog by remember { mutableStateOf(false) }

    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(description)) },
        trailingContent = {
            Text(
                text = current?.toString().orEmpty(),
                style = MaterialTheme.typography.titleMedium
            )
        },
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable { showDialog = true }
    )

    if (!showDialog) return

    var text by remember { mutableStateOf(current?.toString().orEmpty()) }
    val parsed = text.toIntOrNull()?.takeIf { it in range }

    MultiplatformDialog(
        onDismissRequest = { showDialog = false },
        title = { Text(stringResource(title)) },
        content = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter { char -> char.isDigit() }.take(4) },
                singleLine = true,
                isError = parsed == null,
                supportingText = { Text("${range.first} – ${range.last}") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        },
        buttons = {
            TextButton(onClick = { showDialog = false }) {
                Text(resolveString { settings.pickerDialogCancel })
            }
            TextButton(
                enabled = parsed != null,
                onClick = {
                    parsed?.let { scope.launch { property.set(it) } }
                    showDialog = false
                }
            ) {
                Text(resolveString { settings.pickerDialogApply })
            }
        }
    )
}

@Composable
internal fun ConfirmationDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    MultiplatformDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        content = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(resolveString { settings.pickerDialogCancel })
            }
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(resolveString { settings.pickerDialogApply })
            }
        }
    )
}
