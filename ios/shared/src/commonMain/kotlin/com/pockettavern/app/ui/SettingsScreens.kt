package com.pockettavern.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pockettavern.app.data.AppSettings
import com.pockettavern.app.data.InstructTemplates
import com.pockettavern.app.data.Providers
import com.pockettavern.app.data.writeAtomically
import com.pockettavern.app.domain.model.AvailableModel
import com.pockettavern.app.domain.model.ChatMessage
import com.pockettavern.app.util.DebugLogger
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
private fun <T> Picker(label: String, value: String, options: List<T>, text: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            value, {}, Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            readOnly = true, singleLine = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { DropdownMenuItem({ Text(text(it)) }, { open = false; onPick(it) }) }
        }
    }
}

@Composable
fun ConnectionScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val s by app.settings.state.collectAsState()
    val p = s.provider
    var key by remember(p.id) { mutableStateOf(app.settings.apiKey(p.id)) }
    var showKey by remember(p.id) { mutableStateOf(false) }
    var status by remember(p.id) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var busy by remember(p.id) { mutableStateOf(false) }
    var models by remember(p.id) { mutableStateOf<List<AvailableModel>?>(null) }
    var keyWarning by remember(p.id) { mutableStateOf(false) }

    fun connect() {
        busy = true
        status = null
        app.scope.launch {
            status = try {
                val found = app.llm.models(app.settings.state.value.apiConfiguration(key))
                models = found
                if (found.isEmpty()) true to "Connected, but the server didn't list any models. Type the model name yourself."
                else {
                    if (found.size == 1) app.settings.update { x -> x.withConnection { it.copy(model = found[0].id) } }
                    true to "Connected. ${found.size} model${if (found.size == 1) "" else "s"} available."
                }
            } catch (e: Exception) {
                false to e.message.orEmpty()
            }
            busy = false
        }
    }

    FormPage("AI connection", onBack) {
        Picker("Service", p.label, Providers.all, { it.label }) { choice -> app.settings.update { it.copy(providerId = choice.id) } }
        if (p.hint.isNotBlank()) Hint(p.hint)
        if (p.needsUrl) Field(
            "Server address", s.connection.url, { url -> app.settings.update { x -> x.withConnection { it.copy(url = url) } } },
            placeholder = p.urlExample, keyboard = KeyboardType.Uri,
            help = if (s.connection.url.isNotBlank() && !s.connection.url.trim().startsWith("http")) "Start with http:// or https://" else null,
            error = s.connection.url.isNotBlank() && !s.connection.url.trim().startsWith("http"),
        )
        if (p.needsKey || p.keyOptional) {
            OutlinedTextField(
                key, { key = it; keyWarning = !app.settings.saveApiKey(p.id, it) }, Modifier.fillMaxWidth(),
                label = { Text(if (p.keyOptional) "API key (optional)" else "API key") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                trailingIcon = { TextButton({ showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } },
                supportingText = {
                    Text(
                        if (keyWarning) "iPhone wouldn't store this key securely, so you'll need to enter it again after closing the app."
                        else "Stored in this iPhone's Keychain. Never included in backups."
                    )
                },
                isError = keyWarning,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ connect() }, enabled = !busy && (!p.needsUrl || s.connection.url.isNotBlank()) && (!p.needsKey || key.isNotBlank())) {
                Text(if (status?.first == true) "Refresh models" else "Connect")
            }
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        status?.let { (ok, text) -> Text(text, color = if (ok) MaterialTheme.colorScheme.secondary else PT.Red, style = MaterialTheme.typography.bodyMedium) }

        var choosing by remember { mutableStateOf(false) }
        Field(
            "Model", s.connection.model, { m -> app.settings.update { x -> x.withConnection { it.copy(model = m) } } },
            keyboard = KeyboardType.Ascii, help = if (models.isNullOrEmpty()) "Tap Connect to choose from a list." else null,
        )
        if (models.orEmpty().size > 1) OutlinedButton({ choosing = true }) { Text("Choose from ${models!!.size} models") }

        if (p.textCompletion) TemplatePicker(s)
        ToggleRow("Show the AI's thinking", "For models that reason before replying. You can open it above each reply.", s.showThoughts) { v ->
            app.settings.update { it.copy(showThoughts = v) }
        }
        if (choosing) ModelSheet(models.orEmpty(), { choosing = false }) { m ->
            app.settings.update { x -> x.withConnection { it.copy(model = m.id) } }
        }
    }
}

@Composable
private fun TemplatePicker(s: AppSettings) {
    val app = LocalApp.current
    var names by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) { names = InstructTemplates.all().keys.sorted() }
    Picker("Prompt format", s.instructTemplate.ifBlank { "None" }, listOf("") + names, { it.ifBlank { "None" } }) { name ->
        app.settings.update { it.copy(instructTemplate = name) }
    }
}

