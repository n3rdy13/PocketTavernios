package com.pockettavern.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pockettavern.app.data.RecentChat
import com.pockettavern.app.data.safeFileName
import com.pockettavern.app.domain.model.Character
import com.pockettavern.app.res.Res
import com.pockettavern.app.res.logo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource
import kotlin.time.Clock
import kotlin.time.Instant

@Composable
fun MainScreen(go: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        containerColor = PT.Background,
        bottomBar = {
            NavigationBar(containerColor = PT.Surface) {
                listOf(
                    "Characters" to Icons.Filled.People,
                    "Chats" to Icons.Filled.Forum,
                    "Settings" to Icons.Filled.Settings,
                ).forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(tab == i, { tab = i }, { Icon(icon, null) }, label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(selectedTextColor = PT.Gold))
                }
            }
        },
    ) { padding ->
        val inner = Modifier.fillMaxSize().padding(bottom = padding.calculateBottomPadding())
        when (tab) {
            0 -> CharactersTab(inner, go)
            1 -> RecentTab(inner, go)
            else -> SettingsTab(inner, go)
        }
    }
}

@Composable
private fun TabHeader(title: String, action: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().background(PT.Surface).statusBarsPadding().height(56.dp).padding(start = 16.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
    action()
}

@Composable
private fun CharactersTab(modifier: Modifier, go: (String) -> Unit) {
    val app = LocalApp.current
    val all by app.characters.characters.collectAsState()
    var search by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Character?>(null) }

    fun import() {
        app.scope.launch {
            val picked = app.platform.pickFiles(multiple = true)
            if (picked.isEmpty()) return@launch
            busy = true
            val failed = mutableListOf<String>()
            for (file in picked) {
                try {
                    app.characters.import(withContext(Dispatchers.IO) { app.platform.files.read(file.path) { readByteArray() } })
                } catch (e: Exception) {
                    failed += "${file.name}: ${e.message}"
                }
            }
            busy = false
            if (failed.isNotEmpty()) problem = failed.joinToString("\n\n")
        }
    }

    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().background(PT.Surface).statusBarsPadding().height(56.dp).padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(Res.drawable.logo), "PocketTavern", Modifier.height(48.dp))
            Spacer(Modifier.weight(1f))
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Box {
                IconButton({ menu = true }) { Icon(Icons.Filled.Add, "Add a character") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Import card (PNG or JSON)") }, { menu = false; import() })
                    DropdownMenuItem({ Text("Create new character") }, { menu = false; go(Route.CREATE) })
                }
            }
        }
        val list = all
        when {
            list == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Empty(
                "No characters yet",
                "Import a character card from the Files app, or make your own.",
            ) {
                Button({ import() }) { Text("Import a card") }
                OutlinedButton({ go(Route.CREATE) }) { Text("Create a character") }
            }
            else -> {
                if (list.size > 7) OutlinedTextField(
                    search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Search characters") }, singleLine = true,
                )
                val shown = list.filter { c -> c.name.contains(search, true) || c.tags.any { it.contains(search, true) } }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.avatar!! }) { c ->
                        var options by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                Modifier.fillMaxWidth()
                                    .combinedClickable(
                                        onLongClick = { options = true },
                                        onLongClickLabel = "Options",
                                        onClick = { app.chat.open(c.avatar!!); go(Route.CHAT) },
                                    )
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(c.avatar, c.name, 56.dp)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(c.name, Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (c.hasCharacterBook) {
                                            Spacer(Modifier.width(6.dp))
                                            Icon(Icons.AutoMirrored.Filled.MenuBook, "Has a lorebook", Modifier.size(16.dp), tint = PT.Orange)
                                        }
                                    }
                                    val about = c.creatorNotes.ifBlank { c.description }.replace(Regex("<[^>]*>|\\s+"), " ").trim()
                                    if (about.isNotEmpty()) Text(
                                        about.take(200), color = PT.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            DropdownMenu(options, { options = false }) {
                                DropdownMenuItem({ Text("Edit") }, { options = false; app.chat.open(c.avatar!!); go(Route.EDIT) })
                                DropdownMenuItem({ Text("Share card") }, { options = false; app.platform.shareFile(app.characters.path(c.avatar!!)) })
                                DropdownMenuItem({ Text("Delete", color = PT.Red) }, { options = false; deleting = c })
                            }
                        }
                        HorizontalDivider(color = PT.SurfaceVariant)
                    }
                    if (shown.isEmpty()) item { Hint("No character matches \"$search\".", Modifier.padding(24.dp)) }
                }
            }
        }
    }
    deleting?.let { c ->
        Confirm("Delete ${c.name}?", "This deletes the character and all of its chats from this phone. It can't be undone.", "Delete", { deleting = null }) {
            app.scope.launch { app.deleteCharacter(c) }
        }
    }
    problem?.let { Notice("Some cards weren't imported", it) { problem = null } }
}

