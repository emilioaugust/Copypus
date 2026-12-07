package com.emilioaugust.copypus.service

import android.content.ClipDescription
import android.content.Context
import android.os.Build
import android.util.Log
import com.emilioaugust.copypus.data.datastore.SettingsDataStore
import kotlinx.coroutines.flow.first

object ClipboardGuard {
    private const val TAG = "ClipboardGuard"
    suspend fun isClipboardReadAllowed(
        context: Context,
        settingsDataStore: SettingsDataStore
    ): Boolean {
        val monitoringEnabled = settingsDataStore.monitoringEnabledFlow.first()
        if (!monitoringEnabled) {
            return false
        }

        val lastActivePackage = settingsDataStore.getLastActivePackage()
        val excluded = settingsDataStore.getExcludedPackages()

        if (lastActivePackage != null && lastActivePackage in excluded) {
            return false
        }

        if (isClipboardSensitive(context)) {
            return false
        }

        return true
    }

    private fun isClipboardSensitive(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false
        }

        return try {
            val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
            val description = clipboardManager.primaryClipDescription

            description?.extras?.getBoolean(
                ClipDescription.EXTRA_IS_SENSITIVE,
                false
            ) ?: false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check clipboard sensitivity", e)
            false
        }
    }
}