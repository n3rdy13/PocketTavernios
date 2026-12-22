package com.pockettavern.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.pockettavern.app.decodeImage
import com.pockettavern.app.domain.model.Character
import kotlinx.coroutines.launch

/** Creates a character, or edits [fileName]. */
@Composable
fun EditCharacterScreen(fileName: String?, onBack: () -> Unit) {
    val app = LocalApp.current
    val original = remember(fileName) { fileName?.let { app.characters.get(it) } ?: Character(name = "", avatar = null) }
    var c by remember(fileName) { mutableStateOf(original) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    val changed = c != original || photo != null
    val preview = remember(photo) { photo?.let { decodeImage(it, 512) } }

    fun save() {
        saving = true
        app.scope.launch {
            try {
                app.saveCharacter(fileName, c.copy(name = c.name.trim()), photo)
                // Reopen so the chat page shows the new name and picture.
                if (fileName != null) app.chat.open(fileName)
                onBack()
            } catch (e: Exception) {
                problem = e.message
            }
            saving = false
        }
    }

    FormPage(
        if (fileName == null) "New character" else "Edit character",
        { if (changed) discard = true else onBack() },
        { TextButton({ save() }, enabled = changed && !saving && c.name.isNotBlank()) { Text("Save") } },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (preview != null) Picture(preview, c.name, 88.dp) else Avatar(fileName, c.name, 88.dp)
            OutlinedButton({ app.scope.launch { app.platform.pickPhoto()?.let { photo = it } } }) { Text("Choose picture") }
        }
        Field("Name", c.name, { c = c.copy(name = it) })
        Field("Description", c.description, { c = c.copy(description = it) }, lines = 5, help = "Who they are, how they look, their background. {{user}} stands for you, {{char}} for the character.")
        Field("First message", c.firstMessage, { c = c.copy(firstMessage = it) }, lines = 4, help = "How a new chat opens. This sets the style the AI copies.")
        Field("Personality", c.personality, { c = c.copy(personality = it) }, lines = 2)
        Field("Scenario", c.scenario, { c = c.copy(scenario = it) }, lines = 3)
        Field("Example dialogue", c.messageExample, { c = c.copy(messageExample = it) }, lines = 3, help = "Start each example with <START>, then lines beginning {{user}}: and {{char}}:")
        Field("Extra system instructions", c.systemPrompt, { c = c.copy(systemPrompt = it) }, lines = 2)
        Field("Reminder after each message", c.postHistoryInstructions, { c = c.copy(postHistoryInstructions = it) }, lines = 2)
        if (c.characterBookEntryCount > 0) Hint("This card has a built-in lorebook with ${c.characterBookEntryCount} entries. It's used automatically and kept when you save.")
        if (c.creatorNotes.isNotBlank()) Hint("Creator's notes: ${c.creatorNotes.replace(Regex("<[^>]*>"), " ").take(1500)}")
    }
    if (discard) Confirm("Discard changes?", "Your edits haven't been saved.", "Discard", { discard = false }, onBack)
    problem?.let { Notice("Couldn't save", it) { problem = null } }
}
