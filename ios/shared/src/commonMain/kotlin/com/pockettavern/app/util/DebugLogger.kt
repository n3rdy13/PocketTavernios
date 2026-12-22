package com.pockettavern.app.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/**
 * In-app log. A sideloaded build has no debugger attached, so this is how problems get
 * diagnosed: Settings → Debug log. Kept in memory only; never written to disk or sent anywhere.
 */
object DebugLogger {
    private const val MAX_LINES = 1500
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    fun log(message: String) {
        val time = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).time.toString().take(8)
        val line = "[$time] $message"
        _lines.update { old -> (if (old.size >= MAX_LINES) old.drop(old.size - MAX_LINES + 1) else old) + line }
    }

    fun logSection(title: String) = log("== $title ==")
    fun logKeyValue(key: String, value: Any?) = log("  $key: $value")
    fun logError(tag: String, message: String, throwable: Throwable? = null) =
        log("ERROR $tag: $message${throwable?.let { " (${it::class.simpleName}: ${it.message})" } ?: ""}")

    fun clear() { _lines.value = emptyList() }
}
