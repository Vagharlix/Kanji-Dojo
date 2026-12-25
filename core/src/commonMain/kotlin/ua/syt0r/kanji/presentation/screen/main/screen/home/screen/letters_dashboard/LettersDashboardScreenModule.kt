package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.letters_dashboard

import org.koin.dsl.module
import ua.syt0r.kanji.presentation.multiplatformViewModel

val lettersDashboardScreenModule = module {

    factory {
        LettersDashboardSource(
            srsManager = get(),
            practiceRepository = get(),
            appPreferences = get()
        )
    }

    multiplatformViewModel {
        LettersDashboardViewModel(
            viewModelScope = it.component1(),
            source = get(),
            timeUtils = get()
        )
    }

}
