package com.pockettavern.app.data

/** An AI service the app can connect to. [id] matches the ids used by ApiConfiguration. */
data class Provider(
    val id: String,
    val label: String,
    /** Text-completion servers get one flat prompt; the rest get role-tagged messages. */
    val textCompletion: Boolean = false,
    val needsUrl: Boolean = false,
    val needsKey: Boolean = false,
    val keyOptional: Boolean = false,
    val urlExample: String = "",
    val hint: String = "",
)

object Providers {
    val all = listOf(
        Provider("openrouter", "OpenRouter", needsKey = true, hint = "One key for many models. Get it at openrouter.ai → Keys."),
        Provider("openai", "OpenAI", needsKey = true),
        Provider("claude", "Claude", needsKey = true),
        Provider("makersuite", "Google AI Studio", needsKey = true),
        Provider("nanogpt", "NanoGPT", needsKey = true),
        Provider("deepseek", "DeepSeek", needsKey = true),
        Provider("mistralai", "Mistral AI", needsKey = true),
        Provider("groq", "Groq", needsKey = true),
        Provider("xai", "xAI (Grok)", needsKey = true),
        Provider(
            "custom", "Custom (OpenAI-compatible)", needsUrl = true, keyOptional = true,
            urlExample = "http://192.168.1.100:1234/v1",
            hint = "LM Studio, TabbyAPI, vLLM and most other servers.",
        ),
        Provider(
            "koboldcpp", "KoboldCpp", textCompletion = true, needsUrl = true,
            urlExample = "http://192.168.1.100:5001",
            hint = "Start it with --host 0.0.0.0. Your phone must be on the same Wi-Fi.",
        ),
        Provider(
            "ollama", "Ollama", textCompletion = true, needsUrl = true,
            urlExample = "http://192.168.1.100:11434",
            hint = "Set OLLAMA_HOST=0.0.0.0 on the computer. Leave prompt format on None; Ollama adds its own.",
        ),
        Provider(
            "llamacpp", "llama.cpp server", textCompletion = true, needsUrl = true,
            urlExample = "http://192.168.1.100:8080",
            hint = "Pick the prompt format that matches your model.",
        ),
        Provider(
            "ooba", "Text Generation WebUI", textCompletion = true, needsUrl = true, keyOptional = true,
            urlExample = "http://192.168.1.100:5000",
            hint = "Start it with --api --listen. Pick the prompt format that matches your model.",
        ),
    )

    fun byId(id: String): Provider = all.firstOrNull { it.id == id } ?: all.first()
}
