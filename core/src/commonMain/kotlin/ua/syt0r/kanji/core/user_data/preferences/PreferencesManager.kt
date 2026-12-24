package ua.syt0r.kanji.core.user_data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.edit
import ua.syt0r.kanji.core.suspended_property.DataStoreSuspendedProperty
import ua.syt0r.kanji.core.suspended_property.NullableDataStoreSuspendedProperty
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.core.suspended_property.SuspendedPropertyCreatorScope
import ua.syt0r.kanji.core.suspended_property.SuspendedPropertyType

interface PreferencesManager {

    val appPreferences: PreferencesContract.AppPreferences
    val practicePreferences: PreferencesContract.PracticePreferences

    suspend fun clear()
    suspend fun migrate()

}

interface BackupPropertiesHolder {
    val backupProperties: List<SuspendedProperty<*>>
}

class DataStorePreferencesManager(
    private val dataStore: DataStore<androidx.datastore.preferences.core.Preferences>,
    private val migrationManager: UserPreferencesMigrationManager
) : PreferencesManager,
    BackupPropertiesHolder,
    SuspendedPropertyCreatorScope {

    private val _backupProperties = mutableSetOf<SuspendedProperty<*>>()
    override val backupProperties: List<SuspendedProperty<*>>
        get() = _backupProperties.toList()

    override val appPreferences: PreferencesContract.AppPreferences = AppPreferences(this)
    override val practicePreferences: PreferencesContract.PracticePreferences =
        PracticePreferences(this)

    override suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    override suspend fun migrate() {
        migrationManager.migrate()
    }

    override fun <T1, T2> createProperty(
        type: SuspendedPropertyType<T1, T2>,
        key: String,
        enableBackup: Boolean,
        saveInitialValue: Boolean,
        initialValue: () -> T1
    ): SuspendedProperty<T1> {
        val property = DataStoreSuspendedProperty(
            dataStore = dataStore,
            type = type,
            key = key,
            saveInitialValue = saveInitialValue,
            initialValueProvider = initialValue
        )

        if (enableBackup) _backupProperties.add(property)
        return property
    }

    override fun <T1, T2> createNullableProperty(
        type: SuspendedPropertyType<T1, T2>,
        key: String,
        enableBackup: Boolean,
        saveInitialValue: Boolean,
        initialValue: () -> T1?
    ): SuspendedProperty<T1?> {
        val property = NullableDataStoreSuspendedProperty(
            dataStore = dataStore,
            type = type,
            key = key,
            saveInitialValue = saveInitialValue,
            initialValueProvider = initialValue
        )

        if (enableBackup) _backupProperties.add(property)
        return property
    }

}
