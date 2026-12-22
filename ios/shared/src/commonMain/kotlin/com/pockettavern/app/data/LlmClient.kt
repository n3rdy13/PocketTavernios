package com.pockettavern.app.data

import com.pockettavern.app.domain.model.ApiConfiguration
import com.pockettavern.app.domain.model.AvailableModel
import com.pockettavern.app.domain.model.OaiPreset
import com.pockettavern.app.domain.model.PromptMessage
import com.pockettavern.app.domain.model.StreamEvent
import com.pockettavern.app.domain.model.TextGenPreset
import com.pockettavern.app.util.DebugLogger
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import io.ktor.utils.io.readLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Talks to the AI service. Port of the Android app's LlmRepository: same endpoints and request
 * bodies, using Ktor instead of OkHttp and without the on-device engines.
 */
class LlmClient(private val http: HttpClient) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true; explicitNulls = false; coerceInputValues = true }

    private class ApiException(message: String) : Exception(message)

    /** Emits tokens as they arrive, then exactly one Complete or Error. */
    fun generate(
        config: ApiConfiguration,
        prompt: String,
        messages: List<PromptMessage>,
        textPreset: TextGenPreset,
        oaiPreset: OaiPreset,
        stopSequences: List<String>,
    ): Flow<StreamEvent> = channelFlow {
        val output = Output(config.showThoughts) { send(it) }
        try {
            when {
                config.usesChatCompletions -> streamChat(config, messages, oaiPreset, output)
                config.textGenType == "koboldcpp" -> streamKobold(config, prompt, textPreset, stopSequences, output)
                config.textGenType == "ollama" -> streamOllama(config, prompt, textPreset, stopSequences, output)
                config.textGenType == "llamacpp" -> streamLlamaCpp(config, prompt, textPreset, stopSequences, output)
                else -> streamText(config, prompt, textPreset, stopSequences, output)
            }
            output.finish()
            val text = output.text.toString()
            DebugLogger.log("Reply finished: ${text.length} characters")
            if (text.isBlank()) send(StreamEvent.Error(EMPTY_REPLY))
            else send(StreamEvent.Complete(text, output.thinking.toString()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLogger.logError("LlmClient", "Generation failed", e)
            send(StreamEvent.Error(describe(e, config)))
        }
    }.flowOn(Dispatchers.IO)

    /** Returns the service's models. Throws with a readable message if it can't be reached. */
    suspend fun models(config: ApiConfiguration): List<AvailableModel> = try {
        val base = config.apiServer.trimEnd('/')
        when {
            !config.usesChatCompletions && config.textGenType == "koboldcpp" ->
                fetch("$base/api/v1/model", config, KoboldModelResponse.serializer()).result
                    .takeIf { it.isNotBlank() }?.let { listOf(AvailableModel(it)) }.orEmpty()
            !config.usesChatCompletions && config.textGenType == "ollama" ->
                fetch("$base/api/tags", config, OllamaTagsResponse.serializer()).models.map { AvailableModel(it.name) }
            else ->
                fetch("${openAiBase(config)}/models", config, OaiModelsResponse.serializer()).data
                    .map { AvailableModel(it.id.removePrefix("models/"), contextLength = it.contextLength) }
                    .sortedBy { it.id.lowercase() }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        DebugLogger.logError("LlmClient", "Could not list models", e)
        throw Exception(describe(e, config))
    }

    /** KoboldCpp keeps generating after a disconnect unless told to stop. */
    suspend fun abort(config: ApiConfiguration) {
        if (config.usesChatCompletions || config.textGenType != "koboldcpp") return
        try {
            http.preparePost("${config.apiServer.trimEnd('/')}/api/extra/abort") { jsonBody("{}") }.execute { }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLogger.logError("LlmClient", "Abort failed", e)
        }
    }

    // ── Chat completions (cloud services and OpenAI-compatible servers) ──────

    private suspend fun streamChat(config: ApiConfiguration, messages: List<PromptMessage>, p: OaiPreset, out: Output) {
        val maxTokens = p.maxTokens.takeIf { p.maxTokensEnabled }
        val openAi = config.chatCompletionSource == "openai"
        val body = OaiChatRequest(
            model = config.currentModel,
            messages = messages.map { OaiMessage(it.role, it.content) },
            temperature = p.temperature.takeIf { p.temperatureEnabled },
            topP = p.topP.takeIf { p.topPEnabled },
            maxTokens = maxTokens.takeIf { !openAi },
            maxCompletionTokens = maxTokens.takeIf { openAi },
        )
        DebugLogger.logSection("Request to ${config.displayName}: ${body.model}, ${messages.size} messages")
        stream("${openAiBase(config)}/chat/completions", json.encodeToString(OaiChatRequest.serializer(), body), config) { data ->
            val delta = json.decodeFromString(OaiStreamChunk.serializer(), data).choices.firstOrNull()?.delta
            (delta?.reasoningContent ?: delta?.reasoning)?.let { out.think(it) }
            delta?.content?.let { out.add(it) }
            false
        }
    }

    private suspend fun streamText(config: ApiConfiguration, prompt: String, p: TextGenPreset, stop: List<String>, out: Output) {
        val body = OaiTextRequest(
            model = config.currentModel,
            prompt = prompt,
            temperature = p.temperature,
            maxTokens = p.maxNewTokens,
            topP = p.topP,
            topK = p.topK.takeIf { it > 0 },
            minP = p.minP.takeIf { it > 0f },
            repetitionPenalty = p.repPen,
            stop = stop.ifEmpty { null },
        )
        stream("${openAiBase(config)}/completions", json.encodeToString(OaiTextRequest.serializer(), body), config) { data ->
            val choice = json.parseToJsonElement(data).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            choice?.get("text").text()?.let { out.add(it) }
            false
        }
    }

    // ── Home servers ─────────────────────────────────────────────────────────

    private suspend fun streamKobold(config: ApiConfiguration, prompt: String, p: TextGenPreset, stop: List<String>, out: Output) {
        val body = KoboldGenerateRequest(
            prompt = prompt,
            maxLength = p.maxNewTokens ?: 200,
            maxContextLength = p.truncationLength,
            temperature = p.temperature,
            topP = p.topP,
            topK = p.topK,
            minP = p.minP,
            repPen = p.repPen,
            repPenRange = p.repPenRange,
            stopSequence = stop,
            stream = true,
        )
        stream("${config.apiServer.trimEnd('/')}/api/extra/generate/stream", json.encodeToString(KoboldGenerateRequest.serializer(), body), config) { data ->
            json.parseToJsonElement(data).jsonObject["token"].text()?.let { out.add(it) }
            false
        }
    }

    private suspend fun streamLlamaCpp(config: ApiConfiguration, prompt: String, p: TextGenPreset, stop: List<String>, out: Output) {
        val body = LlamaCppRequest(
            prompt = prompt,
            nPredict = p.maxNewTokens ?: 200,
            temperature = p.temperature,
            topP = p.topP,
            topK = p.topK,
            minP = p.minP,
            repeatPenalty = p.repPen,
            repeatLastN = p.repPenRange,
            stop = stop,
        )
        stream("${config.apiServer.trimEnd('/')}/completion", json.encodeToString(LlamaCppRequest.serializer(), body), config) { data ->
            val chunk = json.decodeFromString(LlamaCppStreamChunk.serializer(), data)
            out.add(chunk.content)
            chunk.stop
        }
    }

    private suspend fun streamOllama(config: ApiConfiguration, prompt: String, p: TextGenPreset, stop: List<String>, out: Output) {
        val body = OllamaGenerateRequest(
            model = config.currentModel,
            prompt = prompt,
            options = OllamaOptions(
                temperature = p.temperature,
                topP = p.topP,
                topK = p.topK,
                repeatPenalty = p.repPen,
                numPredict = p.maxNewTokens,
                numCtx = p.truncationLength,
                stop = stop.ifEmpty { null },
            ),
        )
        // Ollama sends bare JSON lines rather than "data:" events.
        stream("${config.apiServer.trimEnd('/')}/api/generate", json.encodeToString(OllamaGenerateRequest.serializer(), body), config, sse = false) { data ->
            val chunk = json.decodeFromString(OllamaStreamChunk.serializer(), data)
            out.add(chunk.response)
            chunk.done
        }
    }

    // ── Shared plumbing ──────────────────────────────────────────────────────

    /** POSTs [body] and passes each streamed event to [onData], which returns true to finish early. */
    private suspend fun stream(url: String, body: String, config: ApiConfiguration, sse: Boolean = true, onData: suspend (String) -> Boolean) {
        DebugLogger.log("POST $url")
        http.preparePost(url) { auth(config); jsonBody(body) }.execute { response ->
            if (!response.status.isSuccess()) throw httpError(response, config)
            val channel = response.bodyAsChannel()
            while (true) {
                val line = channel.readLine() ?: break
                val data = when {
                    !sse -> line.trim()
                    line.startsWith("data:") -> line.removePrefix("data:").trim()
                    else -> continue
                }
                if (data.isEmpty()) continue
                if (data == "[DONE]") break
                // Some services report failures inside an otherwise successful stream.
                errorMessage(data)?.let { throw ApiException("${config.displayName}: $it") }
                val done = try {
                    onData(data)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DebugLogger.logError("LlmClient", "Skipped unreadable chunk: ${data.take(200)}", e)
                    false
                }
                if (done) break
            }
        }
    }

    private suspend fun <T> fetch(url: String, config: ApiConfiguration, serializer: kotlinx.serialization.KSerializer<T>): T {
        DebugLogger.log("GET $url")
        val response = http.get(url) { auth(config) }
        if (!response.status.isSuccess()) throw httpError(response, config)
        return json.decodeFromString(serializer, response.bodyAsText())
    }

    private fun HttpRequestBuilder.auth(config: ApiConfiguration) {
        if (config.apiKey.isBlank()) return
        if (config.chatCompletionSource == "claude") {
            header("x-api-key", config.apiKey)
            header("anthropic-version", "2023-06-01")
        }
        header("Authorization", "Bearer ${config.apiKey}")
    }

    private fun HttpRequestBuilder.jsonBody(text: String) = setBody(TextContent(text, ContentType.Application.Json))

    /** Base address up to and including the version, whether or not the user typed "/v1". */
    private fun openAiBase(config: ApiConfiguration): String {
        val base = (if (config.usesChatCompletions) config.chatCompletionBaseUrl else config.apiServer)
            .trimEnd('/').removeSuffix("/chat/completions").removeSuffix("/v1")
        return if (config.chatCompletionSource == "makersuite") base else "$base/v1"  // Google's address has no /v1
    }

    private suspend fun httpError(response: HttpResponse, config: ApiConfiguration): ApiException {
        val body = try { response.bodyAsText() } catch (_: Exception) { "" }
        val detail = errorMessage(body) ?: body.take(200).trim()
        DebugLogger.log("HTTP ${response.status.value}: ${detail.take(300)}")
        val meaning = when (response.status.value) {
            401, 403 -> "rejected the API key"
            402 -> "says the account is out of credit"
            404 -> "could not find that model or address"
            429 -> "is rate-limiting you. Wait a moment and try again"
            in 500..599 -> "is having problems right now"
            else -> "returned an error"
        }
        return ApiException("${config.displayName} $meaning (HTTP ${response.status.value})." + if (detail.isNotBlank()) "\n$detail" else "")
    }

    private fun errorMessage(body: String): String? {
        val root: JsonElement = try { json.parseToJsonElement(body) } catch (_: Exception) { return null }
        val obj = root as? JsonObject ?: (root as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return when (val error = obj["error"]) {
            is JsonObject -> error["message"].text() ?: error.toString().take(200)
            is JsonPrimitive -> error.contentOrNull?.ifBlank { null }
            else -> null
        }
    }

    private fun describe(e: Exception, config: ApiConfiguration): String {
        if (e is ApiException) return e.message.orEmpty()
        val where = if (config.usesChatCompletions) config.displayName else config.apiServer.ifBlank { config.displayName }
        val tip = if (Providers.all.any { it.needsUrl && it.id in listOf(config.textGenType, config.chatCompletionSource) })
            "Check the address, that the server is running, and that your phone is on the same network."
        else "Check your internet connection."
        return "Couldn't reach $where. $tip\n(${e.message ?: e::class.simpleName})"
    }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

    /**
     * Collects the reply and separates out <think>…</think> reasoning, including tags that
     * arrive split across several chunks.
     */
    private class Output(private val showThoughts: Boolean, private val emit: suspend (StreamEvent) -> Unit) {
        val text = StringBuilder()
        val thinking = StringBuilder()
        private var inThink = false
        private var pending = ""

        suspend fun think(token: String) {
            if (token.isEmpty() || !showThoughts) return
            thinking.append(token)
            emit(StreamEvent.ThinkingToken(token, thinking.toString()))
        }

        suspend fun add(token: String) {
            pending += token
            while (true) {
                val tag = if (inThink) "</think>" else "<think>"
                val at = pending.indexOf(tag)
                if (at >= 0) {
                    write(pending.substring(0, at))
                    pending = pending.substring(at + tag.length)
                    inThink = !inThink
                    continue
                }
                // Hold back anything that might be the start of a tag.
                val keep = (tag.length - 1 downTo 1).firstOrNull { pending.endsWith(tag.take(it)) } ?: 0
                write(pending.dropLast(keep))
                pending = pending.takeLast(keep)
                return
            }
        }

        suspend fun finish() { write(pending); pending = "" }

        private suspend fun write(part: String) {
            if (part.isEmpty()) return
            if (inThink) { think(part); return }
            val clean = if (text.isEmpty()) part.trimStart() else part
            if (clean.isEmpty()) return
            text.append(clean)
            emit(StreamEvent.Token(clean, text.toString()))
        }
    }

    companion object {
        const val EMPTY_REPLY = "The AI sent back an empty reply. Try again, or pick a different model."
    }
}
