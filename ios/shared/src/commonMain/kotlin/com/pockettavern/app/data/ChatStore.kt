package com.pockettavern.app.data

import com.pockettavern.app.Platform
import com.pockettavern.app.domain.model.Chat
import com.pockettavern.app.domain.model.ChatInfo
import com.pockettavern.app.domain.model.ChatMessage
import com.pockettavern.app.util.DebugLogger
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okio.Path
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
private data class ChatHeader(
    @SerialName("user_name") val userName: String = "User",
    @SerialName("character_name") val characterName: String = "",
    @SerialName("create_date") val createDate: String = "",
)

@Serializable
private data class ChatLine(
    val name: String = "",
    @SerialName("is_user") val isUser: Boolean = false,
    @SerialName("is_system") val isSystem: Boolean = false,
    @SerialName("send_date") val sendDate: String = "",
    val mes: String = "",
    val extra: JsonObject = JsonObject(emptyMap()),
    val swipes: List<String>? = null,
    @SerialName("swipe_id") val swipeId: Int? = null,
)

data class RecentChat(val characterName: String, val info: ChatInfo)

/**
 * Chats are SillyTavern-compatible .jsonl files in the same folders the Android app uses:
 * chats/<character name>/<chat>.jsonl. Line 1 is the header, then one line per message.
 */
