package com.pockettavern.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import com.pockettavern.app.decodeImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) = Scaffold(
    containerColor = PT.Background,
    topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { if (onBack != null) BackButton(onBack) },
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(containerColor = PT.Surface),
        )
    },
    content = content,
)

@Composable
fun BackButton(onBack: () -> Unit) =
    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }

/** A scrolling page of form fields that stays clear of the keyboard. */
@Composable
fun FormPage(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = Page(title, onBack, actions) { padding ->
    Column(
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).imePadding()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    help: String? = null,
    placeholder: String? = null,
    lines: Int = 1,
    keyboard: KeyboardType = KeyboardType.Text,
    error: Boolean = false,
) = OutlinedTextField(
    value, onChange, modifier.fillMaxWidth(),
    label = { Text(label) },
    placeholder = placeholder?.let { { Text(it, color = PT.TextDim) } },
    supportingText = help?.let { { Text(it) } },
    isError = error,
    singleLine = lines == 1,
    minLines = lines,
    maxLines = if (lines == 1) 1 else 14,
    keyboardOptions = KeyboardOptions(
        keyboardType = keyboard,
        autoCorrectEnabled = if (keyboard == KeyboardType.Text) null else false,
    ),
)

@Composable
fun ToggleRow(title: String, help: String?, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title)
        if (help != null) Hint(help)
    }
    Switch(checked, null)
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = PT.TextDim, style = MaterialTheme.typography.bodySmall)

@Composable
fun Confirm(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(action, color = PT.Red) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@Composable
fun Notice(title: String, text: String, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onDismiss) { Text("OK") } },
)

private val avatarCache = LinkedHashMap<String, ImageBitmap>()

/** Round character picture, with the first letter of the name until it has loaded. */
@Composable
fun Avatar(fileName: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val version = fileName?.let { app.platform.files.metadataOrNull(app.characters.path(it))?.lastModifiedAtMillis }
    val key = "$fileName@$version"
    val image by produceState(avatarCache[key], key) {
        if (value == null && fileName != null) {
            value = withContext(Dispatchers.IO) { app.characters.avatarBytes(fileName)?.let { decodeImage(it, 256) } }
            value?.let {
                if (avatarCache.size >= 200) avatarCache.remove(avatarCache.keys.first())
                avatarCache[key] = it
            }
        }
    }
    Picture(image, name, size, modifier)
}

@Composable
fun Picture(image: ImageBitmap?, name: String, size: Dp, modifier: Modifier = Modifier) =
    Box(modifier.size(size).clip(CircleShape).background(PT.AssistantBubble), Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        else Text(name.take(1).uppercase(), color = PT.Gold, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
    }
