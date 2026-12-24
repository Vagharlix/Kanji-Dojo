package ua.syt0r.kanji.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import ua.syt0r.kanji.core.file.PlatformFile
import javax.swing.JFileChooser

@Composable
actual fun rememberFilePicker(onFilePicked: (PlatformFile) -> Unit): () -> Unit {
    val callback by rememberUpdatedState(onFilePicked)
    return {
        val chooser = JFileChooser()
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            callback(PlatformFile(chooser.selectedFile))
        }
    }
}
