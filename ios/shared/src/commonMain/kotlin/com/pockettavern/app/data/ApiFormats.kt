package com.pockettavern.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Request/response formats, carried over from the Android app's data/remote/api package.

@Serializable
data class OaiChatRequest(
    val model: String,
    val messages: List<OaiMessage>,
    val stream: Boolean = true,
    val temperature: Float? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    @SerialName("top_p") val topP: Float? = null,
    @SerialName("top_k") val topK: Int? = null,
    @SerialName("frequency_penalty") val frequencyPenalty: Float? = null,
    @SerialName("presence_penalty") val presencePenalty: Float? = null,
    @SerialName("repetition_penalty") val repetitionPenalty: Float? = null,
    @SerialName("min_p") val minP: Float? = null,
    @SerialName("top_a") val topA: Float? = null,
    val stop: List<String>? = null,
    val seed: Int? = null,
    // OpenAI's own newer models reject max_tokens and want this instead
    @SerialName("max_completion_tokens") val maxCompletionTokens: Int? = null
)

@Serializable
data class OaiMessage(
    val role: String,       // "system", "user", "assistant"
    val content: String
)

@Serializable
data class OaiTextRequest(
    val model: String,
    val prompt: String,
    val stream: Boolean = true,
    val temperature: Float? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    @SerialName("top_p") val topP: Float? = null,
    // Extended sampler params (ooba/vLLM/Aphrodite/TabbyAPI accept these; null = omitted)
    @SerialName("top_k") val topK: Int? = null,
    @SerialName("min_p") val minP: Float? = null,
    @SerialName("repetition_penalty") val repetitionPenalty: Float? = null,
    @SerialName("frequency_penalty") val frequencyPenalty: Float? = null,
    @SerialName("presence_penalty") val presencePenalty: Float? = null,
    @SerialName("guidance_scale") val guidanceScale: Float? = null,
    @SerialName("smoothing_curve") val smoothingCurve: Float? = null,
    @SerialName("skip_special_tokens") val skipSpecialTokens: Boolean? = null,
    val stop: List<String>? = null
)

@Serializable
data class OaiModelsResponse(
    val data: List<OaiModelInfo> = emptyList()
)

@Serializable
data class OaiModelInfo(
    val id: String,
    @SerialName("context_length") val contextLength: Int? = null
)

@Serializable
data class OaiStreamChunk(
    val id: String = "",
    val choices: List<OaiStreamChoice> = emptyList()
)

