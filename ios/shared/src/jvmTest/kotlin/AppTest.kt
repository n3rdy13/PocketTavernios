import com.pockettavern.app.AppContainer
import com.pockettavern.app.ChatState
import com.pockettavern.app.DesktopPlatform
import com.pockettavern.app.data.Connection
import com.pockettavern.app.util.PngCharacterCard
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AppTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool(); start() }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var body = ""
    private var auth: String? = null

    private fun newApp(root: File = Files.createTempDirectory("pt").toFile()): Pair<AppContainer, DesktopPlatform> {
        val p = DesktopPlatform(root.toOkioPath())
        return AppContainer(p, CoroutineScope(SupervisorJob() + main)) to p
    }

    @AfterTest fun stop() { server.stop(0); main.close() }

    private fun on(path: String, handler: (HttpExchange) -> Unit) = server.createContext(path) { x ->
        body = x.requestBody.readBytes().decodeToString()
        auth = x.requestHeaders.getFirst("Authorization")
        try { handler(x) } catch (_: java.io.IOException) { }
        x.close()
    }

    private fun HttpExchange.stream(lines: List<String>, delay: Long = 0, end: String = "\n\n") {
        sendResponseHeaders(200, 0)
        for (l in lines) { responseBody.write((l + end).toByteArray()); responseBody.flush(); Thread.sleep(delay) }
    }
    private fun delta(t: String) = "data: {\"choices\":[{\"delta\":{\"content\":${kotlinx.serialization.json.JsonPrimitive(t)}}}]}"
    private fun HttpExchange.reply(code: Int, text: String) { val b = text.toByteArray(); sendResponseHeaders(code, b.size.toLong()); responseBody.write(b) }

    private val card = """{"data":{"name":"Mira","description":"A lighthouse keeper","first_mes":"Hello {{user}}","alternate_greetings":["Welcome"],
        "character_book":{"entries":[{"keys":["harbor"],"content":"HAUNTED"}]},"creator":"someone","extensions":{"x":1}}}"""

    private fun use(app: AppContainer, provider: String, model: String = "m") = app.settings.update {
        it.copy(providerId = provider, connections = mapOf(provider to Connection(base, model)), personaName = "James", showThoughts = true)
    }

    private suspend fun AppContainer.wait(test: (ChatState) -> Boolean) = withTimeout(8000) { chat.state.first(test) }
    private suspend fun AppContainer.idle(n: Int) = wait { !it.generating && !it.loading && it.messages.size == n }
    private suspend fun AppContainer.start(): String {
        val file = characters.import(card.toByteArray())
        withContext(main) { chat.open(file) }
        idle(1)
        return file
    }

    @Test fun wholeConversation() = runBlocking<Unit> {
        var n = 0
        on("/v1/chat/completions") { x ->
            n++
            x.stream(when (n) {
                1 -> listOf(": keepalive", delta("<th"), delta("ink>plan</thi"), delta("nk>\n\nOne"), delta(" two.\nJames: no"), "data: [DONE]")
                2 -> listOf(delta("Second {{user}}"))
                else -> listOf(delta("and more"))
            })
        }
        val (app, _) = newApp()
        use(app, "custom")
        app.settings.saveApiKey("custom", " sk-test ")
        val file = app.start()
        var s = app.chat.state.value
        assertEquals(listOf("Hello James", "Welcome"), s.messages[0].swipes)
        withContext(main) { app.chat.swipe(s.messages[0].id, 1) }
        assertEquals("Welcome", app.chat.state.value.messages[0].content)

        withContext(main) { assertTrue(app.chat.send(" To the harbor, {{char}} ")) }
        s = app.idle(3)
        assertEquals("One two.", s.messages[2].content)
        assertEquals("plan", s.messages[2].reasoning)
        assertEquals("Bearer sk-test", auth)
        assertContains(body, "HAUNTED"); assertContains(body, "To the harbor, Mira"); assertContains(body, "lighthouse"); assertContains(body, "\"max_tokens\":800")
        assertEquals(1, Regex("To the harbor").findAll(body).count(), "message must be sent once")

        withContext(main) { app.chat.regenerate() }
        s = app.wait { !it.generating && it.messages.last().swipes.size == 2 }
        assertEquals("Second James", s.messages[2].content)
        withContext(main) { app.chat.swipe(s.messages[2].id, -1) }
        assertEquals("One two.", app.chat.state.value.messages[2].content)

        withContext(main) { app.chat.continueReply() }
        s = app.wait { !it.generating && it.messages.last().content.endsWith("more") }
        assertEquals("One two.\n\nand more", s.messages[2].content)
        app.wait { it.chats.singleOrNull()?.messageCount == 3 && it.chats[0].lastMessage!!.endsWith("more") }

        // Reopening reads everything back from disk
        withContext(main) { app.chat.close(); app.chat.open(file) }
        s = app.idle(3)
        assertEquals("One two.\n\nand more", s.messages[2].content)
        assertEquals(2, s.messages[2].swipes.size)
        assertEquals(1, app.chats.recent().size)
    }

    @Test fun stoppingKeepsThePartialReply() = runBlocking<Unit> {
        on("/v1/chat/completions") { it.stream(List(200) { i -> delta("w$i ") }, delay = 20) }
        val (app, _) = newApp(); use(app, "custom"); app.start()
        withContext(main) { app.chat.send("hi") }
        app.wait { it.streamingText.contains("w3") }
        withContext(main) { app.chat.stop() }
        val s = app.idle(3)
        assertTrue(s.messages[2].content.startsWith("w0 w1"))
        // Stopping a regenerate before anything arrives leaves the old reply in place
        withContext(main) { app.chat.regenerate(); app.chat.stop() }
        assertEquals(s.messages[2].content, app.chat.state.value.messages[2].content)
    }

    @Test fun failuresAreExplainedAndRecoverable() = runBlocking<Unit> {
        var mode = 0
        on("/v1/chat/completions") { x ->
            when (mode) {
                0 -> x.reply(401, """{"error":{"message":"bad key"}}""")
                1 -> x.stream(listOf(delta("Half a"), "data: {\"error\":{\"message\":\"overloaded\"}}"))
                2 -> x.stream(listOf("data: {broken", "data: [DONE]"))
                else -> x.stream(listOf(delta("fine")))
            }
        }
        val (app, _) = newApp(); use(app, "custom"); app.start()
        withContext(main) { app.chat.send("hi") }
        var s = app.wait { it.error != null }
        assertContains(s.error!!, "bad key"); assertContains(s.error!!, "API key")
        assertEquals(2, s.messages.size); assertFalse(s.generating)

        mode = 2
        withContext(main) { app.chat.regenerate() }
        assertContains(app.wait { it.error != null && !it.generating }.error!!, "empty")
        mode = 1
        withContext(main) { app.chat.regenerate() }
        s = app.wait { it.error != null && !it.generating && it.messages.size == 3 }
        assertEquals("Half a", s.messages[2].content)
        mode = 3
        withContext(main) { app.chat.regenerate() }
        assertEquals("fine", app.wait { !it.generating && it.messages.last().content == "fine" }.messages[2].content)

        app.settings.update { it.copy(connections = mapOf("custom" to Connection("http://127.0.0.1:1", "m"))) }
        withContext(main) { app.chat.regenerate() }
        assertContains(app.wait { it.error != null && !it.generating }.error!!, "same network")
        assertEquals("fine", app.chat.state.value.messages[2].content)
        app.settings.update { it.copy(providerId = "openrouter") }
        withContext(main) { assertFalse(app.chat.send("x")) }
        assertContains(app.chat.state.value.error!!, "API key")
    }

    @Test fun homeServers() = runBlocking<Unit> {
        on("/api/extra/generate/stream") { it.stream(listOf("event: message\ndata: {\"token\":\"ko\"}", "event: message\ndata: {\"token\":\"bold\"}")) }
        on("/api/generate") { it.stream(listOf("""{"response":"ol"}""", """{"response":"lama"}""", """{"response":"","done":true}"""), end = "\n") }
        on("/completion") { it.stream(listOf("data: {\"content\":\"lla\"}", "data: {\"content\":\"ma\",\"stop\":true}")) }
        on("/v1/completions") { it.stream(listOf("data: {\"choices\":[{\"text\":\"ooba\"}]}", "data: [DONE]")) }
        val (app, _) = newApp(); app.start()
        var n = 1
        for ((provider, expected) in listOf("koboldcpp" to "kobold", "ollama" to "ollama", "llamacpp" to "llama", "ooba" to "ooba")) {
            use(app, provider)
            app.settings.update { it.copy(instructTemplate = "ChatML", noSpeakForUser = false) }
            withContext(main) { assertTrue(app.chat.send("hi")) }
            n += 2
            assertEquals(expected, app.idle(n).messages.last().content, provider)
            assertContains(body, "<|im_start|>user\\nhi<|im_end|>\\n<|im_start|>assistant\\n", message = provider)
        }
    }

    @Test fun listsModels() = runBlocking<Unit> {
        on("/v1/models") { it.reply(200, """{"data":[{"id":"b","context_length":8000},{"id":"A"}]}""") }
        on("/api/tags") { it.reply(200, """{"models":[{"name":"q","size":1}]}""") }
        val (app, _) = newApp()
        use(app, "custom")
        app.settings.update { it.withConnection { c -> c.copy(url = "$base/v1/") } }
        assertEquals(listOf("A", "b"), app.llm.models(app.settings.state.value.apiConfiguration("")).map { it.id })
        use(app, "ollama")
        assertEquals(listOf("q"), app.llm.models(app.settings.state.value.apiConfiguration("")).map { it.id })
    }

    @Test fun editingKeepsCardDataAndMovesChats() = runBlocking<Unit> {
        val (app, _) = newApp()
        val file = app.start()
        app.wait { it.chats.isNotEmpty() }
        val c = app.characters.get(file)!!
        withContext(main) { app.saveCharacter(file, c.copy(name = "Mirabel"), null) }
        val data = PngCharacterCard.read(app.characters.avatarBytes(file)!!)!!.data
        assertEquals("Mirabel", data.name); assertEquals("someone", data.creator); assertEquals(1, data.characterBook!!.entries.size); assertContains(data.extensions, "x")
        assertEquals(1, app.chats.list("Mirabel").size); assertEquals(0, app.chats.list("Mira").size)
        withContext(main) { app.deleteCharacter(app.characters.get(file)!!) }
        assertEquals(0, app.chats.recent().size)
        assertFails { app.characters.import("nope".toByteArray()) }
    }

    @Test fun backupRoundTrip() = runBlocking<Unit> {
        val (app, p) = newApp()
        app.start(); app.wait { it.chats.isNotEmpty() }
        app.settings.saveApiKey("custom", "SECRETKEY")
        app.settings.update { it.copy(personaName = "Jim") }
        val zip = app.backup.export()
        ZipFile(zip.toFile()).use { z ->   // a standard unzipper accepts it, checksums included
            for (e in z.entries()) assertFalse("SECRETKEY" in z.getInputStream(e).readBytes().decodeToString())
            assertNotNull(z.getEntry("characters/Mira.png"))
        }
        val (other, _) = newApp()
        assertEquals(1 to 1, withContext(main) { other.restore(zip) })
        assertEquals("Jim", other.settings.state.value.personaName)
        assertEquals("Mira", other.characters.characters.value!!.single().name)
        assertEquals(1, other.chats.list("Mira").single().messageCount)
        assertFails { withContext(main) { other.restore(p.dataDir / "settings.json") } }
        Unit
    }

    @Test fun androidBackupRestoresAndCannotEscape() = runBlocking<Unit> {
        val png = PngCharacterCard.embed(com.pockettavern.app.defaultAvatarPng(), PngCharacterCard.parseJson(card)!!)
        val root = Files.createTempDirectory("pt").toFile()
        val zip = File(root, "android.zip")
        ZipOutputStream(zip.outputStream()).use { z ->   // compressed, as Android writes it
            fun add(n: String, b: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
            add("characters/Mira.png", png)
            add("chats/Mira/Mira - 2026-01-02 @03h04m05s.jsonl", ("""{"user_name":"User","character_name":"Mira","create_date":"2026-01-02 03:04:05"}""" + "\n" +
                """{"name":"Mira","is_user":false,"is_system":false,"send_date":"2026-01-02 03:04:05","mes":"Old hello","extra":{"reasoning":"r"}}""").toByteArray())
            add("extensions/evil/index.js", "x".toByteArray())
            add("characters/../../escaped.png", png)
        }
        val (app, p) = newApp(File(root, "app"))
        assertEquals(1, withContext(main) { app.restore(zip.path.toPath()) }.second)
        assertEquals("Old hello", app.chats.load("Mira", app.chats.list("Mira").single().fileName)!!.messages.single().content)
        assertFalse(File(root, "escaped.png").exists() || File(root, "app/escaped.png").exists())
        assertFalse(p.files.exists(p.dataDir / "extensions"))
    }
}
