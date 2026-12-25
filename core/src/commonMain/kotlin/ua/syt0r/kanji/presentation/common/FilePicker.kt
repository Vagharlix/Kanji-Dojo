package ua.syt0r.kanji.presentation.common

import androidx.compose.runtime.Composable
import ua.syt0r.kanji.core.file.PlatformFile

enum class PickedFileType { Any, Zip }

/**
 * Fait choisir un fichier de l'appareil.
 * La fonction renvoyée ouvre le sélecteur ; rien ne se passe si l'utilisateur annule.
 */
@Composable
expect fun rememberFilePicker(
    type: PickedFileType,
    onFilePicked: (PlatformFile) -> Unit
): () -> Unit

/** Comme [rememberFilePicker], pour un nouveau fichier dont on propose le nom. */
@Composable
expect fun rememberFileCreator(
    type: PickedFileType,
    onFileCreated: (PlatformFile) -> Unit
): (suggestedName: String) -> Unit
