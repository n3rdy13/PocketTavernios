package com.pockettavern.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.pockettavern.app.util.DebugLogger
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import kotlin.math.max
import kotlin.math.roundToInt

private fun scaled(bytes: ByteArray, maxSize: Int): Image? = try {
    val image = Image.makeFromEncoded(bytes)
    val factor = maxSize.toFloat() / max(image.width, image.height)
    if (factor >= 1f) image else {
        val w = (image.width * factor).roundToInt().coerceAtLeast(1)
        val h = (image.height * factor).roundToInt().coerceAtLeast(1)
        val surface = Surface.makeRasterN32Premul(w, h)
        surface.canvas.drawImageRect(
            image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()),
            SamplingMode.MITCHELL, null, true,
        )
        surface.makeImageSnapshot().also { surface.close(); image.close() }
    }
} catch (e: Exception) {
    DebugLogger.logError("Images", "Could not read a picture", e)
    null
}

actual fun decodeImage(bytes: ByteArray, maxSize: Int): ImageBitmap? = scaled(bytes, maxSize)?.toComposeImageBitmap()

actual fun toPng(bytes: ByteArray, maxSize: Int): ByteArray? =
    scaled(bytes, maxSize)?.encodeToData(EncodedImageFormat.PNG)?.bytes

actual fun defaultAvatarPng(): ByteArray {
    val surface = Surface.makeRasterN32Premul(512, 512)
    val canvas = surface.canvas
    canvas.clear(Color.makeRGB(0x1A, 0x2A, 0x3A))
    // A plain head-and-shoulders silhouette
    val paint = Paint().apply { color = Color.makeRGB(0xFF, 0x6B, 0x00); isAntiAlias = true }
    canvas.drawCircle(256f, 200f, 92f, paint)
    canvas.drawCircle(256f, 520f, 200f, paint)
    return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
}