class ChatStore(private val platform: Platform) {
    private val fs = platform.files
    private val root = platform.dataDir / "chats"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true; explicitNulls = false; coerceInputValues = true }

    private fun folder(characterName: String): Path = root / safeFileName(characterName)

    fun list(characterName: String): List<ChatInfo> {
        val dir = folder(characterName)
        if (!fs.exists(dir)) return emptyList()
        return fs.list(dir).filter { it.name.endsWith(".jsonl") }
            .map { summarize(it).second }
            .sortedByDescending { it.lastModified }
    }

    fun recent(limit: Int = 50): List<RecentChat> {
        if (!fs.exists(root)) return emptyList()
        return fs.list(root)
            .filter { fs.metadataOrNull(it)?.isDirectory == true }
            .flatMap { fs.list(it) }
            .filter { it.name.endsWith(".jsonl") }
            .sortedByDescending { modified(it) }
            .take(limit)
            .map { path ->
                val (header, info) = summarize(path)
                RecentChat(header.characterName.ifBlank { path.parent!!.name }, info)
            }
    }

    fun load(characterName: String, fileName: String): Chat? {
        val path = folder(characterName) / fileName
        return try {
            val lines = readLines(path)
            if (lines.isEmpty()) return null
            val header = parseHeader(lines[0])
            val fileTime = Instant.fromEpochMilliseconds(modified(path))
            Chat(
                fileName = fileName,
                characterName = characterName,
                createDate = parseDate(header.createDate) ?: fileTime,
                messages = lines.drop(1).mapNotNull { parseMessage(it, fileTime) },
            )
        } catch (e: Exception) {
            DebugLogger.logError("ChatStore", "Could not open $fileName", e)
            null
        }
    }

    fun save(chat: Chat, userName: String) {
        val header = ChatHeader(userName, chat.characterName, formatDate(chat.createDate))
        val lines = listOf(json.encodeToString(ChatHeader.serializer(), header)) + chat.messages.map { m ->
            json.encodeToString(
                ChatLine.serializer(),
                ChatLine(
                    name = when {
                        m.isUser -> userName
                        m.isNarrator -> "narrator"
                        else -> chat.characterName
                    },
                    isUser = m.isUser,
                    isSystem = m.isNarrator,
                    sendDate = formatDate(m.timestamp),
                    mes = m.content,
                    extra = extras(m),
                    swipes = m.swipes.ifEmpty { null },
                    swipeId = m.swipeIndex.takeIf { m.swipes.isNotEmpty() },
                )
            )
        }
        fs.writeAtomically(folder(chat.characterName) / chat.fileName, lines.joinToString("\n"))
    }

    fun delete(characterName: String, fileName: String) =
        fs.delete(folder(characterName) / fileName, mustExist = false)

    fun deleteAll(characterName: String) =
        fs.deleteRecursively(folder(characterName), mustExist = false)

    /** Keeps chats attached to a character whose name was edited. */
    fun renameCharacter(oldName: String, newName: String) {
        val from = folder(oldName)
        val to = folder(newName)
        if (from == to || !fs.exists(from)) return
        fs.createDirectories(to)
        for (file in fs.list(from)) {
            var target = to / file.name
            var n = 2
            while (fs.exists(target)) target = to / "${file.name.removeSuffix(".jsonl")} ($n).jsonl".also { n++ }
            fs.atomicMove(file, target)
        }
        fs.delete(from, mustExist = false)
    }

    fun newFileName(characterName: String): String {
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        fun p(n: Int) = n.toString().padStart(2, '0')
        val base = "${safeFileName(characterName)} - ${now.date} @${p(now.hour)}h${p(now.minute)}m${p(now.second)}s"
        var name = "$base.jsonl"
        var n = 2
        while (fs.exists(folder(characterName) / name)) name = "$base ($n).jsonl".also { n++ }
        return name
    }

    // ── Reading ──────────────────────────────────────────────────────────────

    private fun readLines(path: Path): List<String> =
        fs.read(path) { readUtf8() }.split('\n').filter { it.isNotBlank() }

    private fun modified(path: Path): Long = fs.metadataOrNull(path)?.lastModifiedAtMillis ?: 0L

    private fun summarize(path: Path): Pair<ChatHeader, ChatInfo> {
        val lines = try { readLines(path) } catch (_: Exception) { emptyList() }
        val last = lines.drop(1).lastOrNull()?.let { parseMessage(it, Clock.System.now()) }?.content
        return (lines.firstOrNull()?.let { parseHeader(it) } ?: ChatHeader()) to ChatInfo(
            fileName = path.name,
            lastMessage = last?.trim()?.ifBlank { null },
            messageCount = (lines.size - 1).coerceAtLeast(0),
            lastModified = modified(path),
        )
    }

    private fun parseHeader(line: String): ChatHeader =
        try { json.decodeFromString(ChatHeader.serializer(), line) } catch (_: Exception) { ChatHeader() }

    private fun parseMessage(line: String, fallbackTime: Instant): ChatMessage? = try {
        val l = json.decodeFromString(ChatLine.serializer(), line)
        val swipes = l.swipes.orEmpty()
        ChatMessage(
            content = l.mes,
            isUser = l.isUser,
            isNarrator = l.isSystem,
            timestamp = parseDate(l.sendDate) ?: fallbackTime,
            rawContent = l.extra["raw_content"].text(),
            imagePath = l.extra["image_path"].text(),
            reasoning = l.extra["reasoning"].text(),
            swipes = swipes,
            swipeIndex = (l.swipeId ?: 0).coerceIn(0, (swipes.size - 1).coerceAtLeast(0)),
        )
    } catch (_: Exception) { null }

    private fun extras(m: ChatMessage) = JsonObject(buildMap {
        m.rawContent?.let { put("raw_content", JsonPrimitive(it)) }
        m.imagePath?.let { put("image_path", JsonPrimitive(it)) }
        m.reasoning?.let { put("reasoning", JsonPrimitive(it)) }
    })

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

    private fun formatDate(instant: Instant): String {
        val t = instant.toLocalDateTime(TimeZone.currentSystemDefault())
        fun p(n: Int) = n.toString().padStart(2, '0')
        return "${t.date} ${p(t.hour)}:${p(t.minute)}:${p(t.second)}"
    }

    private fun parseDate(text: String): Instant? {
        if (text.isBlank()) return null
        return try {
            LocalDateTime.parse(text.replace(' ', 'T')).toInstant(TimeZone.currentSystemDefault())
        } catch (_: Exception) {
            try { Instant.parse(text) } catch (_: Exception) { null }
        }
    }
}
