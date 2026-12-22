package com.pockettavern.app

import com.pockettavern.app.data.Backup
import com.pockettavern.app.data.CharacterStore
import com.pockettavern.app.data.ChatStore
import com.pockettavern.app.data.LlmClient
import com.pockettavern.app.data.SettingsStore
import com.pockettavern.app.domain.model.Character
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Creates and holds the app's shared objects. */
class AppContainer(val platform: Platform, val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)) {
    val settings = SettingsStore(platform)
    val characters = CharacterStore(platform)
    val chats = ChatStore(platform)
    val llm = LlmClient(platform.http)
    val backup = Backup(platform)
    val chat = ChatController(platform, scope, characters, chats, settings, llm)

    init { scope.launch { characters.refresh() } }

    suspend fun saveCharacter(fileName: String?, edited: Character, avatar: ByteArray?): String {
        val oldName = fileName?.let { withContext(Dispatchers.IO) { characters.get(it) } }?.name
        val saved = characters.save(fileName, edited, avatar)
        if (oldName != null && oldName != edited.name) {
            chat.close()
            withContext(Dispatchers.IO) { chats.renameCharacter(oldName, edited.name) }
        }
        return saved
    }

    suspend fun deleteCharacter(character: Character) {
        if (chat.state.value.character?.avatar == character.avatar) chat.close()
        characters.delete(character.avatar!!)
        // Two cards can share a name, and therefore a chat folder.
        if (characters.characters.value.orEmpty().none { it.name == character.name })
            withContext(Dispatchers.IO) { chats.deleteAll(character.name) }
    }

    suspend fun restore(path: okio.Path): Pair<Int, Int> {
        chat.close()
        val counts = backup.restore(path)
        settings.reload()
        characters.refresh()
        return counts
    }
}
