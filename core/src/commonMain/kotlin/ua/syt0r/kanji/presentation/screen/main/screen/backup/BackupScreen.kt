package ua.syt0r.kanji.presentation.screen.main.screen.backup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import ua.syt0r.kanji.presentation.common.PickedFileType
import ua.syt0r.kanji.presentation.common.rememberFileCreator
import ua.syt0r.kanji.presentation.common.rememberFilePicker
import ua.syt0r.kanji.presentation.getMultiplatformViewModel
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState
import kotlin.time.Clock

@Composable
fun BackupScreen(
    navigationState: MainNavigationState,
    viewModel: BackupScreenViewModel = getMultiplatformViewModel()
) {

    val openFileCreator = rememberFileCreator(PickedFileType.Zip) { viewModel.createBackup(it) }
    val openFilePicker = rememberFilePicker(PickedFileType.Zip) { viewModel.readBackupInfo(it) }

    BackupScreenUI(
        state = viewModel.state.collectAsState(),
        onUpButtonClick = { navigationState.navigateBack() },
        createBackup = { openFileCreator(getDefaultBackupFileName()) },
        readBackup = openFilePicker,
        restoreFromBackup = { viewModel.restoreFromBackup() }
    )

}

private fun getDefaultBackupFileName(): String {
    val currentTime = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        .run { "$year-${month.number}-$day-$hour-$minute" }
    return "kanji-dojo-backup-${currentTime}.zip"
}
