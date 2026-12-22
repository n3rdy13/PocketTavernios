package com.pockettavern.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colours from the Android app's default "Fire and Ice" theme. */
object PT {
    val Background = Color(0xFF0A0A0F)
    val Surface = Color(0xFF12121A)
    val SurfaceVariant = Color(0xFF1A1A25)
    val Input = Color(0xFF1E1E2A)
    val Orange = Color(0xFFFF6B00)
    val Gold = Color(0xFFFFB347)
    val Red = Color(0xFFFF7A59)
    val Ice = Color(0xFF00BFFF)
    val Text = Color(0xFFEEEEEE)
    val TextDim = Color(0xFFA6A6B0)
    val AssistantBubble = Color(0xFF1A2A3A)
    val Quote = Color(0xFFFFC98A)
    val Code = Color(0xFF2D2D2D)
}

@Composable
fun PocketTavernTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = PT.Orange,
        onPrimary = Color.Black,
        primaryContainer = Color(0xFF4A2410),
        onPrimaryContainer = PT.Gold,
        secondary = PT.Ice,
        onSecondary = Color.Black,
        secondaryContainer = Color(0xFF3A2212),
        onSecondaryContainer = PT.Gold,
        background = PT.Background,
        onBackground = PT.Text,
        surface = PT.Surface,
        onSurface = PT.Text,
        surfaceVariant = PT.SurfaceVariant,
        onSurfaceVariant = PT.TextDim,
        surfaceContainerLowest = PT.Background,
        surfaceContainerLow = PT.Surface,
        surfaceContainer = PT.Surface,
        surfaceContainerHigh = PT.SurfaceVariant,
        surfaceContainerHighest = PT.Input,
        outline = Color(0xFF555566),
        outlineVariant = Color(0xFF2A2A36),
        error = PT.Red,
        onError = Color.Black,
    ),
    content = content,
)
