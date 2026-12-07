package com.emilioaugust.copypus.data.database

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom
import androidx.core.content.edit

object DatabaseKeyProvider {

    private const val PREFS_NAME = "db_encrypted_prefs"
    private const val KEY_DB_PASSPHRASE = "db_passphrase"

    fun getPassphrase(context: Context): String {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        val sharedPreferences = EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

        return sharedPreferences.getString(KEY_DB_PASSPHRASE, null) ?: run {
            val newPassphrase = generateRandomPassphrase()
            sharedPreferences.edit { putString(KEY_DB_PASSPHRASE, newPassphrase) }
            newPassphrase
        }
    }

    private fun generateRandomPassphrase(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}