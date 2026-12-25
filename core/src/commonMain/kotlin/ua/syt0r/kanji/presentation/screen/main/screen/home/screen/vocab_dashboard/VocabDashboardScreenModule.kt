package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.vocab_dashboard

import org.koin.dsl.module
import ua.syt0r.kanji.presentation.multiplatformViewModel

val vocabDashboardScreenModule = module {

    factory {
        VocabDashboardSource(
            srsManager = get(),
            practiceRepository = get(),
            appPreferences = get()
        )
    }

    multiplatformViewModel {
        VocabDashboardViewModel(
            viewModelScope = it.component1(),
            source = get(),
            timeUtils = get()
        )
    }

}
