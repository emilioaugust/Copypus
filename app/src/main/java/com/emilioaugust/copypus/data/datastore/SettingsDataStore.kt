package com.emilioaugust.copypus.data.datastore

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.emilioaugust.copypus.data.enums.AppLanguage
import com.emilioaugust.copypus.data.enums.AutoDeleteOption
import com.emilioaugust.copypus.data.enums.PauseDuration
import com.emilioaugust.copypus.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom

private val Context.dataStore by preferencesDataStore(
    name = "settings"
)

class SettingsDataStore(private val context: Context) {
    companion object {
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val AUTO_DELETE_KEY = stringPreferencesKey("auto_delete")
        private val APP_LANGUAGE_KEY = stringPreferencesKey("app_language")

        private val monitoringEnabledKey = booleanPreferencesKey("monitoring_enabled")
        private val pauseDurationKey = stringPreferencesKey("pause_duration")
        private val pausedUntilKey = longPreferencesKey("paused_until")
        private val exclusionsKey = stringSetPreferencesKey("excluded_packages")
        private val quickPasteEnabledKey = booleanPreferencesKey("quick_paste_enabled")

        private val lastActivePackageKey = stringPreferencesKey("last_active_package")

        private val hiddenItemsPasswordHashKey = stringPreferencesKey("hidden_items_password_hash")
        private val hiddenItemsPasswordSaltKey = stringPreferencesKey("hidden_items_password_salt")
        private const val SALT_LENGTH = 16
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map {
        ThemeMode.valueOf(
            it[THEME_MODE]
                ?: ThemeMode.SYSTEM.name
        )
    }

    val autoDelete = context.dataStore.data.map { preferences ->
        AutoDeleteOption.valueOf(
            preferences[AUTO_DELETE_KEY] ?: AutoDeleteOption.NEVER.name
        )
    }

    val language: Flow<AppLanguage> =
        context.dataStore.data.map { preferences ->
            val value = preferences[APP_LANGUAGE_KEY] ?: AppLanguage.ENGLISH.name

            AppLanguage.entries.firstOrNull { it.name == value }
                ?: AppLanguage.ENGLISH
        }

    val monitoringEnabledFlow: Flow<Boolean> = context.dataStore.data.map {
            it[monitoringEnabledKey] ?: true
        }

    val pauseDurationFlow: Flow<PauseDuration> = context.dataStore.data.map {
            PauseDuration.valueOf(
                it[pauseDurationKey] ?: PauseDuration.MIN_15.name
            )
        }

    val pausedUntilFlow: Flow<Long> = context.dataStore.data.map {
            it[pausedUntilKey] ?: 0L
        }

    val quickPasteEnabledFlow: Flow<Boolean> =
        context.dataStore.data.map { preferences ->
            preferences[quickPasteEnabledKey] ?: false
        }

    val excludedPackagesFlow: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[exclusionsKey] ?: emptySet()
    }

    val hiddenItemsPasswordHashFlow: Flow<String?> = context.dataStore.data.map {
        it[hiddenItemsPasswordHashKey]
    }

    suspend fun setHiddenItemsPassword(password: String) {
        val salt = generateSalt()
        val hash = hashPassword(password, salt)

        context.dataStore.edit {
            it[hiddenItemsPasswordHashKey] = hash
            it[hiddenItemsPasswordSaltKey] = salt
        }
    }

    suspend fun verifyHiddenItemsPassword(password: String): Boolean {
        val storedHash = context.dataStore.data
            .map { it[hiddenItemsPasswordHashKey] }
            .first() ?: return false

        val storedSalt = context.dataStore.data
            .map { it[hiddenItemsPasswordSaltKey] }
            .first() ?: return false

        val hash = hashPassword(password, storedSalt)
        return storedHash == hash
    }

    suspend fun removeHiddenItemsPassword() {
        context.dataStore.edit {
            it.remove(hiddenItemsPasswordHashKey)
            it.remove(hiddenItemsPasswordSaltKey)
        }
    }

    private fun generateSalt(): String {
        val salt = ByteArray(SALT_LENGTH)
        SecureRandom().nextBytes(salt)
        return salt.joinToString("") { "%02x".format(it) }
    }

    private fun hashPassword(password: String, salt: String): String {
        val saltedPassword = salt + password

        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(saltedPassword.toByteArray())

        return bytes.joinToString("") { "%02x".format(it) }
    }

    suspend fun setAutoDelete(option: AutoDeleteOption) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_DELETE_KEY] = option.name
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit {
            it[THEME_MODE] = mode.name
        }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        context.dataStore.edit {
            it[APP_LANGUAGE_KEY] = language.name
        }
    }

    suspend fun getAppLanguage(): AppLanguage {
        val value = context.dataStore.data
            .map { it[APP_LANGUAGE_KEY] ?: AppLanguage.ENGLISH.name }
            .first()

        return AppLanguage.entries.firstOrNull { it.name == value }
            ?: AppLanguage.ENGLISH
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[monitoringEnabledKey] = enabled
        }
    }

    suspend fun setPauseDuration(duration: PauseDuration) {
        context.dataStore.edit {
            it[pauseDurationKey] = duration.name
        }
    }

    suspend fun pauseMonitoring(duration: PauseDuration) {
        val until = System.currentTimeMillis() + duration.minutes * 60 * 1000

        context.dataStore.edit {
            it[monitoringEnabledKey] = false
            it[pausedUntilKey] = until
        }
    }

    suspend fun toggleExclusion(packageName: String, isExcluded: Boolean) {
        context.dataStore.edit { preferences ->
            val current = preferences[exclusionsKey]?.toMutableSet() ?: mutableSetOf()
            if (isExcluded) {
                current.add(packageName)
            } else {
                current.remove(packageName)
            }
            preferences[exclusionsKey] = current
        }
    }

    suspend fun excludeAllPackages(packageNames: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[exclusionsKey] = packageNames
        }
    }

    suspend fun clearAllExclusions() {
        context.dataStore.edit { prefs ->
            prefs[exclusionsKey] = emptySet()
        }
    }

    suspend fun setLastActivePackage(packageName: String) {
        context.dataStore.edit {
            it[lastActivePackageKey] = packageName
        }
    }

    suspend fun getLastActivePackage(): String? {
        return context.dataStore.data.map { it[lastActivePackageKey] }.first()
    }

    suspend fun getExcludedPackages(): Set<String> {
        return excludedPackagesFlow.first()
    }

    suspend fun setQuickPasteEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[quickPasteEnabledKey] = enabled
        }
    }
}