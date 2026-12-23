package com.kozo.kozoedge.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class PreferredBackend {
    AUTO,
    CPU,
    GPU,
    NPU,
}

data class AppSettings(
    val defaultModelId: String? = null,
    val autoUnloadOnBackground: Boolean = true,
    val outputReserveTokens: Int = DEFAULT_OUTPUT_RESERVE_TOKENS,
    val preferredBackend: PreferredBackend = PreferredBackend.AUTO,
    val enableThinking: Boolean = false,
    val cpuThreadCount: Int = DEFAULT_CPU_THREADS,
    val maxContextOverrideTokens: Int = DEFAULT_MAX_CONTEXT_OVERRIDE,
    val temperature: Double = DEFAULT_TEMPERATURE,
    val topK: Int = DEFAULT_TOP_K,
    val topP: Double = DEFAULT_TOP_P,
    val ramOverrideGb: Int? = null,
) {
    companion object {
        const val DEFAULT_OUTPUT_RESERVE_TOKENS = 512
        const val MIN_OUTPUT_RESERVE_TOKENS = 128
        const val MAX_OUTPUT_RESERVE_TOKENS = 2048
        const val DEFAULT_CPU_THREADS = 4
        const val DEFAULT_MAX_CONTEXT_OVERRIDE = 4096
        const val MIN_CONTEXT_TOKENS = 1024
        const val MAX_CONTEXT_TOKENS = 16384
        const val RAM_WARNING_CONTEXT_THRESHOLD = 10_000
        const val DEFAULT_TEMPERATURE = 0.7
        const val MIN_TEMPERATURE = 0.0
        const val MAX_TEMPERATURE = 2.0
        const val DEFAULT_TOP_K = 40
        const val MIN_TOP_K = 1
        const val MAX_TOP_K = 100
        const val DEFAULT_TOP_P = 0.95
        const val MIN_TOP_P = 0.05
        const val MAX_TOP_P = 1.0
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
    suspend fun setEnableThinking(enabled: Boolean)
    suspend fun setCpuThreadCount(threads: Int)
    suspend fun setMaxContextOverrideTokens(tokens: Int)
    suspend fun setTemperature(temperature: Double)
    suspend fun setTopK(topK: Int)
    suspend fun setTopP(topP: Double)
    suspend fun resetSamplerDefaults()
    suspend fun setRamOverrideGb(ramGb: Int?)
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
        val ENABLE_THINKING = booleanPreferencesKey("enable_thinking")
        val CPU_THREAD_COUNT = intPreferencesKey("cpu_thread_count")
        val MAX_CONTEXT_OVERRIDE_TOKENS = intPreferencesKey("max_context_override_tokens")
        val TEMPERATURE = doublePreferencesKey("sampler_temperature")
        val TOP_K = intPreferencesKey("sampler_top_k")
        val TOP_P = doublePreferencesKey("sampler_top_p")
        val RAM_OVERRIDE_GB = intPreferencesKey("ram_override_gb")
    }

    override val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        val backendName = prefs[Keys.PREFERRED_BACKEND]
        val backend = runCatching {
            if (backendName != null) PreferredBackend.valueOf(backendName) else PreferredBackend.AUTO
        }.getOrDefault(PreferredBackend.AUTO)

        AppSettings(
            defaultModelId = prefs[Keys.DEFAULT_MODEL_ID]?.takeIf { it.isNotBlank() },
            autoUnloadOnBackground = prefs[Keys.AUTO_UNLOAD_ON_BACKGROUND] ?: true,
            outputReserveTokens = (prefs[Keys.OUTPUT_RESERVE_TOKENS]
                ?: AppSettings.DEFAULT_OUTPUT_RESERVE_TOKENS)
                .coerceIn(AppSettings.MIN_OUTPUT_RESERVE_TOKENS, AppSettings.MAX_OUTPUT_RESERVE_TOKENS),
            preferredBackend = backend,
            enableThinking = prefs[Keys.ENABLE_THINKING] ?: false,
            cpuThreadCount = (prefs[Keys.CPU_THREAD_COUNT] ?: AppSettings.DEFAULT_CPU_THREADS)
                .coerceIn(0, 8),
            maxContextOverrideTokens = (prefs[Keys.MAX_CONTEXT_OVERRIDE_TOKENS]
                ?: AppSettings.DEFAULT_MAX_CONTEXT_OVERRIDE)
                .coerceIn(AppSettings.MIN_CONTEXT_TOKENS, AppSettings.MAX_CONTEXT_TOKENS),
            temperature = (prefs[Keys.TEMPERATURE] ?: AppSettings.DEFAULT_TEMPERATURE)
                .coerceIn(AppSettings.MIN_TEMPERATURE, AppSettings.MAX_TEMPERATURE),
            topK = (prefs[Keys.TOP_K] ?: AppSettings.DEFAULT_TOP_K)
                .coerceIn(AppSettings.MIN_TOP_K, AppSettings.MAX_TOP_K),
            topP = (prefs[Keys.TOP_P] ?: AppSettings.DEFAULT_TOP_P)
                .coerceIn(AppSettings.MIN_TOP_P, AppSettings.MAX_TOP_P),
            ramOverrideGb = prefs[Keys.RAM_OVERRIDE_GB]?.takeIf { it in setOf(4, 6, 8, 12, 16) },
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

    override suspend fun setEnableThinking(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.ENABLE_THINKING] = enabled
        }
    }

    override suspend fun setCpuThreadCount(threads: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.CPU_THREAD_COUNT] = threads.coerceIn(0, 8)
        }
    }

    override suspend fun setMaxContextOverrideTokens(tokens: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.MAX_CONTEXT_OVERRIDE_TOKENS] =
                tokens.coerceIn(AppSettings.MIN_CONTEXT_TOKENS, AppSettings.MAX_CONTEXT_TOKENS)
        }
    }

    override suspend fun setTemperature(temperature: Double) {
        dataStore.edit { prefs ->
            prefs[Keys.TEMPERATURE] =
                temperature.coerceIn(AppSettings.MIN_TEMPERATURE, AppSettings.MAX_TEMPERATURE)
        }
    }

    override suspend fun setTopK(topK: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.TOP_K] = topK.coerceIn(AppSettings.MIN_TOP_K, AppSettings.MAX_TOP_K)
        }
    }

    override suspend fun setTopP(topP: Double) {
        dataStore.edit { prefs ->
            prefs[Keys.TOP_P] = topP.coerceIn(AppSettings.MIN_TOP_P, AppSettings.MAX_TOP_P)
        }
    }

    override suspend fun resetSamplerDefaults() {
        dataStore.edit { prefs ->
            prefs[Keys.TEMPERATURE] = AppSettings.DEFAULT_TEMPERATURE
            prefs[Keys.TOP_K] = AppSettings.DEFAULT_TOP_K
            prefs[Keys.TOP_P] = AppSettings.DEFAULT_TOP_P
        }
    }

    override suspend fun setRamOverrideGb(ramGb: Int?) {
        dataStore.edit { prefs ->
            if (ramGb == null) {
                prefs.remove(Keys.RAM_OVERRIDE_GB)
            } else {
                prefs[Keys.RAM_OVERRIDE_GB] = ramGb
            }
        }
    }
}
