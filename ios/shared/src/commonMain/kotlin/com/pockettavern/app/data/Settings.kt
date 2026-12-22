package com.pockettavern.app.data

import com.pockettavern.app.Platform
import com.pockettavern.app.domain.model.ApiConfiguration
import com.pockettavern.app.domain.model.OaiPreset
import com.pockettavern.app.domain.model.TextGenPreset
import com.pockettavern.app.domain.model.UserPersona
import com.pockettavern.app.util.DebugLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Connection(val url: String = "", val model: String = "")

@Serializable
data class AppSettings(
    val providerId: String = "openrouter",
    val connections: Map<String, Connection> = emptyMap(),
    val showThoughts: Boolean = false,

    val temperature: Float = 1.0f,
    val temperatureEnabled: Boolean = true,
    val topP: Float = 0.95f,
    val topPEnabled: Boolean = false,
    val maxTokens: Int = 800,
    val contextSize: Int = 8192,
    val instructTemplate: String = "",
    val mainPrompt: String = DEFAULT_MAIN_PROMPT,

    val personaName: String = "User",
    val personaDescription: String = "",
    val noSpeakForUser: Boolean = true,

    val speechRate: Float = 0.5f,
    val speechFilter: String = "all",
    val autoRead: Boolean = false,
) {
    val provider: Provider get() = Providers.byId(providerId)
    val connection: Connection get() = connections[providerId] ?: Connection()

    fun withConnection(change: (Connection) -> Connection) =
        copy(connections = connections + (providerId to change(connection)))

    fun persona() = UserPersona(
        name = personaName.ifBlank { "User" },
        description = personaDescription,
        noSpeakForUser = noSpeakForUser,
    )

    fun apiConfiguration(apiKey: String): ApiConfiguration {
        val p = provider
        val c = connection
        return ApiConfiguration(
            mainApi = if (p.textCompletion) "textgenerationwebui" else "openai",
            textGenType = if (p.textCompletion) p.id else "",
            apiServer = if (p.textCompletion) c.url.trim() else "",
            chatCompletionSource = if (p.textCompletion) "" else p.id,
            customUrl = c.url.trim().takeIf { p.needsUrl && !p.textCompletion },
            apiKey = apiKey.trim(),
            currentModel = c.model.trim(),
            showThoughts = showThoughts,
        )
    }

    fun oaiPreset() = OaiPreset(
        name = "iPhone",
        temperature = temperature,
        temperatureEnabled = temperatureEnabled,
        topP = topP,
        topPEnabled = topPEnabled,
        maxTokens = maxTokens,
        contextSize = contextSize,
        contextSizeEnabled = true,
    )

    fun textGenPreset() = TextGenPreset(
        name = "iPhone",
        maxNewTokens = maxTokens,
        truncationLength = contextSize,
        temperature = if (temperatureEnabled) temperature else 0.8f,
        topP = if (topPEnabled) topP else 1f,
        topK = 0,
        minP = 0.05f,
        repPen = 1.1f,
        repPenRange = 512,
    )

    companion object {
        const val DEFAULT_MAIN_PROMPT =
            "You are {{char}} in an ongoing roleplay with {{user}}. Reply only as {{char}} and the side characters, " +
                "stay in character, and move the scene forward."
    }
}

class SettingsStore(private val platform: Platform) {
    private val file = platform.dataDir / "settings.json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true; prettyPrint = true }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state

    private fun load(): AppSettings = try {
        if (platform.files.exists(file))
            json.decodeFromString(AppSettings.serializer(), platform.files.read(file) { readUtf8() })
        else AppSettings()
    } catch (e: Exception) {
        DebugLogger.logError("Settings", "Could not read settings, using defaults", e)
        AppSettings()
    }

    fun update(change: (AppSettings) -> AppSettings) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        try {
            platform.files.writeAtomically(file, json.encodeToString(AppSettings.serializer(), next))
        } catch (e: Exception) {
            DebugLogger.logError("Settings", "Could not save settings", e)
        }
    }

    fun reload() { _state.value = load() }

    // ── API keys: kept in the iPhone Keychain, one per service, never in settings.json or backups ──

    private val sessionKeys = mutableMapOf<String, String>()

    fun apiKey(providerId: String = _state.value.providerId): String =
        sessionKeys[providerId] ?: platform.loadSecret("apikey_$providerId").orEmpty()

    /** Returns false if the Keychain refused it; the key then only lasts until the app closes. */
    fun saveApiKey(providerId: String, key: String): Boolean {
        val stored = platform.saveSecret("apikey_$providerId", key.trim())
        if (stored) sessionKeys.remove(providerId) else sessionKeys[providerId] = key.trim()
        return stored
    }
}
