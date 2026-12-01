package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.chemaDataStore: DataStore<Preferences> by preferencesDataStore(name = "chema_prefs")

data class ChemaPrefsState(
    val activeBusinessId: String = "",
    val activeEmployeeId: String = "",
    val lastPosBank: String = "BBVA Provincial",
    val lastPagoMovilBank: String = "Banco de Venezuela",
    val bcvRate: Double = 52.50,
    val bcvUpdatedAtText: String = "Sin sincronizar",
    val bcvManual: Boolean = false,
    val darkTheme: Boolean? = null,
    val localOfflineMode: Boolean = false,
    val lastPayableReminderDateKey: String = ""
)

class PreferencesStore(private val context: Context) {

    private object Keys {
        val ACTIVE_BUSINESS_ID = stringPreferencesKey("active_business_id")
        val ACTIVE_EMPLOYEE_ID = stringPreferencesKey("active_employee_id")
        val LAST_POS_BANK = stringPreferencesKey("last_pos_bank")
        val LAST_PAGO_MOVIL_BANK = stringPreferencesKey("last_pago_movil_bank")
        val BCV_RATE = doublePreferencesKey("bcv_rate")
        val BCV_UPDATED_AT = stringPreferencesKey("bcv_updated_at")
        val BCV_MANUAL = booleanPreferencesKey("bcv_manual")
        val DARK_THEME = stringPreferencesKey("dark_theme") // "LIGHT", "DARK", "SYSTEM"
        val LOCAL_OFFLINE_MODE = booleanPreferencesKey("local_offline_mode")
        val LAST_PAYABLE_REMINDER_DATE = stringPreferencesKey("last_payable_reminder_date")
    }

    val prefsFlow: Flow<ChemaPrefsState> = context.chemaDataStore.data
        .catch { e ->
            if (e is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw e
        }
        .map { prefs ->
            val darkSetting = when (prefs[Keys.DARK_THEME]) {
                "DARK" -> true
                "LIGHT" -> false
                else -> null
            }
            ChemaPrefsState(
                activeBusinessId = prefs[Keys.ACTIVE_BUSINESS_ID] ?: "",
                activeEmployeeId = prefs[Keys.ACTIVE_EMPLOYEE_ID] ?: "",
                lastPosBank = prefs[Keys.LAST_POS_BANK] ?: "BBVA Provincial",
                lastPagoMovilBank = prefs[Keys.LAST_PAGO_MOVIL_BANK] ?: "Banco de Venezuela",
                bcvRate = (prefs[Keys.BCV_RATE] ?: 52.50).takeIf { it > 0.0 } ?: 52.50,
                bcvUpdatedAtText = prefs[Keys.BCV_UPDATED_AT] ?: "Sin sincronizar",
                bcvManual = prefs[Keys.BCV_MANUAL] ?: false,
                darkTheme = darkSetting,
                localOfflineMode = prefs[Keys.LOCAL_OFFLINE_MODE] ?: false,
                lastPayableReminderDateKey = prefs[Keys.LAST_PAYABLE_REMINDER_DATE] ?: ""
            )
        }

    suspend fun setActiveBusinessId(id: String) {
        context.chemaDataStore.edit { it[Keys.ACTIVE_BUSINESS_ID] = id }
    }

    suspend fun setActiveEmployeeId(id: String) {
        context.chemaDataStore.edit { it[Keys.ACTIVE_EMPLOYEE_ID] = id }
    }

    suspend fun setLastPosBank(bank: String) {
        context.chemaDataStore.edit { it[Keys.LAST_POS_BANK] = bank }
    }

    suspend fun setLastPagoMovilBank(bank: String) {
        context.chemaDataStore.edit { it[Keys.LAST_PAGO_MOVIL_BANK] = bank }
    }

    suspend fun setBcvRate(rate: Double, updatedAtText: String, manual: Boolean) {
        if (rate <= 0.0) return
        context.chemaDataStore.edit {
            it[Keys.BCV_RATE] = rate
            it[Keys.BCV_UPDATED_AT] = updatedAtText
            it[Keys.BCV_MANUAL] = manual
        }
    }

    suspend fun setDarkTheme(dark: Boolean?) {
        context.chemaDataStore.edit {
            it[Keys.DARK_THEME] = when (dark) {
                true -> "DARK"
                false -> "LIGHT"
                null -> "SYSTEM"
            }
        }
    }

    suspend fun setLocalOfflineMode(enabled: Boolean) {
        context.chemaDataStore.edit { it[Keys.LOCAL_OFFLINE_MODE] = enabled }
    }

    suspend fun setLastPayableReminderDateKey(dateKey: String) {
        context.chemaDataStore.edit { it[Keys.LAST_PAYABLE_REMINDER_DATE] = dateKey }
    }
}
