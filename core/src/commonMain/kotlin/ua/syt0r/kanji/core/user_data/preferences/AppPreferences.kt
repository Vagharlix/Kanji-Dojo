package ua.syt0r.kanji.core.user_data.preferences

import kotlinx.datetime.LocalTime
import ua.syt0r.kanji.core.srs.fsrs.DEFAULT_LEARNING_STEPS
import ua.syt0r.kanji.core.srs.fsrs.DEFAULT_LEARN_AHEAD_MINUTES
import ua.syt0r.kanji.core.srs.fsrs.DEFAULT_RELEARNING_STEPS
import ua.syt0r.kanji.core.srs.fsrs.MAX_MAX_INTERVAL_DAYS
import ua.syt0r.kanji.core.suspended_property.BooleanSuspendedPropertyType
import ua.syt0r.kanji.core.suspended_property.EnumSuspendedPropertyType.Companion.enumSuspendedPropertyType
import ua.syt0r.kanji.core.suspended_property.IntSuspendedPropertyType
import ua.syt0r.kanji.core.suspended_property.LocalTimeSuspendedPropertyType
import ua.syt0r.kanji.core.suspended_property.StringSuspendedPropertyType
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.core.suspended_property.SuspendedPropertyCreatorScope
import ua.syt0r.kanji.core.suspended_property.jsonPojoSuspendedPropertyType

