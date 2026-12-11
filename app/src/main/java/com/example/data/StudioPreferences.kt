package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class StudioSettings(
    val normalizeExportWav: Boolean = true,
    val defaultSpeechRate: Float = 1.0f,
    val wasmThreadCount: Int = 4,
    val preferCodebookCloningWhenAvailable: Boolean = false
)

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "sesim_ai_prefs")

class StudioPreferences(private val context: Context) {
    private object Keys {
        val NORMALIZE_EXPORT_WAV = booleanPreferencesKey("normalize_export_wav")
        val DEFAULT_SPEECH_RATE = floatPreferencesKey("default_speech_rate")
        val WASM_THREAD_COUNT = intPreferencesKey("wasm_thread_count")
        val PREFER_CODEBOOK_CLONING = booleanPreferencesKey("prefer_codebook_cloning")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        StudioSettings(
            normalizeExportWav = prefs[Keys.NORMALIZE_EXPORT_WAV] ?: true,
            defaultSpeechRate = prefs[Keys.DEFAULT_SPEECH_RATE] ?: 1.0f,
            wasmThreadCount = prefs[Keys.WASM_THREAD_COUNT] ?: 4,
            preferCodebookCloningWhenAvailable = prefs[Keys.PREFER_CODEBOOK_CLONING] ?: false
        )
    }

    suspend fun setNormalizeExportWav(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.NORMALIZE_EXPORT_WAV] = enabled }
    }

    suspend fun setDefaultSpeechRate(rate: Float) {
        context.studioDataStore.edit { it[Keys.DEFAULT_SPEECH_RATE] = rate.coerceIn(0.7f, 1.4f) }
    }

    suspend fun setWasmThreadCount(threads: Int) {
        context.studioDataStore.edit { it[Keys.WASM_THREAD_COUNT] = threads.coerceIn(1, 6) }
    }

    suspend fun setPreferCodebookCloning(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.PREFER_CODEBOOK_CLONING] = enabled }
    }
}
