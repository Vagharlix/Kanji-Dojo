package ua.syt0r.kanji.presentation.screen.main.screen.backup

import org.koin.dsl.module
import ua.syt0r.kanji.presentation.multiplatformViewModel

val backupScreenModule = module {

    multiplatformViewModel {
        BackupScreenViewModel(
            viewModelScope = it.component1(),
            backupManager = get()
        )
    }

}
