package ua.syt0r.kanji.presentation.screen.main.screen.backup

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ua.syt0r.kanji.core.backup.BackupManager
import ua.syt0r.kanji.core.file.PlatformFile
import ua.syt0r.kanji.core.toLocalDateTime
import ua.syt0r.kanji.core.user_data.db.UserDataDatabase
import ua.syt0r.kanji.presentation.screen.main.screen.backup.BackupScreenContract.ScreenState
import kotlin.time.Instant

class BackupScreenViewModel(
    private val viewModelScope: CoroutineScope,
    private val backupManager: BackupManager,
) {

    private val screenStateFlow = MutableStateFlow<ScreenState>(ScreenState.Idle)
    val state: StateFlow<ScreenState> = screenStateFlow

    fun createBackup(file: PlatformFile) {
        screenStateFlow.value = ScreenState.UninterruptibleLoading

        viewModelScope.launch {

            screenStateFlow.value = runCatching {
                backupManager.backupTo(file)
                ScreenState.ActionCompleted
            }.getOrElse {
                ScreenState.Error(it.message)
            }
        }
    }

    fun readBackupInfo(file: PlatformFile) {
        screenStateFlow.value = ScreenState.Loading

        viewModelScope.launch {
            screenStateFlow.value = runCatching {
                val backupInfo = backupManager.readInfoFrom(file)

                val currentDbVersion = UserDataDatabase.Schema.version
                if (backupInfo.databaseVersion > currentDbVersion)
                    throw IllegalStateException("Can't import database with newer schema (${backupInfo.databaseVersion}) than current ($currentDbVersion)")

                ScreenState.RestoreConfirmation(
                    file = file,
                    currentDbVersion = currentDbVersion,
                    backupDbVersion = backupInfo.databaseVersion,
                    backupCreateTimestamp = Instant
                        .fromEpochMilliseconds(backupInfo.backupCreateTimestamp)
                        .toLocalDateTime()
                )
            }.getOrElse {
                ScreenState.Error(it.message)
            }
        }
    }

    fun restoreFromBackup() {
        val currentScreenState = screenStateFlow.value as? ScreenState.RestoreConfirmation
            ?: return

        screenStateFlow.value = ScreenState.UninterruptibleLoading
        viewModelScope.launch {
            screenStateFlow.value = runCatching {
                backupManager.restoreFrom(currentScreenState.file)
                ScreenState.ActionCompleted
            }.getOrElse {
                ScreenState.Error(it.message)
            }
        }
    }

}