class AppPreferences(
    creatorScope: SuspendedPropertyCreatorScope
) : PreferencesContract.AppPreferences,
    SuspendedPropertyCreatorScope by creatorScope {

    override val analyticsEnabled: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "analytics_enabled",
        initialValue = { true },
        enableBackup = false
    )

    override val practiceType: SuspendedProperty<PreferencesLetterPracticeType> = createProperty(
        type = enumSuspendedPropertyType<PreferencesLetterPracticeType>(),
        key = "practice_type",
        initialValue = { PreferencesLetterPracticeType.Writing }
    )

    override val filterNew: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "filter_new",
        initialValue = { true }
    )

    override val filterDue: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "filter_due",
        initialValue = { true }
    )

    override val filterDone: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "filter_done",
        initialValue = { true }
    )

    override val sortOption: SuspendedProperty<PreferencesLetterSortOption> = createProperty(
        type = enumSuspendedPropertyType<PreferencesLetterSortOption>(),
        key = "sort_option",
        initialValue = { PreferencesLetterSortOption.AddOrder }
    )

    override val isSortDescending: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "is_desc",
        initialValue = { false }
    )

    override val practicePreviewLayout: SuspendedProperty<PreferencesDeckDetailsLetterLayout> =
        createProperty(
            type = enumSuspendedPropertyType<PreferencesDeckDetailsLetterLayout>(),
            key = "practice_preview_layout2",
            initialValue = { PreferencesDeckDetailsLetterLayout.Groups }
        )

    override val kanaGroupsEnabled: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "kana_groups_enabled",
        initialValue = { true }
    )

    override val theme: SuspendedProperty<PreferencesTheme> = createProperty(
        type = enumSuspendedPropertyType<PreferencesTheme>(),
        key = "theme",
        initialValue = { PreferencesTheme.System }
    )

    override val dailyLimitEnabled: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "daily_limit_enabled",
        initialValue = { true }
    )

    override val dailyLimitConfigurationJson: SuspendedProperty<String> = createProperty(
        type = StringSuspendedPropertyType,
        key = "daily_limit_configuration",
        initialValue = { "" }
    )

    override val reminderEnabled: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "reminder_enabled",
        initialValue = { false },
        enableBackup = false
    )

    override val reminderTime: SuspendedProperty<LocalTime> = createProperty(
        type = LocalTimeSuspendedPropertyType,
        key = "reminder_time",
        initialValue = { LocalTime(hour = 9, minute = 0) }
    )

    override val defaultHomeTab: SuspendedProperty<PreferencesDefaultHomeTab> = createProperty(
        type = enumSuspendedPropertyType(),
        key = "default_home_tab",
        initialValue = { PreferencesDefaultHomeTab.GeneralDashboard }
    )

    override val lastAppVersionWhenChangesDialogShown: SuspendedProperty<String> = createProperty(
        type = StringSuspendedPropertyType,
        key = "last_changes_dialog_version_shown",
        initialValue = { "" }
    )

    override val tutorialSeen: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "tutorial_seen",
        initialValue = { false }
    )

    override val generalDashboardStudyTargets: SuspendedProperty<Map<String, Boolean>> =
        createProperty(
            type = jsonPojoSuspendedPropertyType(),
            key = "general_dashboard_study_targets",
            initialValue = { emptyMap() }
        )

    override val letterDashboardPracticeType: SuspendedProperty<PreferencesLetterPracticeType> =
        createProperty(
            type = enumSuspendedPropertyType<PreferencesLetterPracticeType>(),
            key = "letter_dashboard_practice_type",
            initialValue = { PreferencesLetterPracticeType.Writing }
        )

    override val letterDashboardSortByTime: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "letter_dashboard_sort_by_time",
        initialValue = { false }
    )

    override val vocabDashboardPracticeType: SuspendedProperty<PreferencesVocabPracticeType> =
        createProperty(
            type = enumSuspendedPropertyType<PreferencesVocabPracticeType>(),
            key = "vocab_dashboard_practice_type",
            initialValue = { PreferencesVocabPracticeType.Flashcard }
        )

    override val vocabDashboardSortByTime: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "vocab_dashboard_sort_by_time",
        initialValue = { false }
    )

    override val dailyResetTime: SuspendedProperty<LocalTime> = createProperty(
        type = LocalTimeSuspendedPropertyType,
        key = "daily_reset_time",
        initialValue = { LocalTime(0, 0) }
    )

    override val desiredRetentionPercent: SuspendedProperty<Int> = createProperty(
        type = IntSuspendedPropertyType,
        key = "fsrs_desired_retention_percent",
        initialValue = { 90 }
    )

    override val fsrsParameters: SuspendedProperty<String> = createProperty(
        type = StringSuspendedPropertyType,
        key = "fsrs_parameters",
        initialValue = { "" }
    )

    override val fsrsMaxIntervalDays: SuspendedProperty<Int> = createProperty(
        type = IntSuspendedPropertyType,
        key = "fsrs_max_interval_days",
        initialValue = { MAX_MAX_INTERVAL_DAYS }
    )

    override val passFailMode: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "pass_fail_mode",
        initialValue = { false }
    )

    override val fsrsLearningSteps: SuspendedProperty<String> = createProperty(
        type = StringSuspendedPropertyType,
        key = "fsrs_learning_steps",
        initialValue = { DEFAULT_LEARNING_STEPS }
    )

    override val fsrsRelearningSteps: SuspendedProperty<String> = createProperty(
        type = StringSuspendedPropertyType,
        key = "fsrs_relearning_steps",
        initialValue = { DEFAULT_RELEARNING_STEPS }
    )

    override val learnAheadMinutes: SuspendedProperty<Int> = createProperty(
        type = IntSuspendedPropertyType,
        key = "learn_ahead_minutes",
        initialValue = { DEFAULT_LEARN_AHEAD_MINUTES }
    )

    override val sameDayIntervals: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "same_day_intervals",
        initialValue = { true }
    )

    override val schedulerMode: SuspendedProperty<PreferencesSchedulerMode> = createProperty(
        type = enumSuspendedPropertyType<PreferencesSchedulerMode>(),
        key = "scheduler_mode",
        initialValue = { PreferencesSchedulerMode.Fsrs7 }
    )

    override val instantDueDates: SuspendedProperty<PreferencesInstantDueDates> = createProperty(
        type = enumSuspendedPropertyType<PreferencesInstantDueDates>(),
        key = "rwkv_instant_due_dates",
        initialValue = { PreferencesInstantDueDates.Fsrs7 }
    )

    override val reviewOrder: SuspendedProperty<PreferencesReviewOrder> = createProperty(
        type = enumSuspendedPropertyType<PreferencesReviewOrder>(),
        key = "review_order",
        initialValue = { PreferencesReviewOrder.DueDate }
    )

    override val instantMinAnswersBetweenRepeats: SuspendedProperty<Int> = createProperty(
        type = IntSuspendedPropertyType,
        key = "rwkv_instant_min_answers_between_repeats",
        initialValue = { 5 }
    )

    override val instantMinSecondsBetweenRepeats: SuspendedProperty<Int> = createProperty(
        type = IntSuspendedPropertyType,
        key = "rwkv_instant_min_seconds_between_repeats",
        initialValue = { 30 }
    )

    override val instantSameDayReviews: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "rwkv_instant_same_day_reviews",
        initialValue = { true }
    )

    override val instantSameDayIgnoresLimit: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "rwkv_instant_same_day_ignores_limit",
        initialValue = { false }
    )

    override val instantMinimumReviews: SuspendedProperty<Int> = createProperty(
        type = IntSuspendedPropertyType,
        key = "rwkv_instant_minimum_reviews",
        initialValue = { 0 }
    )

    override val instantNewCardsIgnoreMinimum: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "rwkv_instant_new_cards_ignore_minimum",
        initialValue = { false }
    )

    override val curveOrderedAnswers: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "rwkv_curve_ordered_answers",
        initialValue = { true }
    )

    override val loadBalancing: SuspendedProperty<Boolean> = createProperty(
        type = BooleanSuspendedPropertyType,
        key = "load_balancing",
        initialValue = { true }
    )

}
