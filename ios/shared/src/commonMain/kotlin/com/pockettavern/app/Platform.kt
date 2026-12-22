package com.pockettavern.app

import androidx.compose.ui.graphics.ImageBitmap
import io.ktor.client.HttpClient
import okio.FileSystem
import okio.Path

/** Everything that has to be done differently on each operating system. */
interface Platform {
    val files: FileSystem
    /** Cards, chats and settings. On iPhone this is the folder visible in the Files app. */
    val dataDir: Path
    val tempDir: Path
    val http: HttpClient

    fun openZip(path: Path): FileSystem

    fun loadSecret(name: String): String?
    /** Returns false if the secret could not be stored securely. */
    fun saveSecret(name: String, value: String): Boolean

    fun speak(text: String, rate: Float, onDone: () -> Unit)
    fun stopSpeaking()

    /** Asks the OS for extra time if the app is left mid-reply. Returns a function that ends the request. */
    fun beginBackgroundWork(onExpired: () -> Unit): () -> Unit

    suspend fun pickFiles(multiple: Boolean): List<PickedFile>
    suspend fun pickPhoto(): ByteArray?
    fun shareFile(path: Path)
    fun copyText(text: String)
    /** Shows text in a native view, so the system's own selection menu (Speak, Copy, Translate) works. */
    fun showSelectableText(title: String, text: String)
}

/** A file the user picked, already copied to a location this app can read. */
class PickedFile(val name: String, val path: Path)

/** Decodes an image, scaled down so its longest side is at most [maxSize]. Null if unreadable. */
expect fun decodeImage(bytes: ByteArray, maxSize: Int): ImageBitmap?

/** Re-encodes any supported image as PNG, scaled down to [maxSize]. */
expect fun toPng(bytes: ByteArray, maxSize: Int): ByteArray?

/** Plain background picture for characters that have no avatar. */
expect fun defaultAvatarPng(): ByteArray
