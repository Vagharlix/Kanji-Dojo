package ua.syt0r.kanji.presentation.common

import androidx.compose.runtime.Composable
import ua.syt0r.kanji.core.file.PlatformFile

/**
 * Lets the user choose any file of the device.
 * @return function that opens the picker, nothing happens if the user cancels
 */
@Composable
expect fun rememberFilePicker(onFilePicked: (PlatformFile) -> Unit): () -> Unit
