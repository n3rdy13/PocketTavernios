package com.pockettavern.app.ui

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pockettavern.app.domain.model.ChatInfo
import com.pockettavern.app.domain.model.ChatMessage

@Composable
fun ChatScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val app = LocalApp.current
    val chat = app.chat
    val s by chat.state.collectAsState()
    val settings by app.settings.state.collectAsState()
    val name = s.character?.name.orEmpty()
    var input by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var showChats by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ChatMessage?>(null) }
    var deleting by remember { mutableStateOf<Pair<ChatMessage, Boolean>?>(null) }
    val list = rememberLazyListState()

    // Jump to the newest message when one is added; scrolling up to reread is left alone.
    LaunchedEffect(s.chatFile, s.messages.size) { list.scrollToItem(0) }

    Scaffold(
        containerColor = PT.Background,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        Modifier.clickable(onClickLabel = "Edit character") { if (s.character != null) go(Route.EDIT) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(s.character?.avatar, name, 38.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            Text(
                                settings.connection.model.substringAfterLast('/').ifBlank { settings.provider.label },
                                color = PT.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "Chat options") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("New chat") }, { menu = false; chat.newChat() })
                            DropdownMenuItem({ Text("Past chats (${s.chats.size})") }, { menu = false; showChats = true })
                            DropdownMenuItem({ Text("Edit character") }, { menu = false; go(Route.EDIT) })
                            DropdownMenuItem({ Text("Change model") }, { menu = false; go(Route.CONNECTION) })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PT.Surface),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).imePadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    s.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    s.messages.isEmpty() && !s.generating -> Empty(name, "This character has no greeting. Say something to begin.")
                    else -> LazyColumn(
                        Modifier.fillMaxSize(), list, PaddingValues(12.dp), reverseLayout = true,
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
                    ) {
                        if (s.generating) item("streaming") {
                            Bubble(name, false) {
                                if (s.streamingThinking.isNotBlank() && s.streamingText.isBlank()) Hint(s.streamingThinking.takeLast(600))
                                else if (s.streamingText.isBlank()) CircularProgressIndicator(Modifier.padding(6.dp).size(18.dp), strokeWidth = 2.dp)
                                else Text(formatMessage(s.streamingText, PT.Quote))
                            }
                        }
                        val last = s.messages.lastOrNull()?.id
                        items(s.messages.asReversed(), key = { it.id }) { m ->
                            MessageItem(
                                m, name, settings.personaName.ifBlank { "User" },
                                speaking = s.speakingId == m.id, isLast = m.id == last, busy = s.generating,
                                onEdit = { editing = m }, onDelete = { after -> deleting = m to after },
                            )
                        }
                    }
                }
            }
            s.error?.let { error ->
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF3A1A14)).padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(error, Modifier.weight(1f), color = Color(0xFFFFC2B0), style = MaterialTheme.typography.bodySmall, maxLines = 8, overflow = TextOverflow.Ellipsis)
                    TextButton({ chat.clearError() }) { Text("Dismiss") }
                }
            }
            if (!s.generating && !s.loading) {
                val canContinue = s.messages.lastOrNull()?.isUser == false && s.messages.any { it.isUser }
                val canRegenerate = chat.canRegenerate(s)
                if (canContinue || canRegenerate) Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    if (canRegenerate) SmallAction(Icons.Filled.Refresh, if (s.messages.last().isUser) "Get reply" else "Regenerate") { chat.regenerate() }
                    if (canContinue) SmallAction(Icons.Filled.PlayArrow, "Continue") { chat.continueReply() }
                }
            }
            Row(
                Modifier.fillMaxWidth().background(PT.Surface).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                TextField(
                    input, { input = it }, Modifier.weight(1f),
                    placeholder = { Text("Message $name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    maxLines = 6,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = PT.Input, unfocusedContainerColor = PT.Input,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    { if (s.generating) chat.stop() else if (chat.send(input)) input = "" },
                    Modifier.padding(bottom = 4.dp).size(48.dp),
                    enabled = s.generating || (input.isNotBlank() && !s.loading),
                ) {
                    if (s.generating) Icon(Icons.Filled.Stop, "Stop") else Icon(Icons.AutoMirrored.Filled.Send, "Send")
                }
            }
        }
    }

    editing?.let { m ->
        var text by remember(m.id) { mutableStateOf(m.content) }
        AlertDialog(
            { editing = null },
            title = { Text("Edit message") },
            text = { OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 4, maxLines = 12) },
            confirmButton = { TextButton({ chat.edit(m.id, text); editing = null }, enabled = text.isNotBlank()) { Text("Save") } },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { (m, after) ->
        Confirm(
            if (after) "Delete from here down?" else "Delete this message?",
            if (after) "This message and everything after it will be removed." else "It can't be undone.",
            "Delete", { deleting = null },
        ) { chat.delete(m.id, after) }
    }
    if (showChats) PastChats(s.chats, s.chatFile, { showChats = false })
}

