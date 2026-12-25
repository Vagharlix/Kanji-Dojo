package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelFile
import ua.syt0r.kanji.presentation.common.AppOutlinedButton
import ua.syt0r.kanji.presentation.common.PickedFileType
import ua.syt0r.kanji.presentation.common.rememberFilePicker
import ua.syt0r.kanji.*

private const val INSTANT_MODEL_URL =
    "https://raw.githubusercontent.com/JSchoreels/anki/main/qt/aqt/rwkv_inference/sm113/weights.f32.bin"
private const val CURVE_MODEL_URL =
    "https://raw.githubusercontent.com/JSchoreels/anki/main/qt/aqt/rwkv_inference/sm118/weights.f32.bin"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelsSection(viewModel: SchedulerScreenViewModel) {
    val models by viewModel.models.collectAsState()
    val importState by viewModel.importState.collectAsState()
    val uriHandler = LocalUriHandler.current
    val openFilePicker = rememberFilePicker(PickedFileType.Any) { viewModel.import(it) }
    var modelToDelete by remember { mutableStateOf<RwkvModelFile?>(null) }

    SectionTitle(Res.string.scheduler_section_models)

    models.forEach { model ->
        ListItem(
            headlineContent = { Text(model.kind.title) },
            supportingContent = { Text(model.sha256.take(12)) },
            trailingContent = {
                IconButton(onClick = { modelToDelete = model }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(Res.string.scheduler_model_delete)
                    )
                }
            }
        )
    }

    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(Res.string.scheduler_models_description),
            style = MaterialTheme.typography.bodyMedium
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton(onClick = { uriHandler.openUri(INSTANT_MODEL_URL) }) {
                Text(stringResource(Res.string.scheduler_model_download_instant))
            }
            AppOutlinedButton(onClick = { uriHandler.openUri(CURVE_MODEL_URL) }) {
                Text(stringResource(Res.string.scheduler_model_download_curve))
            }
            AppOutlinedButton(
                enabled = importState != ImportState.Importing,
                onClick = openFilePicker
            ) {
                Text(stringResource(Res.string.scheduler_model_import))
            }
        }
        when (val state = importState) {
            ImportState.Idle, ImportState.Importing -> Unit
            is ImportState.Imported -> Text(
                text = stringResource(Res.string.scheduler_model_imported, state.kind.title),
                style = MaterialTheme.typography.bodyMedium
            )

            ImportState.InvalidFile -> Text(
                text = stringResource(Res.string.scheduler_model_invalid),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    modelToDelete?.let { model ->
        ConfirmationDialog(
            title = stringResource(Res.string.scheduler_model_delete),
            message = stringResource(Res.string.scheduler_model_delete_message, model.kind.title),
            onConfirm = { viewModel.delete(model) },
            onDismiss = { modelToDelete = null }
        )
    }
}
