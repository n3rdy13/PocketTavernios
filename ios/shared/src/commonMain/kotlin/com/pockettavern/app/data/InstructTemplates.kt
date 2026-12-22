package com.pockettavern.app.data

import com.pockettavern.app.domain.model.InstructTemplate
import com.pockettavern.app.res.Res
import com.pockettavern.app.util.DebugLogger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The Android app's bundled prompt formats (ChatML, Llama 3, Mistral, …). */
object InstructTemplates {
    private var loaded: Map<String, InstructTemplate>? = null

    suspend fun all(): Map<String, InstructTemplate> = loaded ?: load().also { loaded = it }

    suspend fun get(name: String): InstructTemplate? = if (name.isBlank()) null else all()[name]

    private suspend fun load(): Map<String, InstructTemplate> = try {
        Json.parseToJsonElement(Res.readBytes("files/instruct.json").decodeToString()).jsonObject
            .mapValues { (name, value) -> parse(name, value.jsonObject) }
    } catch (e: Exception) {
        DebugLogger.logError("InstructTemplates", "Could not load prompt formats", e)
        emptyMap()
    }

    private fun parse(name: String, obj: JsonObject): InstructTemplate {
        fun str(key: String) = obj[key]?.jsonPrimitive?.contentOrNull ?: ""
        val wrap = obj["wrap"]?.jsonPrimitive?.booleanOrNull ?: false
        // "wrap" means a line break between a marker and its text, e.g. "<|im_start|>user\nHello".
        fun marker(key: String) = str(key).let { if (wrap && it.isNotBlank() && !it.endsWith("\n")) it + "\n" else it }
        // PromptBuilder already ends every turn with a line break.
        fun suffix(key: String) = str(key).removeSuffix("\n")
        return InstructTemplate(
            name = name,
            systemPrompt = str("system_prompt"),
            inputSequence = marker("input_sequence"),
            inputSuffix = suffix("input_suffix"),
            outputSequence = marker("output_sequence"),
            outputSuffix = suffix("output_suffix"),
            firstOutputSequence = marker("first_output_sequence"),
            lastOutputSequence = marker("last_output_sequence"),
            systemSequence = marker("system_sequence"),
            systemSuffix = suffix("system_suffix"),
            stopSequence = str("stop_sequence"),
            separatorSequence = str("separator_sequence"),
            wrap = wrap,
        )
    }
}
