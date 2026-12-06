package com.example.musicspeed.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.example.musicspeed.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "music_speed_settings")

@Serializable
data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.BLACK,
    val sortOrder: SortOrder = SortOrder.MODIFIED_NEWEST,
    val tempoPercent: Float = 100f,
    val pitchSemitones: Float = 0f,
    val reverbEnabled: Boolean = false,
    val reverbPreset: ReverbPreset = ReverbPreset.STUDIO,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF
)

class SettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private object Keys {
        val SETTINGS_JSON = stringPreferencesKey("app_settings_json")
        val LAST_TRACK_ID = stringPreferencesKey("last_track_id")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            val raw = prefs[Keys.SETTINGS_JSON]
            if (raw.isNullOrBlank()) {
                AppSettings()
            } else {
                runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
            }
        }

    val lastTrackIdFlow: Flow<String?> = context.settingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { it[Keys.LAST_TRACK_ID] }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.SETTINGS_JSON]?.let {
                runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull()
            } ?: AppSettings()
            val updated = transform(current)
            prefs[Keys.SETTINGS_JSON] = json.encodeToString(updated)
        }
    }

    suspend fun setLastTrackId(trackId: String?) {
        context.settingsDataStore.edit { prefs ->
            if (trackId == null) prefs.remove(Keys.LAST_TRACK_ID)
            else prefs[Keys.LAST_TRACK_ID] = trackId
        }
    }
}