@Composable
private fun ModelSheet(models: List<AvailableModel>, onDismiss: () -> Unit, onPick: (AvailableModel) -> Unit) {
    var search by remember { mutableStateOf("") }
    ModalBottomSheet(onDismiss, containerColor = PT.Surface) {
        Column(Modifier.fillMaxWidth().heightIn(min = 480.dp)) {
            OutlinedTextField(
                search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Search models") }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
            LazyColumn(Modifier.fillMaxSize()) {
                items(models.filter { it.id.contains(search.trim(), true) }, key = { it.id }) { m ->
                    Column(Modifier.fillMaxWidth().clickable { onDismiss(); onPick(m) }.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(m.id)
                        m.contextLength?.let { Hint("Remembers up to ${it / 1000}k tokens") }
                    }
                    HorizontalDivider(color = PT.SurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: Int, range: IntRange, help: String, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(value.toString()) }
    val number = text.toIntOrNull()
    val valid = number != null && number in range
    Field(
        label, text,
        { new -> text = new.filter(Char::isDigit).take(7); text.toIntOrNull()?.takeIf { it in range }?.let(onChange) },
        help = if (valid) help else "Enter a number from ${range.first} to ${range.last}.", keyboard = KeyboardType.Number, error = !valid,
    )
}

@Composable
private fun SliderRow(title: String, shown: String, help: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean = true, onChange: (Float) -> Unit) = Column {
    Row { Text(title, Modifier.weight(1f)); Text(shown, color = PT.Orange) }
    Slider(value, onChange, valueRange = range, enabled = enabled)
    Hint(help)
}

@Composable
fun GenerationScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val s by app.settings.state.collectAsState()
    fun set(change: (AppSettings) -> AppSettings) = app.settings.update(change)
    fun round(v: Float) = (v * 20).roundToInt() / 20f
    FormPage("Reply settings", onBack) {
        NumberField("Longest reply (tokens)", s.maxTokens, 16..32000, "About 3 words for every 4 tokens. Models that think first need more.") { v -> set { it.copy(maxTokens = v) } }
        NumberField("Memory size (tokens)", s.contextSize, 512..1000000, "How much of the chat is sent each time. More costs more. It must fit your model's limit.") { v -> set { it.copy(contextSize = v) } }
        if (s.contextSize - s.maxTokens < 1000) Text("Memory size should be well above the longest reply, or the AI will forget almost everything.", color = PT.Red, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        ToggleRow("Set creativity (temperature)", "Turn off if a model rejects it.", s.temperatureEnabled) { v -> set { it.copy(temperatureEnabled = v) } }
        if (s.temperatureEnabled) SliderRow("Creativity", s.temperature.toString(), "Lower is more predictable, higher is more surprising.", s.temperature, 0f..2f) { v -> set { it.copy(temperature = round(v)) } }
        ToggleRow("Limit unlikely words (top-p)", null, s.topPEnabled) { v -> set { it.copy(topPEnabled = v) } }
        if (s.topPEnabled) SliderRow("Top-p", s.topP.toString(), "Lower keeps to safer word choices.", s.topP, 0.05f..1f) { v -> set { it.copy(topP = round(v)) } }
        HorizontalDivider()
        Field("Main instructions", s.mainPrompt, { v -> set { it.copy(mainPrompt = v) } }, lines = 5, help = "Sent at the start of every request, for every character.")
        if (s.mainPrompt != AppSettings.DEFAULT_MAIN_PROMPT) TextButton({ set { it.copy(mainPrompt = AppSettings.DEFAULT_MAIN_PROMPT) } }) { Text("Restore original instructions") }
    }
}

@Composable
fun PersonaScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val s by app.settings.state.collectAsState()
    FormPage("Your persona", onBack) {
        Hint("Who you are in the story. Characters are told this.")
        Field("Name", s.personaName, { v -> app.settings.update { it.copy(personaName = v) } })
        Field("About you", s.personaDescription, { v -> app.settings.update { it.copy(personaDescription = v) } }, lines = 6)
        ToggleRow("Don't let the AI play me", "Tells the AI never to write your words or actions.", s.noSpeakForUser) { v -> app.settings.update { it.copy(noSpeakForUser = v) } }
    }
}

@Composable
fun SpeechScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val s by app.settings.state.collectAsState()
    FormPage("Read aloud", onBack) {
        ToggleRow("Read new replies automatically", null, s.autoRead) { v -> app.settings.update { it.copy(autoRead = v) } }
        SliderRow("Speed", "${(s.speechRate * 200).roundToInt()}%", "100% is normal speed.", s.speechRate, 0.3f..0.65f) { v -> app.settings.update { it.copy(speechRate = v) } }
        Text("What to read")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("all" to "Everything", "quotes_only" to "Only dialogue", "no_asterisks" to "Skip *actions*").forEach { (id, label) ->
                FilterChip(s.speechFilter == id, { app.settings.update { it.copy(speechFilter = id) } }, { Text(label) })
            }
        }
        OutlinedButton({ app.chat.speak(ChatMessage(content = "*She looks up and smiles.* \"There you are. I was starting to wonder.\"", isUser = false)) }) { Text("Try it") }
        Hint("The voice is your iPhone's own. For better ones, open iPhone Settings → Accessibility → Read & Speak (Spoken Content on older versions) → Voices, and download an Enhanced or Premium voice.")
    }
}

@Composable
fun BackupScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirm by remember { mutableStateOf<okio.Path?>(null) }
    FormPage("Backup and restore", onBack) {
        Text("If your signing certificate is ever revoked, the app won't open until you re-sign it. Keep a recent backup somewhere outside the app.")
        Button({
            busy = true
            app.scope.launch {
                try { app.platform.shareFile(app.backup.export()) } catch (e: Exception) { message = "Backup failed" to e.message.orEmpty() }
                busy = false
            }
        }, enabled = !busy) { Text("Create a backup") }
        Hint("Saves all characters, chats and settings in one .zip file. API keys are left out.")
        HorizontalDivider()
        OutlinedButton({ app.scope.launch { confirm = app.platform.pickFiles(multiple = false).firstOrNull()?.path } }, enabled = !busy) { Text("Restore a backup") }
        Hint("Characters and chats from PocketTavern's Android backups work too.")
        if (busy) CircularProgressIndicator()
    }
    confirm?.let { path ->
        Confirm("Restore this backup?", "Characters and chats in the backup are added to this phone. Any with the same file name are replaced, and so are your settings.", "Restore", { confirm = null }) {
            busy = true
            app.scope.launch {
                message = try {
                    val (characters, chats) = app.restore(path)
                    "Backup restored" to "$characters characters and $chats chats."
                } catch (e: Exception) { "Couldn't restore" to e.message.orEmpty() }
                busy = false
            }
        }
    }
    message?.let { (title, text) -> Notice(title, text) { message = null } }
}

@Composable
fun LogScreen(onBack: () -> Unit) {
    val app = LocalApp.current
    val lines by DebugLogger.lines.collectAsState()
    Page("Debug log", onBack, {
        TextButton({
            val file = app.platform.tempDir / "pockettavern-log.txt"
            app.platform.files.writeAtomically(file, lines.joinToString("\n"))
            app.platform.shareFile(file)
        }) { Text("Share") }
        TextButton({ DebugLogger.clear() }) { Text("Clear") }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (lines.isEmpty()) Empty("Nothing logged yet", "Send a message, then come back here.")
            else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), reverseLayout = true) {
                item { Hint("The log includes parts of your chats. Look it over before sharing it.", Modifier.padding(vertical = 8.dp)) }
                items(lines.asReversed()) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp) }
            }
        }
    }
}