@Serializable
data class OaiStreamChoice(
    val index: Int = 0,
    val delta: OaiStreamDelta? = null,
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class OaiStreamDelta(
    val role: String? = null,
    val content: String? = null,
    @SerialName("reasoning_content") val reasoningContent: String? = null,
    val reasoning: String? = null
)

@Serializable
data class KoboldGenerateRequest(
    val prompt: String,
    @SerialName("max_length") val maxLength: Int = 200,
    @SerialName("max_context_length") val maxContextLength: Int = 4096,
    @SerialName("min_length") val minLength: Int = 0,
    val temperature: Float = 0.7f,
    @SerialName("top_p") val topP: Float = 0.92f,
    @SerialName("top_k") val topK: Int = 0,
    @SerialName("top_a") val topA: Float = 0f,
    @SerialName("min_p") val minP: Float = 0f,
    val typical: Float = 1f,
    val tfs: Float = 1f,
    @SerialName("rep_pen") val repPen: Float = 1.0f,
    @SerialName("rep_pen_range") val repPenRange: Int = 0,
    @SerialName("rep_pen_slope") val repPenSlope: Float = 1f,
    @SerialName("dry_multiplier") val dryMultiplier: Float = 0f,
    @SerialName("dry_base") val dryBase: Float = 1.75f,
    @SerialName("dry_allowed_length") val dryAllowedLength: Int = 2,
    @SerialName("dry_penalty_last_n") val dryPenaltyLastN: Int = 0,
    @SerialName("xtc_threshold") val xtcThreshold: Float = 0.1f,
    @SerialName("xtc_probability") val xtcProbability: Float = 0f,
    @SerialName("smoothing_factor") val smoothingFactor: Float = 0f,
    val mirostat: Int = 0,
    @SerialName("mirostat_tau") val mirostatTau: Float = 5f,
    @SerialName("mirostat_eta") val mirostatEta: Float = 0.1f,
    @SerialName("stop_sequence") val stopSequence: List<String> = emptyList(),
    @SerialName("sampler_order") val samplerOrder: List<Int>? = null,
    val grammar: String? = null,
    @SerialName("trim_stop") val trimStop: Boolean = true,
    @SerialName("ban_eos_token") val banEosToken: Boolean = false,
    @SerialName("add_bos_token") val addBosToken: Boolean = true,
    val stream: Boolean = false
)

@Serializable
data class KoboldModelResponse(
    val result: String = ""
)

@Serializable
data class LlamaCppRequest(
    val prompt: String,
    @SerialName("n_predict") val nPredict: Int = 200,
    val temperature: Float = 0.8f,
    @SerialName("top_p") val topP: Float = 0.95f,
    @SerialName("top_k") val topK: Int = 40,
    @SerialName("min_p") val minP: Float = 0.05f,
    @SerialName("repeat_penalty") val repeatPenalty: Float = 1.1f,
    @SerialName("repeat_last_n") val repeatLastN: Int = 64,
    @SerialName("frequency_penalty") val frequencyPenalty: Float = 0f,
    @SerialName("presence_penalty") val presencePenalty: Float = 0f,
    @SerialName("typical_p") val typicalP: Float = 1.0f,
    @SerialName("dry_multiplier") val dryMultiplier: Float = 0f,
    @SerialName("dry_base") val dryBase: Float = 1.75f,
    @SerialName("dry_allowed_length") val dryAllowedLength: Int = 2,
    @SerialName("dry_penalty_last_n") val dryPenaltyLastN: Int = 0,
    @SerialName("xtc_threshold") val xtcThreshold: Float = 0.1f,
    @SerialName("xtc_probability") val xtcProbability: Float = 0f,
    val mirostat: Int = 0,
    @SerialName("mirostat_tau") val mirostatTau: Float = 5f,
    @SerialName("mirostat_eta") val mirostatEta: Float = 0.1f,
    val stop: List<String> = emptyList(),
    val stream: Boolean = true,
    val seed: Int = -1,
    @SerialName("cache_prompt") val cachePrompt: Boolean = true
)

@Serializable
data class LlamaCppStreamChunk(
    val content: String = "",
    val stop: Boolean = false,
    @SerialName("tokens_predicted") val tokensPredicted: Int = 0
)

@Serializable
data class OllamaChatMessage(
    val role: String,   // "system", "user", "assistant"
    val content: String
)

@Serializable
data class OllamaOptions(
    val temperature: Float? = null,
    @SerialName("top_p") val topP: Float? = null,
    @SerialName("top_k") val topK: Int? = null,
    @SerialName("repeat_penalty") val repeatPenalty: Float? = null,
    @SerialName("num_predict") val numPredict: Int? = null,
    @SerialName("num_ctx") val numCtx: Int? = null,
    val mirostat: Int? = null,
    @SerialName("mirostat_tau") val mirostatTau: Float? = null,
    @SerialName("mirostat_eta") val mirostatEta: Float? = null,
    val stop: List<String>? = null
)

@Serializable
data class OllamaGenerateRequest(
    val model: String,
    val prompt: String,
    val stream: Boolean = true,
    val options: OllamaOptions = OllamaOptions(),
    val system: String? = null,
    @SerialName("raw") val raw: Boolean = false
)

@Serializable
data class OllamaTagsResponse(
    val models: List<OllamaModel> = emptyList()
)

@Serializable
data class OllamaModel(
    val name: String,
    val size: Long = 0
)

@Serializable
data class OllamaStreamChunk(
    val model: String = "",
    val response: String = "",
    val message: OllamaChatMessage? = null,
    val done: Boolean = false,
    val error: String? = null
)
