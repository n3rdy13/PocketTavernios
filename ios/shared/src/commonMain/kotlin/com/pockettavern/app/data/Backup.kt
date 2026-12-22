package com.pockettavern.app.data

import com.pockettavern.app.Platform
import com.pockettavern.app.util.Crc32
import com.pockettavern.app.util.DebugLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import okio.Buffer
import okio.BufferedSink
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import kotlin.time.Clock

/**
 * Backup and restore as a plain .zip. Uses the same characters/ and chats/ folders as the
 * Android app's backup, so an Android backup can be restored here and the other way round.
 * API keys are deliberately not included.
 */
class Backup(private val platform: Platform) {
    private val fs = platform.files

    suspend fun export(): Path = withContext(Dispatchers.IO) {
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        fs.createDirectories(platform.tempDir)
        val out = platform.tempDir / "PocketTavern-backup-$today.zip"
        fs.sink(out).buffer().use { sink ->
            val zip = ZipWriter(sink)
            for (name in FOLDERS) {
                val folder = platform.dataDir / name
                if (!fs.exists(folder)) continue
                for (file in fs.listRecursively(folder)) {
                    if (fs.metadata(file).isRegularFile && !file.name.endsWith(".tmp"))
                        zip.add(file.relativeTo(platform.dataDir).toString().replace('\\', '/'), fs.read(file) { readByteArray() })
                }
            }
            val settings = platform.dataDir / SETTINGS
            if (fs.exists(settings)) zip.add(SETTINGS, fs.read(settings) { readByteArray() })
            zip.finish()
        }
        out
    }

    /** Adds the backup's files to this app, replacing files of the same name. Returns the number of characters and chats. */
    suspend fun restore(zipPath: Path): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val zip = try { platform.openZip(zipPath) } catch (e: Exception) {
            DebugLogger.logError("Backup", "Could not open zip", e)
            throw Exception("That file is not a PocketTavern backup (.zip).")
        }
        var characters = 0
        var chats = 0
        for (entry in zip.listRecursively("/".toPath())) {
            if (zip.metadataOrNull(entry)?.isRegularFile != true) continue
            // Paths are rebuilt from checked parts, so an entry can't write outside the app's folders.
            val parts = entry.segments
            if (parts.any { it == ".." || it == "." || it.isBlank() }) continue
            val wanted = when {
                parts.size == 2 && parts[0] == "characters" && parts[1].endsWith(".png", true) -> { characters++; true }
                parts.size == 3 && parts[0] == "chats" && parts[2].endsWith(".jsonl") -> { chats++; true }
                parts.size == 1 && parts[0] == SETTINGS -> true
                else -> false
            }
            if (!wanted) continue
            val target = parts.fold(platform.dataDir) { path, part -> path / part }
            fs.writeAtomically(target, zip.read(entry) { readByteArray() })
        }
        if (characters == 0 && chats == 0) throw Exception("No characters or chats found in that file.")
        characters to chats
    }

    private companion object {
        val FOLDERS = listOf("characters", "chats")
        const val SETTINGS = "settings.json"
    }
}

/** Writes an uncompressed zip. Cards are PNGs, which don't compress further anyway. */
private class ZipWriter(private val sink: BufferedSink) {
    private class Entry(val name: ByteArray, val crc: Int, val size: Int, val offset: Long)
    private val entries = mutableListOf<Entry>()
    private var position = 0L

    fun add(name: String, data: ByteArray) {
        val e = Entry(name.encodeToByteArray(), Crc32.of(data), data.size, position)
        write(Buffer().writeIntLe(0x04034b50).writeShortLe(20).also { common(it, e) }.write(e.name))
        sink.write(data)
        position += data.size
        entries += e
    }

    fun finish() {
        val start = position
        for (e in entries) {
            write(
                Buffer().writeIntLe(0x02014b50).writeShortLe(20).writeShortLe(20).also { common(it, e) }
                    .writeShortLe(0).writeShortLe(0).writeShortLe(0).writeIntLe(0)
                    .writeIntLe(e.offset.toInt()).write(e.name)
            )
        }
        val size = position - start
        write(
            Buffer().writeIntLe(0x06054b50).writeShortLe(0).writeShortLe(0)
                .writeShortLe(entries.size).writeShortLe(entries.size)
                .writeIntLe(size.toInt()).writeIntLe(start.toInt()).writeShortLe(0)
        )
    }

    private fun common(b: Buffer, e: Entry) {
        b.writeShortLe(0x0800)                      // names are UTF-8
        b.writeShortLe(0)                           // stored, not compressed
        b.writeShortLe(0).writeShortLe(0x21)        // fixed timestamp (1980-01-01)
        b.writeIntLe(e.crc).writeIntLe(e.size).writeIntLe(e.size)
        b.writeShortLe(e.name.size).writeShortLe(0)
    }

    private fun write(b: Buffer) {
        position += b.size
        sink.write(b, b.size)
    }
}
