package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings

import org.koin.core.qualifier.qualifier
import org.koin.dsl.module
import ua.syt0r.kanji.presentation.multiplatformViewModel
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.DefaultHomeTabSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.ThemeSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.BooleanPreferenceSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.DailyResetTimeSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.DesiredRetentionSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.FsrsParametersSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.FsrsStepsSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.LearnAheadSettingItem
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.fsrs.DEFAULT_LEARNING_STEPS
import ua.syt0r.kanji.core.srs.fsrs.DEFAULT_RELEARNING_STEPS
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.setting_fsrs_learning_steps_item
import ua.syt0r.kanji.setting_load_balancing_description
import ua.syt0r.kanji.setting_load_balancing_item
import ua.syt0r.kanji.setting_fsrs_relearning_steps_item
import ua.syt0r.kanji.setting_same_day_description
import ua.syt0r.kanji.setting_same_day_item
import ua.syt0r.kanji.setting_pass_fail_description
import ua.syt0r.kanji.setting_pass_fail_item
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.MaxIntervalSettingItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.items.SchedulerSettingItem

val defaultSettingItemsQualifier = qualifier("default_setting_items")
val settingItemsQualifier = qualifier("setting_items")

val settingsScreenModule = module {

    multiplatformViewModel<SettingsScreenContract.ViewModel> {
        SettingsScreenViewModel(
            coroutineScope = it.component1(),
            defaultSettingItems = get(defaultSettingItemsQualifier),
            customSettingItems = get(settingItemsQualifier)
        )
    }

    factory(defaultSettingItemsQualifier) {
        listOf(
            ThemeSettingItem(themeManager = get()),
            DefaultHomeTabSettingItem(appPreferences = get()),
            DailyResetTimeSettingItem(appPreferences = get()),
            SchedulerSettingItem(appPreferences = get()),
            DesiredRetentionSettingItem(appPreferences = get()),
            FsrsParametersSettingItem(
                appPreferences = get(),
                fsrsOptimizer = get(),
                applyFsrsParametersUseCase = get()
            ),
            FsrsStepsSettingItem(
                property = get<PreferencesContract.AppPreferences>().fsrsLearningSteps,
                title = Res.string.setting_fsrs_learning_steps_item,
                placeholder = DEFAULT_LEARNING_STEPS
            ),
            FsrsStepsSettingItem(
                property = get<PreferencesContract.AppPreferences>().fsrsRelearningSteps,
                title = Res.string.setting_fsrs_relearning_steps_item,
                placeholder = DEFAULT_RELEARNING_STEPS
            ),
            LearnAheadSettingItem(appPreferences = get()),
            BooleanPreferenceSettingItem(
                property = get<PreferencesContract.AppPreferences>().sameDayIntervals,
                title = Res.string.setting_same_day_item,
                description = Res.string.setting_same_day_description
            ),
            BooleanPreferenceSettingItem(
                property = get<PreferencesContract.AppPreferences>().loadBalancing,
                title = Res.string.setting_load_balancing_item,
                description = Res.string.setting_load_balancing_description
            ),
            MaxIntervalSettingItem(appPreferences = get()),
            BooleanPreferenceSettingItem(
                property = get<PreferencesContract.AppPreferences>().passFailMode,
                title = Res.string.setting_pass_fail_item,
                description = Res.string.setting_pass_fail_description
            )
        )
    }

    factory(settingItemsQualifier) { listOf<SettingsScreenContract.ListItem>() }

}