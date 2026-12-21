package com.emilioaugust.copypus.data.viewmodel

import android.app.Application
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emilioaugust.copypus.data.enums.AppLanguage
import com.emilioaugust.copypus.data.enums.AutoDeleteOption
import com.emilioaugust.copypus.data.enums.PauseDuration
import com.emilioaugust.copypus.data.datastore.SettingsDataStore
import com.emilioaugust.copypus.data.enums.AppInfo
import com.emilioaugust.copypus.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.onEach

class SettingsViewModel(application: Application,
                        private val dataStore: SettingsDataStore) : AndroidViewModel(application) {
    val themeMode = dataStore.themeMode
    val autoDelete = dataStore.autoDelete.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AutoDeleteOption.NEVER
    )
    val language =
        dataStore.language
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                AppLanguage.ENGLISH
            )

    val quickPasteEnabled =
        dataStore.quickPasteEnabledFlow
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                false
            )

    val pauseDuration = dataStore.pauseDurationFlow

    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps

    fun isPasswordSet(): Flow<Boolean> = dataStore.hiddenItemsPasswordHashFlow.map { it != null }

    fun setPassword(password: String) {
        viewModelScope.launch(Dispatchers.IO) {
            dataStore.setHiddenItemsPassword(password)
        }
    }

    fun removePassword() {
        viewModelScope.launch(Dispatchers.IO) {
            dataStore.removeHiddenItemsPassword()
        }
    }

    suspend fun verifyPassword(password: String): Boolean {
        return dataStore.verifyHiddenItemsPassword(password)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            dataStore.setThemeMode(mode)
        }
    }

    fun setAutoDelete(option: AutoDeleteOption) {
        viewModelScope.launch {
            dataStore.setAutoDelete(option)
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        dataStore.setAppLanguage(language)
    }

    fun setPauseDuration(duration: PauseDuration) {
        viewModelScope.launch {
            dataStore.setPauseDuration(duration)
        }
    }

    fun setQuickPasteEnabled(enabled: Boolean) {
        viewModelScope.launch {
            dataStore.setQuickPasteEnabled(enabled)
        }
    }

    fun toggleExclusion(packageName: String, isExcluded: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            dataStore.toggleExclusion(packageName, isExcluded)
        }
    }

    fun toggleAllExclusions(allPackageNames: Set<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            val currentExclusions = dataStore.excludedPackagesFlow.first()

            if (currentExclusions.containsAll(allPackageNames) &&
                currentExclusions.size == allPackageNames.size) {
                dataStore.clearAllExclusions()
            } else {
                dataStore.excludeAllPackages(allPackageNames)
            }
        }
    }

    private fun loadInstalledApps() {
        viewModelScope.launch(Dispatchers.IO) {
            val packageManager = getApplication<Application>().packageManager
            val installedApps = packageManager.getInstalledApplications(PackageManager.GET_META_DATA)

            val baseAppList = installedApps
                .filter { packageManager.getLaunchIntentForPackage(it.packageName) != null }
                .map { app ->
                    AppInfo(
                        appName = packageManager.getApplicationLabel(app).toString(),
                        packageName = app.packageName,
                        icon = packageManager.getApplicationIcon(app),
                        isExcluded = false
                    )
                }
                .sortedBy { it.appName.lowercase() }

            _apps.value = baseAppList

            dataStore.excludedPackagesFlow
                .onEach { exclusions ->
                    _apps.value = baseAppList.map { app ->
                        app.copy(isExcluded = app.packageName in exclusions)
                    }
                }
                .launchIn(viewModelScope)
        }
    }

    init {
        loadInstalledApps()
    }

}

class SettingsViewModelFactory(private val application: Application,
                               private val dataStore: SettingsDataStore) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(application, dataStore) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}