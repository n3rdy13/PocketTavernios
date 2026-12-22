package com.pockettavern.app.util

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Buffer
import okio.BufferedSource
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8

/**
 * Character Card V2 format for PNG embedding
 * Full spec: https://github.com/malfoyslastname/character-card-spec-v2
 */
@Serializable
data class CharacterCardV2(
    val spec: String = "chara_card_v2",
    @SerialName("spec_version")
    val specVersion: String = "2.0",
    val data: CharacterCardData
)

@Serializable
data class CharacterCardData(
    // Basic fields
    val name: String,
    val description: String = "",
    val personality: String = "",
    val scenario: String = "",
    @SerialName("first_mes")
    val firstMes: String = "",
    @SerialName("mes_example")
    val mesExample: String = "",

    // V2 extended fields
    @SerialName("creator_notes")
    val creatorNotes: String = "",
    @SerialName("system_prompt")
    val systemPrompt: String = "",
    @SerialName("post_history_instructions")
    val postHistoryInstructions: String = "",
    @SerialName("alternate_greetings")
    val alternateGreetings: List<String> = emptyList(),
    @SerialName("character_version")
    val characterVersion: String = "",
    val tags: List<String> = emptyList(),
    val creator: String = "",

    // Embedded character book (lorebook)
    @SerialName("character_book")
    val characterBook: CharacterBook? = null,

    // Extensions for custom data
    val extensions: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()
)

/**
 * Embedded lorebook/world info in character card
 */
/**
 * character_book.entries appears in the wild BOTH as the spec's array and as an
 * ST-style object keyed by uid (some card generators emit the latter). Accept both;
 * always serialize back out as the spec array.
 */
object BookEntriesSerializer : KSerializer<List<CharacterBookEntry>> {
    private val listSerializer = ListSerializer(CharacterBookEntry.serializer())
    override val descriptor = listSerializer.descriptor
    override fun serialize(encoder: Encoder, value: List<CharacterBookEntry>) =
        listSerializer.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): List<CharacterBookEntry> {
        val input = decoder as? JsonDecoder ?: return listSerializer.deserialize(decoder)
        return when (val el = input.decodeJsonElement()) {
            is JsonArray -> el.map { input.json.decodeFromJsonElement(CharacterBookEntry.serializer(), it) }
            is JsonObject -> el.entries
                .sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }
                .map { input.json.decodeFromJsonElement(CharacterBookEntry.serializer(), it.value) }
            else -> emptyList()
        }
    }
}

/**
 * Entry position appears both as the spec's string ("before_char"/"after_char") and
 * as an ST world-info int (0/1). Accept both; serialize as the spec string.
 */
object BookPositionSerializer : KSerializer<String> {
    override val descriptor = String.serializer().descriptor
    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
    override fun deserialize(decoder: Decoder): String {
        val input = decoder as? JsonDecoder ?: return decoder.decodeString()
        val prim = input.decodeJsonElement().jsonPrimitive
        prim.intOrNull?.let { return if (it == 1) "after_char" else "before_char" }
        return prim.content
    }
}

@Serializable
data class CharacterBook(
    val name: String = "",
    val description: String = "",
    @Serializable(with = BookEntriesSerializer::class)
    val entries: List<CharacterBookEntry> = emptyList(),

    // Scan settings
    @SerialName("scan_depth")
    val scanDepth: Int? = null,
    @SerialName("token_budget")
    val tokenBudget: Int? = null,
    @SerialName("recursive_scanning")
    val recursiveScanning: Boolean = false,

    val extensions: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()
)

/**
 * Individual lorebook entry
 */
@Serializable
data class CharacterBookEntry(
    val id: Int? = null,
    val keys: List<String> = emptyList(),
    @SerialName("secondary_keys")
    val secondaryKeys: List<String> = emptyList(),
    val content: String = "",
    val comment: String = "",
    val name: String = "",

    // Entry settings
    val enabled: Boolean = true,
    val constant: Boolean = false,
    val selective: Boolean = false,
    @SerialName("insertion_order")
    val insertionOrder: Int = 100,
    val priority: Int? = null,
    @Serializable(with = BookPositionSerializer::class)
    val position: String = "before_char",  // before_char, after_char (int 0/1 also accepted)

    // Match settings
    @SerialName("case_sensitive")
    val caseSensitive: Boolean = false,

    val extensions: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()
)

/**
 * Reads and writes the character data stored inside a card's PNG text chunks
 * ("chara" for V1/V2, "ccv3" for V3).
 */
