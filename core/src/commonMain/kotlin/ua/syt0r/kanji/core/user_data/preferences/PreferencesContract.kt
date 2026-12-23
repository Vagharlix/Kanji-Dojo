package ua.syt0r.kanji.core.user_data.preferences

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime
import kotlinx.serialization.Serializable
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty


interface PreferencesContract {

    interface AppPreferences {

        val refreshToken: SuspendedProperty<String?>
        val idToken: SuspendedProperty<String?>
        val userInfo: SuspendedProperty<PreferencesUserInfo?>
        val subscriptionAlert: SuspendedProperty<String?>

        val localDataId: SuspendedProperty<String>
        val localDataTimestamp: SuspendedProperty<Instant?>
        val lastSyncedDataInfo: SuspendedProperty<PreferencesSyncDataInfo?>

        val analyticsEnabled: SuspendedProperty<Boolean>

        val practiceType: SuspendedProperty<PreferencesLetterPracticeType>
        val filterNew: SuspendedProperty<Boolean>
        val filterDue: SuspendedProperty<Boolean>
        val filterDone: SuspendedProperty<Boolean>
        val sortOption: SuspendedProperty<PreferencesLetterSortOption>

        val isSortDescending: SuspendedProperty<Boolean>

        val practicePreviewLayout: SuspendedProperty<PreferencesDeckDetailsLetterLayout>

        val kanaGroupsEnabled: SuspendedProperty<Boolean>

        val theme: SuspendedProperty<PreferencesTheme>

        val dailyLimitEnabled: SuspendedProperty<Boolean>
        val dailyLimitConfigurationJson: SuspendedProperty<String>

        val reminderEnabled: SuspendedProperty<Boolean>
        val reminderTime: SuspendedProperty<LocalTime>

        val defaultHomeTab: SuspendedProperty<PreferencesDefaultHomeTab>

        val lastAppVersionWhenChangesDialogShown: SuspendedProperty<String>
        val tutorialSeen: SuspendedProperty<Boolean>
        val generalDashboardStudyTargets: SuspendedProperty<Map<String, Boolean>>

        val letterDashboardPracticeType: SuspendedProperty<PreferencesLetterPracticeType>
        val letterDashboardSortByTime: SuspendedProperty<Boolean>

        val vocabDashboardPracticeType: SuspendedProperty<PreferencesVocabPracticeType>
        val vocabDashboardSortByTime: SuspendedProperty<Boolean>

        val dailyResetTime: SuspendedProperty<LocalTime>

        /** FSRS desired retention, in percent (70..99) */
        val desiredRetentionPercent: SuspendedProperty<Int>

        /** Custom FSRS-7 parameters, comma separated. Empty means default parameters */
        val fsrsParameters: SuspendedProperty<String>

        /** Maximum review interval in days */
        val fsrsMaxIntervalDays: SuspendedProperty<Int>

        /** Show only Again and Good answer buttons */
        val passFailMode: SuspendedProperty<Boolean>

        /** Learning steps, e.g. "1m 10m". Empty: straight to day-based reviews */
        val fsrsLearningSteps: SuspendedProperty<String>

        /** Relearning steps, e.g. "10m". Empty: straight to day-based reviews */
        val fsrsRelearningSteps: SuspendedProperty<String>

        /** Learn ahead limit in minutes */
        val learnAheadMinutes: SuspendedProperty<Int>

        /** Lets cards come back on the same day when the model asks for less than 12 hours */
        val sameDayIntervals: SuspendedProperty<Boolean>

        /** Moves reviews to quiet days, close to their ideal date */
        val loadBalancing: SuspendedProperty<Boolean>

        /** What decides which cards to review and when */
        val schedulerMode: SuspendedProperty<PreferencesSchedulerMode>

        /** What calculates the dates saved on cards while RWKV-Instant is used */
        val instantDueDates: SuspendedProperty<PreferencesInstantDueDates>

        val reviewOrder: SuspendedProperty<PreferencesReviewOrder>

        /** RWKV-Instant: other answers needed before a card can be shown again */
        val instantMinAnswersBetweenRepeats: SuspendedProperty<Int>

        /** RWKV-Instant: seconds needed before a card can be shown again */
        val instantMinSecondsBetweenRepeats: SuspendedProperty<Int>

        /** RWKV-Instant: lets cards come back on the day they were answered */
        val instantSameDayReviews: SuspendedProperty<Boolean>

        /** RWKV-Instant: cards that come back on the same day aren't limited */
        val instantSameDayIgnoresLimit: SuspendedProperty<Boolean>

        /** RWKV-Instant: reviews to do each day even if fewer cards are due, 0 to disable */
        val instantMinimumReviews: SuspendedProperty<Int>

        /** RWKV-Instant: shows new cards before reviews that only reach the minimum */
        val instantNewCardsIgnoreMinimum: SuspendedProperty<Boolean>

        /** RWKV-Curve: a better answer never gets a shorter interval */
        val curveOrderedAnswers: SuspendedProperty<Boolean>
    }

    interface PracticePreferences {

        val shuffle: SuspendedProperty<Boolean>
        val newCardsOrder: SuspendedProperty<PreferencesNewCardsOrder>

        val noTranslationLayout: SuspendedProperty<Boolean>
        val leftHandMode: SuspendedProperty<Boolean>
        val altStrokeEvaluator: SuspendedProperty<Boolean>

        val highlightRadicals: SuspendedProperty<Boolean>
        val kanaAutoPlay: SuspendedProperty<Boolean>

        val writingInputMethod: SuspendedProperty<PreferencesLetterPracticeWritingInputMode>
        val writingRomajiInsteadOfKanaWords: SuspendedProperty<Boolean>

        val readingRomajiFuriganaForKanaWords: SuspendedProperty<Boolean>

        val vocabFlashcardMeaningInFront: SuspendedProperty<Boolean>
        val vocabReadingPickerShowMeaning: SuspendedProperty<Boolean>
        val vocabWritingShowKanaReading: SuspendedProperty<Boolean>

    }

}

enum class PreferencesSchedulerMode { Fsrs7, RwkvInstant, RwkvCurve }
enum class PreferencesInstantDueDates { Fsrs7, RwkvCurve }
enum class PreferencesReviewOrder { DueDate, Retrievability, Random }
enum class PreferencesNewCardsOrder { First, Last, Mixed }
enum class PreferencesLetterPracticeType { Writing, Reading }
enum class PreferencesLetterSortOption { AddOrder, Frequency, Name, ReviewTime }
enum class PreferencesDeckDetailsLetterLayout { Character, Groups }
enum class PreferencesTheme { System, Light, Dark, Amoled }
enum class PreferencesLetterPracticeWritingInputMode { Stroke, Character }
enum class PreferencesVocabPracticeType { Flashcard, ReadingPicker, Writing }
enum class PreferencesDefaultHomeTab { GeneralDashboard, Letters, Vocab }

@Serializable
data class PreferencesSyncDataInfo(
    val dataId: String,
    val dataVersion: Long,
    val dataTimestamp: Long?
)


@Serializable
data class PreferencesUserInfo(
    val email: String,
    val subscriptionEnabled: Boolean,
    val subscriptionDue: Long?
)
