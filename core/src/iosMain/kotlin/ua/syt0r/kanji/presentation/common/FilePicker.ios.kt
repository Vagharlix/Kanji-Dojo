package ua.syt0r.kanji.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.interop.LocalUIViewController
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypeData
import platform.darwin.NSObject
import ua.syt0r.kanji.core.file.PlatformFile

@Composable
actual fun rememberFilePicker(onFilePicked: (PlatformFile) -> Unit): () -> Unit {
    val callback by rememberUpdatedState(onFilePicked)
    val viewController = LocalUIViewController.current
    // The picker only keeps a weak reference to its delegate
    val delegate = remember { FilePickerDelegate { callback(PlatformFile(it)) } }
    return {
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypeData),
            asCopy = true
        )
        picker.delegate = delegate
        viewController.presentViewController(picker, animated = true, completion = null)
    }
}

private class FilePickerDelegate(
    private val onPicked: (String) -> Unit
) : NSObject(), UIDocumentPickerDelegateProtocol {

    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>
    ) {
        (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.path?.let(onPicked)
    }

}
