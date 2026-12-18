package com.kozo.kozoedge.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class PreferredBackend {
    CPU,
    GPU,
}

data class AppSettings(
    val defaultModelId: String? = null,
    val autoUnloadOnBackground: Boolean = true,
    val outputReserveTokens: Int = DEFAULT_OUTPUT_RESERVE_TOKENS,
    val preferredBackend: PreferredBackend = PreferredBackend.CPU,
) {
    companion object {
        const val DEFAULT_OUTPUT_RESERVE_TOKENS = 512
        const val MIN_OUTPUT_RESERVE_TOKENS = 128
        const val MAX_OUTPUT_RESERVE_TOKENS = 2048
    }
}

private val Context.kozoSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kozoedge_settings",
)

interface AppSettingsRepository {
    val settingsFlow: Flow<AppSettings>
    suspend fun getSettings(): AppSettings
    suspend fun setDefaultModelId(modelId: String?)
    suspend fun setAutoUnloadOnBackground(enabled: Boolean)
    suspend fun setOutputReserveTokens(tokens: Int)
    suspend fun setPreferredBackend(backend: PreferredBackend)
}

class AppSettingsStore(
    private val dataStore: DataStore<Preferences>,
) : AppSettingsRepository {

    constructor(context: Context) : this(context.applicationContext.kozoSettingsDataStore)

    private object Keys {
        val DEFAULT_MODEL_ID = stringPreferencesKey("default_model_id")
        val AUTO_UNLOAD_ON_BACKGROUND = booleanPreferencesKey("auto_unload_on_background")
        val OUTPUT_RESERVE_TOKENS = intPreferencesKey("output_reserve_tokens")
        val PREFERRED_BACKEND = stringPreferencesKey("preferred_backend")
    }

    override val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        val backendName = prefs[Keys.PREFERRED_BACKEND]
        val backend = runCatching {
            if (backendName != null) PreferredBackend.valueOf(backendName) else PreferredBackend.CPU
        }.getOrDefault(PreferredBackend.CPU)

        AppSettings(
            defaultModelId = prefs[Keys.DEFAULT_MODEL_ID]?.takeIf { it.isNotBlank() },
            autoUnloadOnBackground = prefs[Keys.AUTO_UNLOAD_ON_BACKGROUND] ?: true,
            outputReserveTokens = (prefs[Keys.OUTPUT_RESERVE_TOKENS]
                ?: AppSettings.DEFAULT_OUTPUT_RESERVE_TOKENS)
                .coerceIn(AppSettings.MIN_OUTPUT_RESERVE_TOKENS, AppSettings.MAX_OUTPUT_RESERVE_TOKENS),
            preferredBackend = backend,
        )
    }

    override suspend fun getSettings(): AppSettings = settingsFlow.first()

    override suspend fun setDefaultModelId(modelId: String?) {
        dataStore.edit { prefs ->
            if (modelId.isNullOrBlank()) {
                prefs.remove(Keys.DEFAULT_MODEL_ID)
            } else {
                prefs[Keys.DEFAULT_MODEL_ID] = modelId
            }
        }
    }

    override suspend fun setAutoUnloadOnBackground(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.AUTO_UNLOAD_ON_BACKGROUND] = enabled
        }
    }

    override suspend fun setOutputReserveTokens(tokens: Int) {
        val clamped = tokens.coerceIn(
            AppSettings.MIN_OUTPUT_RESERVE_TOKENS,
            AppSettings.MAX_OUTPUT_RESERVE_TOKENS,
        )
        dataStore.edit { prefs ->
            prefs[Keys.OUTPUT_RESERVE_TOKENS] = clamped
        }
    }

    override suspend fun setPreferredBackend(backend: PreferredBackend) {
        dataStore.edit { prefs ->
            prefs[Keys.PREFERRED_BACKEND] = backend.name
        }
    }
}
