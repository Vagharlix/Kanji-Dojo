package ua.syt0r.kanji.core.srs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.rwkv.DefaultRwkvReviewSource
import ua.syt0r.kanji.core.srs.rwkv.DefaultRwkvService
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelStore
import ua.syt0r.kanji.core.srs.rwkv.RwkvReviewSource
import ua.syt0r.kanji.core.srs.rwkv.RwkvService
import ua.syt0r.kanji.core.srs.use_case.ApplyFsrsParametersUseCase
import ua.syt0r.kanji.core.srs.use_case.DefaultGetSrsStatusUseCase
import ua.syt0r.kanji.core.srs.use_case.FsrsOptimizer
import ua.syt0r.kanji.core.srs.use_case.GetSrsStatusUseCase
import ua.syt0r.kanji.core.srs.use_case.RescheduleWithCurveUseCase
import ua.syt0r.kanji.core.srs.use_case.ResetSrsProgressUseCase
import ua.syt0r.kanji.core.user_data.database.UserDataDatabaseContract

fun Module.applySrsDefinitions() {

    single<DailyLimitManager> {
        DefaultDailyLimitManager(
            appPreferences = get()
        )
    }

    single<LetterSrsManager> {
        DefaultLetterSrsManager(
            dependencies = get(),
            practiceRepository = get(),
            srsCardRepository = get(),
            reviewHistoryRepository = get(),
            appPreferences = get(),
            coroutineScope = CoroutineScope(Dispatchers.IO)
        )
    }

    factory {
        FsrsOptimizer(
            reviewHistoryRepository = get(),
            srsCardRepository = get(),
            fsrsConfigurationRepository = get()
        )
    }

    factory {
        ApplyFsrsParametersUseCase(
            appPreferences = get(),
            fsrsConfigurationRepository = get(),
            reviewHistoryRepository = get(),
            srsCardRepository = get()
        )
    }

    factory { ResetSrsProgressUseCase(srsCardRepository = get(), timeUtils = get()) }

    factory<GetSrsStatusUseCase> {
        DefaultGetSrsStatusUseCase(timeUtils = get())
    }

    single<SrsCardRepository> {
        DefaultSrsCardRepository(fsrsCardRepository = get())
    }

    factory<SrsScheduler> {
        DefaultSrsScheduler(
            fsrsConfigurationRepository = get(),
            srsCardRepository = get(),
            appPreferences = get(),
            rwkvService = get()
        )
    }

    single {
        SrsManagerDependencies(
            dailyLimitManager = get(),
            timeUtils = get(),
            appPreferences = get(),
            fsrsConfigurationRepository = get(),
            srsScheduler = get(),
            srsCardRepository = get(),
            rwkvService = get()
        )
    }

    single { RwkvModelStore(directory = get()) }

    factory<RwkvReviewSource> {
        DefaultRwkvReviewSource(
            reviewHistoryRepository = get(),
            srsCardRepository = get(),
            appPreferences = get()
        )
    }

    single<RwkvService> {
        DefaultRwkvService(
            store = get(),
            directory = get(),
            source = get(),
            configurationRepository = get(),
            databaseReplacedFlow = get<UserDataDatabaseContract.Manager>().databaseChangeEvents,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )
    }

    factory {
        RescheduleWithCurveUseCase(
            rwkvService = get(),
            fsrsConfigurationRepository = get(),
            srsCardRepository = get()
        )
    }

    single<FsrsConfigurationRepository> {
        DefaultFsrsConfigurationRepository(appPreferences = get())
    }

    single<VocabSrsManager> {
        DefaultVocabSrsManager(
            practiceRepository = get(),
            srsCardRepository = get(),
            dependencies = get(),
            appPreferences = get(),
            reviewHistoryRepository = get(),
            coroutineScope = CoroutineScope(Dispatchers.IO)
        )
    }

}