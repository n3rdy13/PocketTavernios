package com.pockettavern.app.data

import okio.FileSystem
import okio.Path

/** Writes to a temporary file first, so a crash mid-write can't destroy the existing file. */
fun FileSystem.writeAtomically(path: Path, bytes: ByteArray) {
    path.parent?.let { createDirectories(it) }
    val temp = path.parent!! / (path.name + ".tmp")
    write(temp) { write(bytes) }
    atomicMove(temp, path)
}

fun FileSystem.writeAtomically(path: Path, text: String) = writeAtomically(path, text.encodeToByteArray())

/** Same result as the Android app for plain names; also keeps non-English letters distinct. */
fun safeFileName(name: String): String =
    name.map { if (it.isLetterOrDigit() || it in "_-. ") it else '_' }
        .joinToString("").trim().trimStart('.').take(64).trim().ifBlank { "_" }
