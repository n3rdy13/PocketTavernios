package com.pockettavern.app

import com.pockettavern.app.util.DebugLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import okio.FileSystem
import okio.Path
import okio.openZip

/** Stand-in for the iPhone, used by tests and screen previews on a computer. Not shipped. */
class DesktopPlatform(root: Path) : Platform {
    override val files: FileSystem = FileSystem.SYSTEM
    override val dataDir: Path = root / "data"
    override val tempDir: Path = root / "tmp"
    override val http = HttpClient(CIO) { engine { requestTimeout = 0 } }
    private val secrets = mutableMapOf<String, String>()
    var toPick: List<PickedFile> = emptyList()
    var shared: Path? = null
    var spoken: String? = null

    override fun openZip(path: Path): FileSystem = files.openZip(path)
    override fun loadSecret(name: String) = secrets[name]
    override fun saveSecret(name: String, value: String): Boolean { secrets[name] = value; return true }
    override fun speak(text: String, rate: Float, onDone: () -> Unit) { spoken = text }
    override fun stopSpeaking() { spoken = null }
    override fun beginBackgroundWork(onExpired: () -> Unit): () -> Unit = {}
    override suspend fun pickFiles(multiple: Boolean) = toPick
    override suspend fun pickPhoto(): ByteArray? = null
    override fun shareFile(path: Path) { shared = path }
    override fun copyText(text: String) = DebugLogger.log("Copied ${text.length} characters")
    override fun showSelectableText(title: String, text: String) = DebugLogger.log("Select text: $title")
}
