package com.pockettavern.app

import com.pockettavern.app.data.AppSettings
import com.pockettavern.app.data.CharacterStore
import com.pockettavern.app.data.ChatStore
import com.pockettavern.app.data.InstructTemplates
import com.pockettavern.app.data.LlmClient
import com.pockettavern.app.data.SettingsStore
import com.pockettavern.app.domain.model.Character
import com.pockettavern.app.domain.model.Chat
import com.pockettavern.app.domain.model.ChatContext
import com.pockettavern.app.domain.model.ChatInfo
import com.pockettavern.app.domain.model.ChatMessage
import com.pockettavern.app.domain.model.StreamEvent
import com.pockettavern.app.domain.prompt.PromptBuilder
import com.pockettavern.app.util.DebugLogger
import com.pockettavern.app.util.TtsTextFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Instant

data class ChatState(
    val character: Character? = null,
    val messages: List<ChatMessage> = emptyList(),
    val chatFile: String? = null,
    val chats: List<ChatInfo> = emptyList(),
    val loading: Boolean = true,
    val generating: Boolean = false,
    val streamingText: String = "",
    val streamingThinking: String = "",
    val speakingId: String? = null,
    val error: String? = null,
)

/**
 * The open chat. Lives outside the screens, so a reply keeps arriving while the user looks at
 * another page. All functions are called on the main thread.
 */
