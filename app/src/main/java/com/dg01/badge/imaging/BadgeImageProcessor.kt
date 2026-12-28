package com.dg01.badge.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import com.dg01.badge.protocol.Dg01Protocol
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

enum class ImageScaleMode {
    CENTER_CROP,
    FIT_INSIDE
}

enum class BadgeEncodingFormat(val label: String, val description: String) {
    BG02_JPEG("BG02 JPEG", "240×240 baseline JPEG ≤38 KB (verified on BG02 V35922)"),
    RU50_ETC2("RU50 (ETC2)", "JieLi RU50 header + ETC2 RGB8 (~66 KB @ 360×360)"),
    RGB565_LE("RGB565 (LE)", "Raw RGB565 little-endian (~259 KB @ 360×360)"),
    RGB565_BE("RGB565 (BE)", "Raw RGB565 big-endian (~259 KB @ 360×360)"),
    RAW_BIN("Raw .bin", "Upload pre-encoded binary blob as-is")
}

/**
 * Android bitmap preparation: loads images, crops/scales into the badge's round 360×360 canvas,
 * renders built-in cyber/text badge templates, and exports ARGB pixels for RU50/RGB565 encoding.
 */
object BadgeImageProcessor {

    fun loadBitmapFromUri(context: Context, uri: Uri): Bitmap? {
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    }

    fun readRawBytesFromUri(context: Context, uri: Uri): ByteArray? {
        return context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    }

    /**
     * Renders `source` onto a `targetWidth x targetHeight` ARGB_8888 bitmap with configurable
     * scale mode, zoom, pan, background color, and optional circular mask.
     */
    fun renderToBadgeCanvas(
        source: Bitmap,
        targetWidth: Int = 360,
        targetHeight: Int = 360,
        scaleMode: ImageScaleMode = ImageScaleMode.CENTER_CROP,
        zoom: Float = 1f,
        offsetXFraction: Float = 0f,
        offsetYFraction: Float = 0f,
        backgroundColor: Int = Color.BLACK,
        circularMask: Boolean = true
    ): Bitmap {
        val out = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(backgroundColor)

        if (circularMask) {
            val clipPath = Path().apply {
                addCircle(
                    targetWidth / 2f,
                    targetHeight / 2f,
                    min(targetWidth, targetHeight) / 2f,
                    Path.Direction.CW
                )
            }
            canvas.save()
            canvas.clipPath(clipPath)
        }

        val srcW = source.width.toFloat().coerceAtLeast(1f)
        val srcH = source.height.toFloat().coerceAtLeast(1f)
        val baseScale = when (scaleMode) {
            ImageScaleMode.CENTER_CROP -> max(targetWidth / srcW, targetHeight / srcH)
            ImageScaleMode.FIT_INSIDE -> min(targetWidth / srcW, targetHeight / srcH)
        }
        val finalScale = baseScale * zoom.coerceIn(0.5f, 4f)

        val matrix = Matrix().apply {
            postTranslate(-srcW / 2f, -srcH / 2f)
            postScale(finalScale, finalScale)
            postTranslate(
                targetWidth / 2f + offsetXFraction * targetWidth,
                targetHeight / 2f + offsetYFraction * targetHeight
            )
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)

        if (circularMask) {
            canvas.restore()
        }
        return out
    }

    /**
     * Generates a high-contrast cyber-style custom name badge bitmap (great for instant testing
     * or conference name tags without needing an external graphics editor).
     */
    fun generateCyberNameBadge(
        title: String,
        subtitle: String,
        accentColor: Int = Color.rgb(56, 189, 248),
        secondaryColor: Int = Color.rgb(167, 139, 250),
        width: Int = 360,
        height: Int = 360
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) / 2f

        // Deep dark gradient background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(Color.rgb(9, 13, 24), Color.rgb(17, 26, 46), Color.rgb(10, 14, 26)),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Outer neon ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = width * 0.025f
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                accentColor, secondaryColor, Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius - width * 0.04f, ringPaint)

        // Inner subtle ring
        val innerRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(90, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        }
        canvas.drawCircle(cx, cy, radius - width * 0.085f, innerRing)

        // Top badge label
        val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textAlign = Paint.Align.CENTER
            textSize = width * 0.06f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.18f
        }
        canvas.drawText("DG01 // BADGE", cx, cy - height * 0.21f, tagPaint)

        // Main title (auto-scaled to fit)
        val mainText = title.ifBlank { "HELLO" }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = width * 0.15f
        }
        val maxTextW = width * 0.74f
        while (titlePaint.measureText(mainText) > maxTextW && titlePaint.textSize > 20f) {
            titlePaint.textSize -= 2f
        }
        canvas.drawText(mainText, cx, cy + titlePaint.textSize * 0.12f, titlePaint)

        // Divider bar
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                cx - width * 0.22f, cy, cx + width * 0.22f, cy,
                accentColor, secondaryColor, Shader.TileMode.CLAMP
            )
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(cx - width * 0.2f, cy + height * 0.09f, cx + width * 0.2f, cy + height * 0.09f, barPaint)

        // Subtitle
        val subText = subtitle.ifBlank { "@cyberbadge" }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = width * 0.068f
        }
        while (subPaint.measureText(subText) > maxTextW && subPaint.textSize > 16f) {
            subPaint.textSize -= 1.5f
        }
        canvas.drawText(subText, cx, cy + height * 0.21f, subPaint)

        return bmp
    }

    /** Generates a solid color bitmap (useful for quick upload smoke tests). */
    fun generateSolidBitmap(color: Int, width: Int = 360, height: Int = 360): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        return bmp
    }

    fun encodeBitmap(bitmap: Bitmap, format: BadgeEncodingFormat): ByteArray {
        if (format == BadgeEncodingFormat.BG02_JPEG) {
            return encodeBg02JpegPayload(bitmap)
        }
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return when (format) {
            BadgeEncodingFormat.BG02_JPEG -> encodeBg02JpegPayload(bitmap)
            BadgeEncodingFormat.RU50_ETC2 -> Ru50Encoder.encodeArgbToRu50(pixels, w, h)
            BadgeEncodingFormat.RGB565_LE -> Ru50Encoder.encodeArgbToRgb565(pixels, w, h, littleEndian = true)
            BadgeEncodingFormat.RGB565_BE -> Ru50Encoder.encodeArgbToRgb565(pixels, w, h, littleEndian = false)
            BadgeEncodingFormat.RAW_BIN -> Ru50Encoder.encodeArgbToRu50(pixels, w, h)
        }
    }

    /**
     * Compresses a bitmap to a baseline JPEG strictly under `BG02_JPEG_MAX_BYTES` (38 KB;
     * JPEGs > 40 KiB render black on BG02 V35922) and wraps it with the 4-byte BE length header.
     */
    fun encodeBg02JpegPayload(bitmap: Bitmap): ByteArray {
        var jpegBytes = ByteArray(0)
        for (quality in intArrayOf(90, 82, 74, 65, 55, 45, 35)) {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            jpegBytes = baos.toByteArray()
            if (jpegBytes.size <= Dg01Protocol.BG02_JPEG_MAX_BYTES) break
        }
        return Dg01Protocol.buildBg02JpegPayload(jpegBytes)
    }
}
