import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.pockettavern.app.AppContainer
import com.pockettavern.app.DesktopPlatform
import com.pockettavern.app.domain.model.Chat
import com.pockettavern.app.domain.model.ChatMessage
import com.pockettavern.app.data.Connection
import com.pockettavern.app.ui.App
import com.pockettavern.app.ui.Route
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** Draws every page at iPhone size into build/screens, so layout can be checked without a Mac. */
class ScreenPreviews {
    @Test fun render() = runBlocking<Unit> {
        val out = File("build/screens").apply { mkdirs() }
        fun app() = AppContainer(DesktopPlatform(Files.createTempDirectory("pt").toOkioPath()), CoroutineScope(SupervisorJob() + Dispatchers.Default))

        suspend fun shot(name: String, app: AppContainer, route: String) = withContext(Dispatchers.Main) {
            val scene = ImageComposeScene(393 * 2, 852 * 2, Density(2f)) { App(app, start = route) }
            var image = scene.render(0)
            for (i in 1..40) { kotlinx.coroutines.delay(15); image = scene.render(i * 16_000_000L * 4) }
            File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            scene.close()
        }

        val empty = app()
        empty.characters.refresh()
        shot("0-empty", empty, Route.MAIN)

        val app = app()
        for ((n, d) in listOf("Captain Orla Venn" to "Runs the last airship on the northern route and hates paperwork.", "Mira" to "A lighthouse keeper who hears the tide talk.", "Tobias, the Very Long-Winded Archivist of Ember Hall" to "He has a story for everything."))
            app.characters.import("""{"data":{"name":"$n","description":"$d","first_mes":"*She looks up from the lamp.* \"You're late, {{user}}.\"","alternate_greetings":["Hi"],"character_book":{"entries":[{"keys":["a"],"content":"b"}]}}}""".toByteArray())
        app.settings.update { it.copy(connections = mapOf("openrouter" to Connection("", "vendor/some-model-large")), personaName = "James") }
        app.chats.save(
            Chat("Mira - a.jsonl", "Mira", listOf(
                ChatMessage(content = "*She looks up from the lamp, one hand still on the brass.* \"You're late, James. The tide has been **asking** about you.\"", isUser = false),
                ChatMessage(content = "\"What did you tell it?\"", isUser = true),
                ChatMessage(content = "*A slow smile.* \"That you were lost.\" *She sets a second cup on the table and nods at the empty chair.*\n\n\"Sit. Drink. Then tell me why there's sand in your coat when the beach has been under water for three days.\"", isUser = false, reasoning = "Stay mysterious.", swipes = listOf("a", "b"), swipeIndex = 1),
            )), "James",
        )
        shot("1-characters", app, Route.MAIN)
        withContext(Dispatchers.Default) { app.chat.open("Mira.png") }
        app.chat.state.first { it.messages.size == 3 }
        shot("2-chat", app, Route.CHAT)
        shot("3-connection", app, Route.CONNECTION)
        shot("4-generation", app, Route.GENERATION)
        shot("5-edit", app, Route.EDIT)
        shot("6-speech", app, Route.SPEECH)
        shot("7-backup", app, Route.BACKUP)
        app.settings.update { it.copy(providerId = "koboldcpp") }
        shot("8-kobold", app, Route.CONNECTION)
    }
}
