package ua.syt0r.kanji.presentation.common

import androidx.compose.runtime.Composable
import ua.syt0r.kanji.core.file.PlatformFile
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

private fun chooseFile(
    type: PickedFileType,
    onFileChosen: (PlatformFile) -> Unit,
    showDialog: JFileChooser.() -> Int
) {
    val chooser = JFileChooser()
    if (type == PickedFileType.Zip) {
        chooser.fileFilter = FileNameExtensionFilter("Zip archive", "zip")
    }
    if (chooser.showDialog() == JFileChooser.APPROVE_OPTION) {
        onFileChosen(PlatformFile(chooser.selectedFile))
    }
}

@Composable
actual fun rememberFilePicker(
    type: PickedFileType,
    onFilePicked: (PlatformFile) -> Unit
): () -> Unit = { chooseFile(type, onFilePicked) { showOpenDialog(null) } }

@Composable
actual fun rememberFileCreator(
    type: PickedFileType,
    onFileCreated: (PlatformFile) -> Unit
): (suggestedName: String) -> Unit = { suggestedName ->
    chooseFile(type, onFileCreated) {
        selectedFile = File(suggestedName)
        showSaveDialog(null)
    }
}