class ChatController(
    private val platform: Platform,
    private val scope: CoroutineScope,
    private val characters: CharacterStore,
    private val chats: ChatStore,
    private val settings: SettingsStore,
    private val llm: LlmClient,
) {
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state

    private var characterFile = ""
    private var created: Instant = Clock.System.now()
    private var job: Job? = null
    private var openJob: Job? = null
    private var finishPartial: (() -> Unit)? = null
    private val saveLock = Mutex()

    // ── Opening chats ────────────────────────────────────────────────────────

    /** Opens [chatFile], or the character's latest chat, or a new one if there are none. */
    fun open(file: String, chatFile: String? = null) {
        val s = _state.value
        if (file == characterFile && s.character != null && (chatFile == null || chatFile == s.chatFile)) {
            _state.update { it.copy(character = characters.get(file) ?: it.character) }  // may have been edited
            return
        }
        stop()
        stopSpeaking()
        characterFile = file
        _state.value = ChatState()
        openJob?.cancel()
        openJob = scope.launch {
            val character = withContext(Dispatchers.IO) { characters.get(file) }
            if (character == null) {
                _state.update { it.copy(loading = false, error = "This character's card could not be opened.") }
                return@launch
            }
            saveLock.withLock { }  // let the previous chat finish saving
            val list = withContext(Dispatchers.IO) { chats.list(character.name) }
            _state.update { it.copy(character = character, chats = list) }
            val name = chatFile ?: list.firstOrNull()?.fileName
            if (name == null) newChat() else load(name)
        }
    }

    fun switchTo(chatFile: String) {
        stop()
        stopSpeaking()
        openJob?.cancel()
        openJob = scope.launch { load(chatFile) }
    }

    private suspend fun load(chatFile: String) {
        val character = _state.value.character ?: return
        val chat = withContext(Dispatchers.IO) { chats.load(character.name, chatFile) }
        if (chat == null) {
            _state.update { it.copy(loading = false, error = "That chat could not be opened.") }
            return
        }
        created = chat.createDate
        _state.update { it.copy(messages = chat.messages, chatFile = chatFile, loading = false) }
    }

    fun newChat() {
        val character = _state.value.character ?: return
        stop()
        stopSpeaking()
        val user = settings.state.value.persona().name
        // Every greeting on the card becomes an alternative version of the first message.
        val greetings = (listOf(character.firstMessage) + character.alternateGreetings)
            .filter { it.isNotBlank() }.map { fillNames(it, character.name, user) }
        created = Clock.System.now()
        _state.update {
            it.copy(
                messages = if (greetings.isEmpty()) emptyList() else listOf(
                    ChatMessage(content = greetings[0], isUser = false, swipes = greetings.takeIf { g -> g.size > 1 }.orEmpty())
                ),
                chatFile = chats.newFileName(character.name),
                loading = false,
            )
        }
        save()
    }

    fun deleteChat(chatFile: String) {
        val character = _state.value.character ?: return
        if (chatFile == _state.value.chatFile) { stop(); stopSpeaking() }
        scope.launch {
            val list = saveLock.withLock {
                withContext(Dispatchers.IO) {
                    chats.delete(character.name, chatFile)
                    chats.list(character.name)
                }
            }
            _state.update { it.copy(chats = list) }
            if (chatFile == _state.value.chatFile) list.firstOrNull()?.let { load(it.fileName) } ?: newChat()
        }
    }

    /** Forgets the open chat, for example because its character was deleted or a backup was restored. */
    fun close() {
        stop()
        stopSpeaking()
        openJob?.cancel()
        characterFile = ""
        _state.value = ChatState()
    }

    // ── Replies ──────────────────────────────────────────────────────────────

    fun send(text: String): Boolean {
        val s = _state.value
        val trimmed = text.trim()
        if (trimmed.isEmpty() || s.generating || s.character == null || s.loading || !ready()) return false
        val user = settings.state.value.persona().name
        val message = ChatMessage(content = fillNames(trimmed, s.character.name, user), isUser = true)
        val history = s.messages
        _state.update { it.copy(messages = history + message) }
        save()
        run(history, message.content, onDone = { reply, thoughts -> append(reply, thoughts) })
        return true
    }

    /** Writes another version of the last reply, or the missing reply if the last one failed. */
    fun regenerate() {
        val s = _state.value
        if (!canRegenerate(s) || !ready()) return
        val userAt = s.messages.indexOfLast { it.isUser }
        val history = s.messages.take(userAt)
        val old = s.messages.last()
        if (old.isUser) {
            run(history, old.content, onDone = { reply, thoughts -> append(reply, thoughts) })
            return
        }
        val before = s.messages
        _state.update { it.copy(messages = before.dropLast(1)) }
        run(
            history, before[userAt].content,
            onDone = { reply, thoughts ->
                val versions = old.swipes.ifEmpty { listOf(old.content) } + reply
                _state.update {
                    it.copy(messages = before.dropLast(1) + old.copy(
                        content = reply, reasoning = thoughts, swipes = versions, swipeIndex = versions.lastIndex, rawContent = null,
                    ))
                }
            },
            onNothing = { _state.update { it.copy(messages = before) } },
        )
    }

    /** Asks the AI to carry on from where its last message stopped. */
    fun continueReply() {
        val s = _state.value
        val last = s.messages.lastOrNull() ?: return
        if (s.generating || last.isUser || !ready()) return
        run(s.messages, CONTINUE_PROMPT, onDone = { reply, _ ->
            val gap = if (last.content.trimEnd().lastOrNull() in SENTENCE_ENDS) "\n\n" else " "
            replaceContent(last.id, last.content.trimEnd() + gap + reply)
        })
    }

    /** Stops the reply and keeps whatever has arrived so far. */
    fun stop() {
        val running = job ?: return
        job = null
        running.cancel()
        finishPartial?.invoke()
        finishPartial = null
        val config = settings.state.value.apiConfiguration(settings.apiKey())
        scope.launch { withContext(Dispatchers.IO) { llm.abort(config) } }
    }

    fun canRegenerate(s: ChatState): Boolean =
        !s.generating && !s.loading && s.messages.any { it.isUser } &&
            (s.messages.last().isUser || s.messages.indexOfLast { it.isUser } == s.messages.size - 2)

    private fun ready(): Boolean {
        val s = settings.state.value
        val problem = when {
            s.provider.needsUrl && s.connection.url.isBlank() -> "Enter your server's address in Settings → AI connection."
            s.provider.needsKey && settings.apiKey().isBlank() -> "Add your ${s.provider.label} API key in Settings → AI connection."
            s.connection.model.isBlank() && s.provider.id !in MODEL_OPTIONAL -> "Choose a model in Settings → AI connection."
            else -> return true
        }
        _state.update { it.copy(error = problem) }
        return false
    }

    private fun run(
        history: List<ChatMessage>,
        userMessage: String,
        onDone: (String, String?) -> Unit,
        onNothing: () -> Unit = {},
    ) {
        stopSpeaking()
        _state.update { it.copy(generating = true, streamingText = "", streamingThinking = "", error = null) }
        val endBackground = platform.beginBackgroundWork(onExpired = { scope.launch { stop() } })

        fun finish(raw: String, thoughts: String) {
            val text = clean(raw)
            _state.update { it.copy(generating = false, streamingText = "", streamingThinking = "") }
            if (text.isBlank()) onNothing() else {
                onDone(text, thoughts.ifBlank { null })
                save()
            }
            endBackground()
        }
        finishPartial = { finish(_state.value.streamingText, _state.value.streamingThinking) }

        job = scope.launch {
            generate(history, userMessage).collect { event ->
                when (event) {
                    is StreamEvent.Token -> _state.update { it.copy(streamingText = event.accumulated) }
                    is StreamEvent.ThinkingToken -> _state.update { it.copy(streamingThinking = event.accumulatedThinking) }
                    is StreamEvent.Complete -> {
                        job = null; finishPartial = null
                        finish(event.fullText, event.thinkingText)
                        if (settings.state.value.autoRead) _state.value.messages.lastOrNull()?.let { if (!it.isUser) speak(it) }
                    }
                    is StreamEvent.Error -> {
                        // A dropped connection still keeps the part of the reply that arrived.
                        job = null; finishPartial = null
                        finish(_state.value.streamingText, _state.value.streamingThinking)
                        _state.update { it.copy(error = event.message) }
                    }
                }
            }
        }
    }

    private fun generate(history: List<ChatMessage>, userMessage: String): Flow<StreamEvent> = flow {
        val s: AppSettings = settings.state.value
        val character = characters.get(characterFile)
        if (character == null) {
            emit(StreamEvent.Error("This character's card could not be opened."))
            return@flow
        }
        val config = s.apiConfiguration(settings.apiKey())
        val template = if (config.usesChatCompletions) null else InstructTemplates.get(s.instructTemplate)
        val (lore, loreSettings) = characters.lorebook(characterFile)
        val persona = s.persona()
        val context = ChatContext(
            characterName = character.name,
            userPersona = persona,
            worldInfoEntries = lore,
            worldInfoSettings = loreSettings,
            instructTemplate = template,
            systemPromptPreset = s.mainPrompt,
            isLoaded = true,
        )
        val builder = PromptBuilder(character, context, persona.name)
        val spoken = history.filter { !it.isNarrator }
        val budget = (s.contextSize - s.maxTokens).coerceAtLeast(256)
        val oaiPreset = s.oaiPreset()
        val prompt = if (config.usesChatCompletions) "" else builder.buildPrompt(spoken, userMessage, budget)
        val messages = if (!config.usesChatCompletions) emptyList()
            else builder.buildChatCompletionMessages(spoken, userMessage, oaiPreset.promptOrder, budget)
        val stops = listOfNotNull(template?.inputSequence, template?.stopSequence).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        emitAll(llm.generate(config, prompt, messages, s.textGenPreset(), oaiPreset, stops))
    }.flowOn(Dispatchers.IO)

    /** Same cleanup as the Android app: cut off lines the model wrote for the user, fill in names. */
    private fun clean(text: String): String {
        val character = _state.value.character?.name.orEmpty()
        val user = settings.state.value.persona().name
        val extra = if (user != "User") "|${Regex.escape(user)}" else ""
        val cut = Regex("\\n\\s*(User|You|Human$extra)\\s*:").find(text)?.let { text.substring(0, it.range.first) } ?: text
        return fillNames(cut, character, user).trim()
    }

    // ── Editing messages ─────────────────────────────────────────────────────

    private fun append(reply: String, thoughts: String?) =
        _state.update { it.copy(messages = it.messages + ChatMessage(content = reply, isUser = false, reasoning = thoughts)) }

    private fun replaceContent(id: String, content: String) = _state.update { s ->
        s.copy(messages = s.messages.map { m ->
            if (m.id != id) m else m.copy(
                content = content,
                rawContent = null,
                swipes = m.swipes.mapIndexed { i, old -> if (i == m.swipeIndex) content else old },
            )
        })
    }

    fun edit(id: String, content: String) {
        if (content.isBlank() || _state.value.generating) return
        replaceContent(id, content.trim())
        save()
    }

    fun swipe(id: String, step: Int) {
        if (_state.value.generating) return
        _state.update { s ->
            s.copy(messages = s.messages.map { m ->
                val next = m.swipeIndex + step
                if (m.id != id || next !in m.swipes.indices) m
                else m.copy(content = m.swipes[next], swipeIndex = next, reasoning = null, rawContent = null)
            })
        }
        save()
    }

    fun delete(id: String, andAfter: Boolean) {
        if (_state.value.generating) return
        _state.update { s ->
            val at = s.messages.indexOfFirst { it.id == id }
            when {
                at < 0 -> s
                andAfter -> s.copy(messages = s.messages.take(at))
                else -> s.copy(messages = s.messages.filter { it.id != id })
            }
        }
        save()
    }

    fun clearError() = _state.update { it.copy(error = null) }

    // ── Read aloud ───────────────────────────────────────────────────────────

    fun speak(message: ChatMessage) {
        if (_state.value.speakingId == message.id) { stopSpeaking(); return }
        val s = settings.state.value
        val text = TtsTextFilter.filter(message.content, s.speechFilter)
        if (text.isBlank()) return
        platform.stopSpeaking()
        _state.update { it.copy(speakingId = message.id) }
        platform.speak(text, s.speechRate) {
            _state.update { if (it.speakingId == message.id) it.copy(speakingId = null) else it }
        }
    }

    fun stopSpeaking() {
        if (_state.value.speakingId == null) return
        platform.stopSpeaking()
        _state.update { it.copy(speakingId = null) }
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    private fun save() {
        val s = _state.value
        val character = s.character ?: return
        val file = s.chatFile ?: return
        val chat = Chat(file, character.name, s.messages, created)
        val user = settings.state.value.persona().name
        scope.launch {
            // The lock is fair, so saves are written in the order they were made.
            val list = saveLock.withLock {
                withContext(Dispatchers.IO) {
                    try { chats.save(chat, user) } catch (e: Exception) {
                        DebugLogger.logError("ChatController", "Could not save chat", e)
                        _state.update { it.copy(error = "This chat could not be saved: ${e.message}") }
                    }
                    chats.list(character.name)
                }
            }
            _state.update { if (it.character?.name == character.name) it.copy(chats = list) else it }
        }
    }

    private fun fillNames(text: String, character: String, user: String): String = text
        .replace("{{user}}", user, ignoreCase = true)
        .replace("{{username}}", user, ignoreCase = true)
        .replace("{{char}}", character, ignoreCase = true)
        .replace("{{charname}}", character, ignoreCase = true)

    private companion object {
        const val CONTINUE_PROMPT =
            "(OOC: Please continue the story from where it left off, maintaining the current tone and situation.)"
        val SENTENCE_ENDS = listOf('.', '!', '?', '"', '”', '*', '…', ')')
        /** These servers use whichever model is already loaded. */
        val MODEL_OPTIONAL = listOf("koboldcpp", "llamacpp", "ooba", "custom")
    }
}