@Composable
private fun RecentTab(modifier: Modifier, go: (String) -> Unit) {
    val app = LocalApp.current
    val characters by app.characters.characters.collectAsState()
    var chats by remember { mutableStateOf<List<RecentChat>?>(null) }
    LaunchedEffect(characters) { chats = withContext(Dispatchers.IO) { app.chats.recent() } }
    // Chats are filed by character name; leave out any whose character isn't on this phone.
    val byName = characters.orEmpty().associateBy { safeFileName(it.name) }
    val shown = chats?.mapNotNull { chat -> byName[safeFileName(chat.characterName)]?.let { it to chat.info } }

    Column(modifier) {
        TabHeader("Recent chats")
        when {
            shown == null || characters == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            shown.isEmpty() -> Empty("No chats yet", "Pick a character to start one.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { (c, info) -> c.name + "/" + info.fileName }) { (c, info) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { app.chat.open(c.avatar!!, info.fileName); go(Route.CHAT) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(c.avatar, c.name, 48.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text(c.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Hint(shortDate(info.lastModified))
                            }
                            Text(
                                info.lastMessage?.let { plainMessage(it).replace('\n', ' ') } ?: "Empty chat",
                                color = PT.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    HorizontalDivider(color = PT.SurfaceVariant)
                }
            }
        }
    }
}

fun shortDate(millis: Long): String {
    val zone = TimeZone.currentSystemDefault()
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(zone)
    if (t.date == Clock.System.now().toLocalDateTime(zone).date) {
        val hour = (t.hour + 11) % 12 + 1
        return "$hour:${t.minute.toString().padStart(2, '0')} ${if (t.hour < 12) "AM" else "PM"}"
    }
    return "${t.date.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${t.date.day}"
}

@Composable
private fun SettingsTab(modifier: Modifier, go: (String) -> Unit) {
    val app = LocalApp.current
    val s by app.settings.state.collectAsState()
    Column(modifier) {
        TabHeader("Settings")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            item {
                val model = s.connection.model
                SettingRow(Icons.Filled.Cloud, "AI connection", s.provider.label + if (model.isBlank()) "" else " · $model") { go(Route.CONNECTION) }
                SettingRow(Icons.Filled.Tune, "Reply settings", "Length, creativity, memory size, instructions") { go(Route.GENERATION) }
                SettingRow(Icons.Filled.Person, "Your persona", s.personaName.ifBlank { "User" }) { go(Route.PERSONA) }
                SettingRow(Icons.AutoMirrored.Filled.VolumeUp, "Read aloud", if (s.autoRead) "Reads new replies automatically" else "Speed and what gets read") { go(Route.SPEECH) }
                SettingRow(Icons.Filled.Backup, "Backup and restore", "Save your characters and chats to a file") { go(Route.BACKUP) }
                SettingRow(Icons.Filled.Terminal, "Debug log", "For tracking down problems") { go(Route.LOG) }
                Hint(
                    "Unofficial iPhone port of PocketTavern by starkka15. Not for commercial use.",
                    Modifier.fillMaxWidth().padding(24.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, tint = PT.Orange)
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        Text(title)
        Text(subtitle, color = PT.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = PT.TextDim)
}

@Composable
fun Empty(title: String, text: String, actions: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxSize().padding(32.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(text, color = PT.TextDim, textAlign = TextAlign.Center)
    actions()
}
