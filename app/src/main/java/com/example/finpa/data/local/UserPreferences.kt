package com.example.finpa.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.finpa.domain.model.FinanceFormatter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "finpa_settings")

data class SyncSettings(
    val connectedGmailEmail: String? = null,
    val lastGmailSyncMillis: Long = 0L,
    val lastSmsSyncMillis: Long = 0L,
    val smsLookbackMonths: Int = 6,
    val gmailLookbackMonths: Int = 6,
    val syncStartDateIso: String = defaultSyncStartIso(),
    val autoBackgroundSync: Boolean = true,
    val onlyRegisteredCards: Boolean = false,
    val useOnDeviceAiAssist: Boolean = true,
    val statementParserVersion: Int = 1,
    val setupGuideDismissed: Boolean = false,
    val cloudSyncEnabled: Boolean = false,
    val lastCloudSyncMillis: Long = 0L,
    val cloudSyncEncrypted: Boolean = false
) {
    fun syncStartEpochMillis(): Long = FinanceFormatter.parseIsoDateToEpochMillis(syncStartDateIso)
    fun syncStartYearMonth(): String = syncStartDateIso.take(7).ifBlank { defaultSyncStartMonth() }

    companion object {
        fun defaultSyncStartIso(): String = FinanceFormatter.firstDayOfCurrentMonthIso()
        fun defaultSyncStartMonth(): String = defaultSyncStartIso().take(7)

        const val CURRENT_STATEMENT_PARSER_VERSION = 11
    }
}

class UserPreferences(private val context: Context) {
    private val gmailEmailKey = stringPreferencesKey("connected_gmail_email")
    private val lastGmailSyncKey = longPreferencesKey("last_gmail_sync_millis")
    private val lastSmsSyncKey = longPreferencesKey("last_sms_sync_millis")
    private val smsLookbackKey = intPreferencesKey("sms_lookback_months")
    private val gmailLookbackKey = intPreferencesKey("gmail_lookback_months")
    private val syncStartDateIsoKey = stringPreferencesKey("sync_start_date_iso")
    private val autoSyncKey = booleanPreferencesKey("auto_background_sync")
    private val onlyRegisteredCardsKey = booleanPreferencesKey("only_registered_cards")
    private val useOnDeviceAiKey = booleanPreferencesKey("use_on_device_ai_assist")
    private val statementParserVersionKey = intPreferencesKey("statement_parser_version")
    private val setupGuideDismissedKey = booleanPreferencesKey("setup_guide_dismissed")
    private val cloudSyncEnabledKey = booleanPreferencesKey("cloud_sync_enabled")
    private val lastCloudSyncMillisKey = longPreferencesKey("last_cloud_sync_millis")
    private val cloudSyncEncryptedKey = booleanPreferencesKey("cloud_sync_encrypted")

    val settingsFlow: Flow<SyncSettings> = context.settingsDataStore.data.map { prefs ->
        SyncSettings(
            connectedGmailEmail = prefs[gmailEmailKey]?.takeIf { it.isNotBlank() },
            lastGmailSyncMillis = prefs[lastGmailSyncKey] ?: 0L,
            lastSmsSyncMillis = prefs[lastSmsSyncKey] ?: 0L,
            smsLookbackMonths = prefs[smsLookbackKey] ?: 6,
            gmailLookbackMonths = prefs[gmailLookbackKey] ?: 6,
            syncStartDateIso = prefs[syncStartDateIsoKey]?.takeIf { it.isNotBlank() }
                ?: SyncSettings.defaultSyncStartIso(),
            autoBackgroundSync = prefs[autoSyncKey] ?: true,
            onlyRegisteredCards = prefs[onlyRegisteredCardsKey] ?: false,
            useOnDeviceAiAssist = prefs[useOnDeviceAiKey] ?: true,
            statementParserVersion = prefs[statementParserVersionKey] ?: 1,
            setupGuideDismissed = prefs[setupGuideDismissedKey] ?: false,
            cloudSyncEnabled = prefs[cloudSyncEnabledKey] ?: false,
            lastCloudSyncMillis = prefs[lastCloudSyncMillisKey] ?: 0L,
            cloudSyncEncrypted = prefs[cloudSyncEncryptedKey] ?: false
        )
    }

    suspend fun getSettings(): SyncSettings = settingsFlow.first()

    suspend fun setConnectedGmailEmail(email: String?) {
        context.settingsDataStore.edit { prefs ->
            if (email.isNullOrBlank()) prefs.remove(gmailEmailKey)
            else prefs[gmailEmailKey] = email
        }
    }

    suspend fun updateLastGmailSync(millis: Long) {
        context.settingsDataStore.edit { it[lastGmailSyncKey] = millis }
    }

    suspend fun updateLastSmsSync(millis: Long) {
        context.settingsDataStore.edit { it[lastSmsSyncKey] = millis }
    }

    suspend fun setSmsLookbackMonths(months: Int) {
        context.settingsDataStore.edit { it[smsLookbackKey] = months.coerceIn(1, 24) }
    }

    suspend fun setGmailLookbackMonths(months: Int) {
        context.settingsDataStore.edit { it[gmailLookbackKey] = months.coerceIn(1, 24) }
    }

    suspend fun setSyncStartDateIso(isoDate: String) {
        context.settingsDataStore.edit { it[syncStartDateIsoKey] = isoDate }
    }

    suspend fun setAutoBackgroundSync(enabled: Boolean) {
        context.settingsDataStore.edit { it[autoSyncKey] = enabled }
    }

    suspend fun setOnlyRegisteredCards(enabled: Boolean) {
        context.settingsDataStore.edit { it[onlyRegisteredCardsKey] = enabled }
    }

    suspend fun setUseOnDeviceAiAssist(enabled: Boolean) {
        context.settingsDataStore.edit { it[useOnDeviceAiKey] = enabled }
    }

    suspend fun setStatementParserVersion(version: Int) {
        context.settingsDataStore.edit { it[statementParserVersionKey] = version }
    }

    suspend fun setSetupGuideDismissed(dismissed: Boolean) {
        context.settingsDataStore.edit { it[setupGuideDismissedKey] = dismissed }
    }

    suspend fun setCloudSyncEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[cloudSyncEnabledKey] = enabled }
    }

    suspend fun updateLastCloudSync(millis: Long) {
        context.settingsDataStore.edit { it[lastCloudSyncMillisKey] = millis }
    }

    suspend fun setCloudSyncEncrypted(encrypted: Boolean) {
        context.settingsDataStore.edit { it[cloudSyncEncryptedKey] = encrypted }
    }
}
