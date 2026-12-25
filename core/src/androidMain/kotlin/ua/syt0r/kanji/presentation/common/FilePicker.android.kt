package ua.syt0r.kanji.presentation.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import ua.syt0r.kanji.core.file.PlatformFile

private val PickedFileType.mimeType: String
    get() = when (this) {
        PickedFileType.Any -> "*/*"
        PickedFileType.Zip -> "application/zip"
    }

@Composable
actual fun rememberFilePicker(
    type: PickedFileType,
    onFilePicked: (PlatformFile) -> Unit
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { onFilePicked(PlatformFile(it)) } }
    return { launcher.launch(arrayOf(type.mimeType)) }
}

@Composable
actual fun rememberFileCreator(
    type: PickedFileType,
    onFileCreated: (PlatformFile) -> Unit
): (suggestedName: String) -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(type.mimeType)
    ) { uri -> uri?.let { onFileCreated(PlatformFile(it)) } }
    return { launcher.launch(it) }
}