object PngCharacterCard {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true  // cards in the wild use null for empty fields
    }

    private val PNG_SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    fun isPng(bytes: ByteArray): Boolean =
        bytes.size > 8 && PNG_SIGNATURE.indices.all { bytes[it] == PNG_SIGNATURE[it] }

    /** Reads only the text chunks and skips the picture data, so listing many cards stays fast. */
    fun read(source: BufferedSource): CharacterCardV2? {
        if (!source.request(8) || !source.readByteArray(8).contentEquals(PNG_SIGNATURE)) return null
        var v3: String? = null
        while (source.request(8)) {
            val length = source.readInt().toLong() and 0xffffffffL
            val type = source.readUtf8(4)
            if (type == "IEND") break
            if (!source.request(1)) break
            if (type == "tEXt" && length < MAX_TEXT_CHUNK) {
                if (!source.request(length + 4)) break
                val chunk = source.readByteString(length)
                source.skip(4)
                val nul = chunk.indexOf(byteArrayOf(0))
                if (nul <= 0) continue
                val payload = chunk.substring(nul + 1).utf8()
                when (chunk.substring(0, nul).utf8().lowercase()) {
                    "chara" -> parseEncoded(payload)?.let { return it }
                    "ccv3" -> v3 = payload
                }
            } else {
                try { source.skip(length + 4) } catch (_: okio.EOFException) { break }
            }
        }
        return v3?.let { parseEncoded(it) }
    }

    fun read(pngBytes: ByteArray): CharacterCardV2? = read(Buffer().write(pngBytes))

    private fun parseEncoded(base64: String): CharacterCardV2? =
        base64.trim().decodeBase64()?.utf8()?.let { parseJson(it) }

    /** Accepts V2/V3 (fields under "data") and V1 (fields at the top level). */
    fun parseJson(text: String): CharacterCardV2? {
        val root = try { json.parseToJsonElement(text).jsonObject } catch (_: Exception) { return null }
        val data = root["data"] as? JsonObject ?: root
        if ("name" !in data) return null
        val parsed = decode(data) ?: decode(JsonObject(data - "character_book"))?.also {
            DebugLogger.log("Card '${it.name}': its lorebook could not be read and was skipped")
        }
        return parsed?.let { CharacterCardV2(data = it) }
    }

    private fun decode(data: JsonObject): CharacterCardData? = try {
        json.decodeFromJsonElement(CharacterCardData.serializer(), data)
    } catch (e: Exception) {
        DebugLogger.logError("PngCharacterCard", "Could not read card", e)
        null
    }

    /** Returns the PNG with [cardData] embedded, replacing any character data already in it. */
    fun embed(pngBytes: ByteArray, cardData: CharacterCardV2): ByteArray {
        require(isPng(pngBytes)) { "Not a PNG image" }
        val payload = json.encodeToString(CharacterCardV2.serializer(), cardData).encodeUtf8().base64()
        val textChunk = Buffer().writeUtf8("chara").writeByte(0).writeUtf8(payload).readByteArray()

        val source = Buffer().write(pngBytes)
        val out = Buffer().write(source.readByteArray(8))
        while (source.size >= 12) {
            val length = source.readInt().toLong() and 0xffffffffL
            val type = source.readByteArray(4)
            if (length + 4 > source.size) break
            val body = source.readByteArray(length)
            val crc = source.readInt()
            val name = type.decodeToString()
            if (name == "tEXt" && (body.startsWithKeyword("chara") || body.startsWithKeyword("ccv3"))) continue
            out.writeInt(length.toInt()).write(type).write(body).writeInt(crc)
            if (name == "IHDR") writeChunk(out, "tEXt", textChunk)
        }
        return out.readByteArray()
    }

    private fun ByteArray.startsWithKeyword(keyword: String): Boolean =
        size > keyword.length && this[keyword.length] == 0.toByte() &&
            keyword.indices.all { this[it].toInt().toChar().lowercaseChar() == keyword[it] }

    private fun writeChunk(out: Buffer, type: String, data: ByteArray) {
        val typeBytes = type.encodeToByteArray()
        out.writeInt(data.size).write(typeBytes).write(data).writeInt(Crc32.of(typeBytes, data))
    }

    private const val MAX_TEXT_CHUNK = 32L * 1024 * 1024
}

object Crc32 {
    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    fun of(vararg parts: ByteArray): Int {
        var c = -1
        for (part in parts) for (b in part) c = table[(c xor b.toInt()) and 0xff] xor (c ushr 8)
        return c.inv()
    }
}
