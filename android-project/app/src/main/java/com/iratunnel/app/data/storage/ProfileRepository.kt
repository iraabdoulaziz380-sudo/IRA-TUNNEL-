package com.iratunnel.app.data.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.iratunnel.app.data.model.AppSettings
import com.iratunnel.app.data.model.ConnectionLogEntry
import com.iratunnel.app.data.model.ServerProfile
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ProfileRepository(context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            "ira_tunnel_secure_store",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun loadProfiles(): List<ServerProfile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ServerProfile>>(raw) }.getOrDefault(emptyList())
    }

    fun saveProfiles(profiles: List<ServerProfile>) {
        prefs.edit().putString(KEY_PROFILES, json.encodeToString(profiles)).apply()
    }

    fun loadSelectedProfileId(): String? = prefs.getString(KEY_SELECTED_ID, null)

    fun saveSelectedProfileId(id: String?) {
        prefs.edit().putString(KEY_SELECTED_ID, id).apply()
    }

    fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(settings)).apply()
    }

    fun loadHistory(): List<ConnectionLogEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ConnectionLogEntry>>(raw) }.getOrDefault(emptyList())
    }

    fun saveHistory(entries: List<ConnectionLogEntry>) {
        val capped = entries.take(200)
        prefs.edit().putString(KEY_HISTORY, json.encodeToString(capped)).apply()
    }

    companion object {
        private const val KEY_PROFILES = "profiles_v1"
        private const val KEY_SELECTED_ID = "selected_profile_id"
        private const val KEY_SETTINGS = "app_settings_v1"
        private const val KEY_HISTORY = "connection_history_v1"
    }
}
