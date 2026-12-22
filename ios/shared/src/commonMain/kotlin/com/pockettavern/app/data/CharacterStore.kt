package com.pockettavern.app.data

import com.pockettavern.app.Platform
import com.pockettavern.app.defaultAvatarPng
import com.pockettavern.app.domain.model.Character
import com.pockettavern.app.domain.model.WorldInfoEntry
import com.pockettavern.app.domain.model.WorldInfoSettings
import com.pockettavern.app.toPng
import com.pockettavern.app.util.CharacterBook
import com.pockettavern.app.util.CharacterCardData
import com.pockettavern.app.util.CharacterCardV2
import com.pockettavern.app.util.DebugLogger
import com.pockettavern.app.util.PngCharacterCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okio.Path

/** Characters are stored as ordinary PNG cards, in the same layout the Android app uses. */
class CharacterStore(private val platform: Platform) {
    private val fs = platform.files
    private val dir = platform.dataDir / "characters"

    private val _characters = MutableStateFlow<List<Character>?>(null)
    /** Null until the first load finishes. */
    val characters: StateFlow<List<Character>?> = _characters

    suspend fun refresh() = withContext(Dispatchers.IO) {
        fs.createDirectories(dir)
        _characters.value = fs.list(dir)
            .filter { it.name.endsWith(".png", ignoreCase = true) }
            .mapNotNull { path -> readCard(path)?.let { toCharacter(it.data, path.name) } }
            .sortedBy { it.name.lowercase() }
    }

    fun get(fileName: String): Character? = readCard(dir / fileName)?.let { toCharacter(it.data, fileName) }

    fun path(fileName: String): Path = dir / fileName

    fun avatarBytes(fileName: String): ByteArray? = try {
        fs.read(dir / fileName) { readByteArray() }
    } catch (_: Exception) { null }

    /** Lorebook built into the card, converted to the form PromptBuilder uses. */
    fun lorebook(fileName: String): Pair<List<WorldInfoEntry>, WorldInfoSettings> {
        val book: CharacterBook = readCard(dir / fileName)?.data?.characterBook
            ?: return emptyList<WorldInfoEntry>() to WorldInfoSettings()
        val entries = book.entries.mapIndexed { i, e ->
            WorldInfoEntry(
                uid = (e.id ?: i).toString(),
                key = e.keys,
                keysecondary = e.secondaryKeys,
                content = e.content,
                comment = e.comment.ifBlank { e.name },
                constant = e.constant,
                selective = e.selective,
                order = e.insertionOrder,
                position = if (e.position == "after_char") 1 else 0,
                enabled = e.enabled,
                caseSensitive = e.caseSensitive,
            )
        }
        val settings = WorldInfoSettings(
            depth = book.scanDepth ?: WorldInfoSettings().depth,
            budgetCap = book.tokenBudget ?: 0,
            recursive = book.recursiveScanning,
        )
        return entries to settings
    }

    /** Imports a PNG or JSON character card. Throws with a readable message if it isn't one. */
    suspend fun import(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val png: ByteArray
        val card: CharacterCardV2
        if (PngCharacterCard.isPng(bytes)) {
            card = PngCharacterCard.read(bytes)
                ?: throw Exception("This picture has no character data in it. If you saved it from Photos, download the original file instead.")
            png = bytes
        } else {
            card = PngCharacterCard.parseJson(bytes.decodeToString().removePrefix("\uFEFF"))
                ?: throw Exception("Not a character card. Use a PNG or JSON card.")
            png = PngCharacterCard.embed(defaultAvatarPng(), card)
        }
        val fileName = uniqueName(card.data.name.ifBlank { "Imported character" })
        fs.writeAtomically(dir / fileName, png)
        refresh()
        fileName
    }

    /**
     * Saves edits, or creates a new character when [fileName] is null.
     * Card fields the app doesn't edit (lorebook, creator, extensions) are kept.
     */
    suspend fun save(fileName: String?, edited: Character, newAvatar: ByteArray?): String = withContext(Dispatchers.IO) {
        val target = fileName ?: uniqueName(edited.name)
        val currentPng = fileName?.let { avatarBytes(it) }
        val old = currentPng?.let { PngCharacterCard.read(it) }?.data ?: CharacterCardData(name = edited.name)
        val basePng = newAvatar?.let { toPng(it, 1024) ?: throw Exception("That picture could not be read.") }
            ?: currentPng ?: defaultAvatarPng()
        val data = old.copy(
            name = edited.name,
            description = edited.description,
            personality = edited.personality,
            scenario = edited.scenario,
            firstMes = edited.firstMessage,
            mesExample = edited.messageExample,
            systemPrompt = edited.systemPrompt,
            postHistoryInstructions = edited.postHistoryInstructions,
            alternateGreetings = edited.alternateGreetings,
        )
        fs.writeAtomically(dir / target, PngCharacterCard.embed(basePng, CharacterCardV2(data = data)))
        refresh()
        target
    }

    suspend fun delete(fileName: String) = withContext(Dispatchers.IO) {
        fs.delete(dir / fileName, mustExist = false)
        refresh()
    }

    private fun readCard(path: Path): CharacterCardV2? = try {
        fs.read(path) { PngCharacterCard.read(this) }
    } catch (e: Exception) {
        DebugLogger.logError("CharacterStore", "Could not read ${path.name}", e)
        null
    }

    private fun uniqueName(name: String): String {
        val base = safeFileName(name)
        if (!fs.exists(dir / "$base.png")) return "$base.png"
        var n = 2
        while (fs.exists(dir / "${base}_$n.png")) n++
        return "${base}_$n.png"
    }

    private fun toCharacter(data: CharacterCardData, fileName: String): Character {
        val note = data.extensions["depth_prompt"] as? JsonObject
        return Character(
            name = data.name.ifBlank { fileName.removeSuffix(".png") },
            avatar = fileName,
            description = data.description,
            personality = data.personality,
            scenario = data.scenario,
            firstMessage = data.firstMes,
            messageExample = data.mesExample,
            creatorNotes = data.creatorNotes,
            systemPrompt = data.systemPrompt,
            postHistoryInstructions = data.postHistoryInstructions,
            alternateGreetings = data.alternateGreetings.filter { it.isNotBlank() },
            tags = data.tags,
            hasCharacterBook = !data.characterBook?.entries.isNullOrEmpty(),
            characterBookEntryCount = data.characterBook?.entries?.size ?: 0,
            depthPrompt = note?.get("prompt").text().orEmpty(),
            depthPromptDepth = note?.get("depth").text()?.toFloatOrNull()?.toInt() ?: 4,
            depthPromptRole = note?.get("role").text()?.ifBlank { null } ?: "system",
        )
    }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
}
