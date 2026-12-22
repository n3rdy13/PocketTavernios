package com.pockettavern.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

// Message formatting, carried over from the Android app's ChatBubble.kt.

// Represents a parsed markdown segment
private data class MarkdownSegment(
    val text: String,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isCode: Boolean = false,
    val isQuote: Boolean = false
)

fun formatMessage(text: String, quoteColor: Color): AnnotatedString = buildAnnotatedString {
    for (segment in segments(text)) withStyle(
        SpanStyle(
            fontWeight = if (segment.isBold) FontWeight.Bold else null,
            fontStyle = if (segment.isItalic) FontStyle.Italic else null,
            fontFamily = if (segment.isCode) FontFamily.Monospace else null,
            background = if (segment.isCode) PT.Code else Color.Unspecified,
            color = if (segment.isQuote) quoteColor else Color.Unspecified,
        )
    ) { append(segment.text) }
}

/** The message without its formatting marks, for copying and selecting. */
fun plainMessage(text: String): String = segments(text).joinToString("") { it.text }

/** Also formats marks inside dialogue and dialogue inside marks, such as "I *said* no". */
private fun segments(text: String): List<MarkdownSegment> = parseMarkdown(text).flatMap { outer ->
    val inner = when {
        outer.isCode -> return@flatMap listOf(outer)
        outer.isQuote -> outer.text.substring(1, outer.text.length - 1)
        outer.isBold || outer.isItalic -> outer.text
        else -> return@flatMap listOf(outer)
    }
    val parts = segments(inner).map {
        it.copy(isBold = it.isBold || outer.isBold, isItalic = it.isItalic || outer.isItalic, isQuote = it.isQuote || outer.isQuote)
    }
    if (!outer.isQuote) parts
    else listOf(MarkdownSegment("\"", isQuote = true)) + parts + MarkdownSegment("\"", isQuote = true)
}

private fun parseMarkdown(text: String): List<MarkdownSegment> {
    val segments = mutableListOf<MarkdownSegment>()
    var i = 0
    val sb = StringBuilder()

    fun flushPlainText() {
        if (sb.isNotEmpty()) {
            segments.add(MarkdownSegment(sb.toString()))
            sb.clear()
        }
    }

    while (i < text.length) {
        when {
            // Inline code: `code`
            text[i] == '`' -> {
                val endIndex = text.indexOf('`', i + 1)
                if (endIndex > i) {
                    flushPlainText()
                    segments.add(MarkdownSegment(
                        text = text.substring(i + 1, endIndex),
                        isCode = true
                    ))
                    i = endIndex + 1
                } else {
                    sb.append(text[i])
                    i++
                }
            }

            // Check for asterisk patterns
            text[i] == '*' -> {
                // Count consecutive asterisks
                var asteriskCount = 0
                var j = i
                while (j < text.length && text[j] == '*') {
                    asteriskCount++
                    j++
                }

                when {
                    // Bold+Italic: ***text***
                    asteriskCount >= 3 -> {
                        val closePattern = "***"
                        val closeIndex = text.indexOf(closePattern, j)
                        if (closeIndex > j) {
                            flushPlainText()
                            segments.add(MarkdownSegment(
                                text = text.substring(i + 3, closeIndex),
                                isBold = true,
                                isItalic = true
                            ))
                            i = closeIndex + 3
                        } else {
                            sb.append("*".repeat(asteriskCount))
                            i = j
                        }
                    }
                    // Bold: **text**
                    asteriskCount == 2 -> {
                        val closePattern = "**"
                        val closeIndex = findClosingPattern(text, j, closePattern)
                        if (closeIndex > j) {
                            flushPlainText()
                            segments.add(MarkdownSegment(
                                text = text.substring(i + 2, closeIndex),
                                isBold = true
                            ))
                            i = closeIndex + 2
                        } else {
                            sb.append("**")
                            i = j
                        }
                    }
                    // Italic: *text*
                    asteriskCount == 1 -> {
                        val closeIndex = findClosingPattern(text, j, "*")
                        if (closeIndex > j) {
                            flushPlainText()
                            segments.add(MarkdownSegment(
                                text = text.substring(i + 1, closeIndex),
                                isItalic = true
                            ))
                            i = closeIndex + 1
                        } else {
                            sb.append("*")
                            i = j
                        }
                    }
                    else -> {
                        sb.append(text[i])
                        i++
                    }
                }
            }

            // Underscore italic: _text_
            text[i] == '_' -> {
                val closeIndex = findClosingPattern(text, i + 1, "_")
                if (closeIndex > i + 1) {
                    flushPlainText()
                    segments.add(MarkdownSegment(
                        text = text.substring(i + 1, closeIndex),
                        isItalic = true
                    ))
                    i = closeIndex + 1
                } else {
                    sb.append(text[i])
                    i++
                }
            }

            // Quoted dialogue: "text"
            text[i] == '"' -> {
                val closeIndex = text.indexOf('"', i + 1)
                if (closeIndex > i) {
                    flushPlainText()
                    // Include the quote marks in the displayed text
                    segments.add(MarkdownSegment(
                        text = text.substring(i, closeIndex + 1),
                        isQuote = true
                    ))
                    i = closeIndex + 1
                } else {
                    sb.append(text[i])
                    i++
                }
            }

            else -> {
                sb.append(text[i])
                i++
            }
        }
    }

    flushPlainText()
    return segments
}

// Find closing pattern, but not if it's part of a longer asterisk sequence
private fun findClosingPattern(text: String, startIndex: Int, pattern: String): Int {
    var idx = startIndex
    while (idx < text.length) {
        val foundIdx = text.indexOf(pattern, idx)
        if (foundIdx < 0) return -1

        // For single asterisk, make sure it's not part of ** or ***
        if (pattern == "*") {
            val before = if (foundIdx > 0) text[foundIdx - 1] else ' '
            val after = if (foundIdx + 1 < text.length) text[foundIdx + 1] else ' '
            if (before != '*' && after != '*') {
                return foundIdx
            }
            idx = foundIdx + 1
        } else if (pattern == "**") {
            val after = if (foundIdx + 2 < text.length) text[foundIdx + 2] else ' '
            if (after != '*') {
                return foundIdx
            }
            idx = foundIdx + 2
        } else {
            return foundIdx
        }
    }
    return -1
}
