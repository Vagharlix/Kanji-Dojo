package ua.syt0r.kanji.presentation.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import ua.syt0r.kanji.core.file.PlatformFile

@Composable
actual fun rememberFilePicker(onFilePicked: (PlatformFile) -> Unit): () -> Unit {
    val callback by rememberUpdatedState(onFilePicked)
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { callback(PlatformFile(it)) } }
    return { launcher.launch(arrayOf("*/*")) }
}