@Composable
private fun SmallAction(icon: ImageVector, label: String, onClick: () -> Unit) = OutlinedButton(onClick) {
    Icon(icon, null, Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(label)
}

@Composable
private fun Bubble(author: String, isUser: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
) {
    Column(
        Modifier.widthIn(max = 560.dp).padding(start = if (isUser) 48.dp else 0.dp, end = if (isUser) 0.dp else 20.dp)
            .clip(RoundedCornerShape(18.dp, 18.dp, if (isUser) 4.dp else 18.dp, if (isUser) 18.dp else 4.dp))
            .background(if (isUser) PT.Orange else PT.AssistantBubble)
            .then(modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(author, color = if (isUser) Color.Black else PT.Orange, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.size(2.dp))
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides if (isUser) Color.Black else PT.Text, content = content,
        )
    }
}

@Composable
private fun MessageItem(
    m: ChatMessage,
    character: String,
    user: String,
    speaking: Boolean,
    isLast: Boolean,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: (andAfter: Boolean) -> Unit,
) {
    val app = LocalApp.current
    val chat = app.chat
    if (m.isNarrator) {
        Text(m.content, Modifier.fillMaxWidth().padding(12.dp), color = PT.TextDim, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center)
        return
    }
    var menu by remember { mutableStateOf(false) }
    var showThoughts by remember { mutableStateOf(false) }
    val select = { app.platform.showSelectableText(if (m.isUser) user else character, plainMessage(m.content)) }

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            Bubble(
                if (m.isUser) user else character, m.isUser,
                Modifier.combinedClickable(onLongClick = { menu = true }, onLongClickLabel = "Message options", onClick = {}),
            ) {
                m.reasoning?.let { thoughts ->
                    Text(
                        if (showThoughts) "Hide thinking" else "Show thinking",
                        Modifier.clickable { showThoughts = !showThoughts }.padding(vertical = 4.dp),
                        color = PT.Ice, style = MaterialTheme.typography.labelMedium,
                    )
                    if (showThoughts) {
                        Hint(thoughts)
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    }
                }
                Text(formatMessage(m.content, if (m.isUser) Color.Black else PT.Quote))
            }
            Box(Modifier.align(if (m.isUser) Alignment.BottomEnd else Alignment.BottomStart)) {
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Select text") }, { menu = false; select() })
                    DropdownMenuItem({ Text("Copy") }, { menu = false; app.platform.copyText(plainMessage(m.content)) })
                    DropdownMenuItem({ Text(if (speaking) "Stop reading" else "Read aloud") }, { menu = false; chat.speak(m) })
                    DropdownMenuItem({ Text("Edit") }, { menu = false; onEdit() }, enabled = !busy)
                    DropdownMenuItem({ Text("Delete", color = PT.Red) }, { menu = false; onDelete(false) }, enabled = !busy)
                    if (!isLast) DropdownMenuItem({ Text("Delete from here down", color = PT.Red) }, { menu = false; onDelete(true) }, enabled = !busy)
                }
            }
        }
        if (!m.isUser) Row(verticalAlignment = Alignment.CenterVertically) {
            TinyButton(if (speaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp, if (speaking) "Stop reading" else "Read aloud", if (speaking) PT.Orange else PT.TextDim) { chat.speak(m) }
            TinyButton(Icons.Filled.TextFields, "Select text", onClick = select)
            TinyButton(Icons.Filled.MoreHoriz, "Message options") { menu = true }
            if (isLast && m.swipes.size > 1 && !busy) {
                Spacer(Modifier.weight(1f))
                TinyButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous version", enabled = m.swipeIndex > 0) { chat.swipe(m.id, -1) }
                Hint("${m.swipeIndex + 1} / ${m.swipes.size}")
                TinyButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next version", enabled = m.swipeIndex < m.swipes.lastIndex) { chat.swipe(m.id, 1) }
                Spacer(Modifier.width(20.dp))
            }
        }
    }
}

@Composable
private fun TinyButton(icon: ImageVector, label: String, tint: Color = PT.TextDim, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(44.dp), enabled) {
        Icon(icon, label, Modifier.size(20.dp), tint = if (enabled) tint else tint.copy(alpha = 0.3f))
    }

@Composable
private fun PastChats(chats: List<ChatInfo>, current: String?, onDismiss: () -> Unit) {
    val chat = LocalApp.current.chat
    var deleting by remember { mutableStateOf<ChatInfo?>(null) }
    ModalBottomSheet(onDismiss, containerColor = PT.Surface) {
        Text("Past chats", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
        LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            items(chats, key = { it.fileName }) { info ->
                Row(
                    Modifier.fillMaxWidth().clickable { onDismiss(); if (info.fileName != current) chat.switchTo(info.fileName) }
                        .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            info.lastMessage?.let { plainMessage(it).replace('\n', ' ') } ?: "Empty chat",
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (info.fileName == current) PT.Orange else PT.Text,
                        )
                        Hint("${shortDate(info.lastModified)} · ${info.messageCount} messages" + if (info.fileName == current) " · open now" else "")
                    }
                    IconButton({ deleting = info }) { Icon(Icons.Filled.Delete, "Delete chat", tint = PT.TextDim) }
                }
            }
        }
    }
    deleting?.let { info ->
        Confirm("Delete this chat?", "Its ${info.messageCount} messages will be removed from this phone. It can't be undone.", "Delete", { deleting = null }) {
            chat.deleteChat(info.fileName)
        }
    }
}
