import com.pockettavern.app.decodeImage
import com.pockettavern.app.defaultAvatarPng
import com.pockettavern.app.domain.model.Character
import com.pockettavern.app.domain.model.ChatContext
import com.pockettavern.app.domain.model.ChatMessage
import com.pockettavern.app.domain.model.UserPersona
import com.pockettavern.app.domain.model.WorldInfoEntry
import com.pockettavern.app.domain.prompt.PromptBuilder
import com.pockettavern.app.ui.plainMessage
import com.pockettavern.app.util.Crc32
import com.pockettavern.app.util.PngCharacterCard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs on both the desktop JVM and the iPhone simulator. */
class CardTest {
    private val v3 = """{"spec":"chara_card_v3","spec_version":"3.0","data":{"name":"Mira 🦊","description":null,"tags":null,
        "first_mes":"Hello {{user}}","alternate_greetings":["Hi"],"extensions":{"depth_prompt":{"prompt":"p","depth":2}},
        "character_book":{"entries":{"1":{"id":1,"keys":["harbor"],"content":"The harbor is haunted.","position":1}}}}}"""

    @Test fun crcMatchesStandard() = assertEquals(0xCBF43926.toInt(), Crc32.of("123456789".encodeToByteArray()))

    @Test fun readsCardsWithNullsAndObjectLorebooks() {
        val data = assertNotNull(PngCharacterCard.parseJson(v3)).data
        assertEquals("Mira 🦊", data.name)
        assertEquals("", data.description)
        assertEquals("after_char", data.characterBook!!.entries.single().position)
    }

    @Test fun readsV1AndSurvivesBrokenLorebook() {
        assertEquals("Old", PngCharacterCard.parseJson("""{"name":"Old","description":"d"}""")?.data?.name)
        assertEquals("Odd", PngCharacterCard.parseJson("""{"data":{"name":"Odd","character_book":{"entries":[{"id":"abc"}]}}}""")?.data?.name)
        assertNull(PngCharacterCard.parseJson("""{"hello":1}"""))
        assertNull(PngCharacterCard.parseJson("not json"))
    }

    @Test fun embeddingReplacesOldDataAndKeepsThePicture() {
        val png = defaultAvatarPng()
        assertNull(PngCharacterCard.read(png))
        val card = PngCharacterCard.parseJson(v3)!!
        val once = PngCharacterCard.embed(png, card)
        val twice = PngCharacterCard.embed(once, card.copy(data = card.data.copy(name = "New")))
        assertEquals("New", PngCharacterCard.read(twice)?.data?.name)
        assertTrue(twice.size <= once.size, "old data must be removed")
        assertEquals(256, decodeImage(twice, 256)?.width)
    }

    @Test fun truncatedAndForeignFilesAreRejectedQuietly() {
        val png = PngCharacterCard.embed(defaultAvatarPng(), PngCharacterCard.parseJson(v3)!!)
        for (n in listOf(0, 5, 9, 40, 60, 200)) assertNull(PngCharacterCard.read(png.copyOf(n)))
        assertNull(decodeImage(byteArrayOf(1, 2, 3), 100))
    }

    private fun build(history: List<ChatMessage>, message: String, budget: Int? = null, lore: List<WorldInfoEntry> = emptyList()) =
        PromptBuilder(
            Character(name = "Mira", avatar = null, description = "{{char}} knows {{user}}. {{// hidden\nnote }}"),
            ChatContext(userPersona = UserPersona("James", "A field tech"), worldInfoEntries = lore, systemPromptPreset = "Be {{char}}."),
            "James",
        ).buildChatCompletionMessages(history, message, tokenBudget = budget)

    @Test fun promptFillsNamesAndTriggersLore() {
        val lore = listOf(WorldInfoEntry("1", listOf("harbor"), emptyList(), "HAUNTED"), WorldInfoEntry("2", listOf("castle"), emptyList(), "CASTLE"))
        val all = build(listOf(ChatMessage(content = "Hi", isUser = false)), "Go to the harbor {{isodate}}", lore = lore)
        val text = all.joinToString("\n") { it.content }
        assertTrue("Mira knows James." in text && "hidden" !in text && "A field tech" in text, text)
        assertTrue("HAUNTED" in text && "CASTLE" !in text, text)
        assertTrue(Regex("harbor \\d{4}-\\d\\d-\\d\\d").containsMatchIn(all.last().content))
        assertEquals("user", all.last().role)
    }

    @Test fun oldMessagesAreDroppedToFitMemory() {
        val history = List(200) { ChatMessage(content = "message $it " + "x".repeat(300), isUser = it % 2 == 0) }
        val text = build(history, "now", 2000).joinToString { it.content }
        assertTrue("message 199" in text && "message 10 " !in text)
    }

    @Test fun plainTextDropsFormattingMarks() =
        assertEquals("She smiles. \"Hi\" bold", plainMessage("*She smiles.* \"H**i**\" **bold**"))
}
