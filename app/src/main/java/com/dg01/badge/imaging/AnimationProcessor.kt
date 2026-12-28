package com.dg01.badge.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.dg01.badge.protocol.Dg01Protocol
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class CyberAnimStyle(val label: String) {
    NEON_RING("Spinning Ring"),
    PULSE_HALO("Pulse Halo"),
    RAINBOW_CYCLE("Rainbow Ring")
}

data class EncodedAnimationResult(
    val aviBytes: ByteArray,
    val wirePayload: ByteArray,
    val frameCount: Int,
    val fps: Int,
    val jpegQuality: Int
)

/**
 * Extracts animation frames from GIFs, videos (MP4/WebM/MOV), or procedural cyber badge loops
 * and encodes them into an MJPEG AVI payload sized to fit badge flash storage.
 */
object AnimationProcessor {

    /**
     * Generates a seamless looping procedural cyber badge animation (`frameCount` frames).
     */
    fun generateCyberAnimationFrames(
        title: String,
        subtitle: String,
        animStyle: CyberAnimStyle,
        accentColor: Int,
        width: Int = 240,
        height: Int = 240,
        frameCount: Int = 16
    ): List<Bitmap> {
        val frames = ArrayList<Bitmap>(frameCount)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) / 2f

        for (i in 0 until frameCount) {
            val phase = i.toFloat() / frameCount.toFloat() // 0..1
            val angleDeg = phase * 360f
            val pulse = (0.5f + 0.5f * sin(phase * 2.0 * PI).toFloat())

            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)

            // Deep dark background
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(Color.rgb(8, 12, 22), Color.rgb(16, 24, 44), Color.rgb(8, 12, 22)),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            val secondary = Color.rgb(167, 139, 250)

            when (animStyle) {
                CyberAnimStyle.NEON_RING -> {
                    // Rotating sweep neon ring
                    canvas.save()
                    canvas.rotate(angleDeg, cx, cy)
                    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = width * 0.042f
                        shader = SweepGradient(
                            cx, cy,
                            intArrayOf(accentColor, secondary, Color.rgb(12, 20, 38), accentColor),
                            floatArrayOf(0f, 0.35f, 0.7f, 1f)
                        )
                    }
                    canvas.drawCircle(cx, cy, radius - width * 0.05f, ringPaint)
                    canvas.restore()

                    // Orbiting bright dot
                    val rad = Math.toRadians(angleDeg.toDouble())
                    val orbitR = radius - width * 0.05f
                    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                    canvas.drawCircle(
                        cx + (orbitR * cos(rad)).toFloat(),
                        cy + (orbitR * sin(rad)).toFloat(),
                        width * 0.025f,
                        dotPaint
                    )
                }

                CyberAnimStyle.PULSE_HALO -> {
                    // Expanding concentric pulse rings
                    for (ringIdx in 0..2) {
                        val p = (phase + ringIdx / 3f) % 1f
                        val r = radius * (0.55f + 0.42f * p)
                        val alpha = ((1f - p) * 220f).toInt().coerceIn(0, 255)
                        val pPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = width * (0.015f + 0.02f * (1f - p))
                            color = Color.argb(alpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                        }
                        canvas.drawCircle(cx, cy, r, pPaint)
                    }
                    // Static outer rim
                    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = width * 0.025f
                        color = accentColor
                    }
                    canvas.drawCircle(cx, cy, radius - width * 0.035f, rim)
                }

                CyberAnimStyle.RAINBOW_CYCLE -> {
                    val hsvColors = IntArray(7) { idx ->
                        val hue = (angleDeg + idx * 60f) % 360f
                        Color.HSVToColor(floatArrayOf(hue, 0.9f, 1f))
                    }
                    val rainbowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = width * 0.048f
                        shader = SweepGradient(cx, cy, hsvColors, null)
                    }
                    canvas.drawCircle(cx, cy, radius - width * 0.05f, rainbowPaint)

                    // Subtle pulsing inner ring
                    val innerHue = (angleDeg + 180f) % 360f
                    val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 2.5f
                        color = Color.HSVToColor(140, floatArrayOf(innerHue, 0.8f, 1f))
                    }
                    canvas.drawCircle(cx, cy, radius - width * 0.11f, innerPaint)
                }
            }

            // Animated horizontal scanline accent
            val scanY = height * (0.15f + 0.70f * phase)
            val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(40, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                strokeWidth = 2f
            }
            canvas.drawLine(0f, scanY, width.toFloat(), scanY, scanPaint)

            // Header label
            val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (animStyle == CyberAnimStyle.RAINBOW_CYCLE) {
                    Color.HSVToColor(floatArrayOf(angleDeg % 360f, 0.7f, 1f))
                } else {
                    accentColor
                }
                textAlign = Paint.Align.CENTER
                textSize = width * 0.058f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                letterSpacing = 0.16f
            }
            canvas.drawText("LIVE // BADGE", cx, cy - height * 0.21f, tagPaint)

            // Main title
            val mainText = title.ifBlank { "HELLO" }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textSize = width * (0.145f + 0.01f * pulse)
            }
            val maxTextW = width * 0.72f
            while (titlePaint.measureText(mainText) > maxTextW && titlePaint.textSize > 18f) {
                titlePaint.textSize -= 2f
            }
            canvas.drawText(mainText, cx, cy + titlePaint.textSize * 0.12f, titlePaint)

            // Animated progress bar accent
            val barHalfW = width * (0.14f + 0.08f * pulse)
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                strokeWidth = 3.5f
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(cx - barHalfW, cy + height * 0.095f, cx + barHalfW, cy + height * 0.095f, barPaint)

            // Subtitle
            val subText = subtitle.ifBlank { "@cyberbadge" }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(203, 213, 225)
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                textSize = width * 0.066f
            }
            while (subPaint.measureText(subText) > maxTextW && subPaint.textSize > 14f) {
                subPaint.textSize -= 1.5f
            }
            canvas.drawText(subText, cx, cy + height * 0.21f, subPaint)

            frames += bmp
        }
        return frames
    }

    /**
     * Extracts frames from a GIF or video Uri (MP4, WebM, MOV, GIF) scaled/cropped to `width x height`.
     */
    fun extractFramesFromUri(
        context: Context,
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int,
        fps: Int = 6,
        maxDurationSec: Float = 4f,
        scaleMode: ImageScaleMode = ImageScaleMode.CENTER_CROP
    ): List<Bitmap> {
        val mime = context.contentResolver.getType(uri)?.lowercase() ?: ""
        val isGif = mime.contains("gif") || uri.toString().lowercase().endsWith(".gif")
        return if (isGif) {
            extractGifFrames(context, uri, targetWidth, targetHeight, fps, maxDurationSec, scaleMode)
        } else {
            extractVideoFrames(context, uri, targetWidth, targetHeight, fps, maxDurationSec, scaleMode)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractGifFrames(
        context: Context,
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int,
        fps: Int,
        maxDurationSec: Float,
        scaleMode: ImageScaleMode
    ): List<Bitmap> {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return emptyList()
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return emptyList()
        val mw = movie.width().coerceAtLeast(1)
        val mh = movie.height().coerceAtLeast(1)
        val durationMs = movie.duration().takeIf { it > 0 } ?: 2000
        val clipMs = minOf(durationMs, (maxDurationSec * 1000f).toInt()).coerceAtLeast(200)
        val count = ((clipMs / 1000f) * fps).toInt().coerceIn(2, 40)

        val scratch = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val scratchCanvas = Canvas(scratch)
        val out = ArrayList<Bitmap>(count)

        for (i in 0 until count) {
            val tMs = ((i.toLong() * clipMs) / count).toInt()
            scratch.eraseColor(Color.BLACK)
            movie.setTime(tMs)
            movie.draw(scratchCanvas, 0f, 0f)
            out += BadgeImageProcessor.renderToBadgeCanvas(
                source = scratch,
                targetWidth = targetWidth,
                targetHeight = targetHeight,
                scaleMode = scaleMode,
                circularMask = true
            )
        }
        scratch.recycle()
        return out
    }

    private fun extractVideoFrames(
        context: Context,
        uri: Uri,
        targetWidth: Int,
        targetHeight: Int,
        fps: Int,
        maxDurationSec: Float,
        scaleMode: ImageScaleMode
    ): List<Bitmap> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(200L) ?: 3000L
            val clipMs = minOf(durMs, (maxDurationSec * 1000f).toLong()).coerceAtLeast(200L)
            val count = ((clipMs / 1000f) * fps).toInt().coerceIn(2, 40)
            val out = ArrayList<Bitmap>(count)
            for (i in 0 until count) {
                val timeUs = (i * clipMs * 1000L) / count
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                out += BadgeImageProcessor.renderToBadgeCanvas(
                    source = raw,
                    targetWidth = targetWidth,
                    targetHeight = targetHeight,
                    scaleMode = scaleMode,
                    circularMask = true
                )
                raw.recycle()
            }
            out
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Encodes `frames` into a BG02/DG01 MJPEG AVI payload, automatically stepping JPEG quality
     * down so every frame is <= 38 KiB and total AVI size fits within `maxTotalBytes`.
     */
    fun encodeFramesToBg02Avi(
        frames: List<Bitmap>,
        fps: Int,
        maxTotalBytes: Int = 360_000
    ): EncodedAnimationResult {
        require(frames.isNotEmpty()) { "No animation frames to encode" }
        val w = frames.first().width
        val h = frames.first().height
        var chosenAvi = ByteArray(0)
        var chosenQuality = 75

        for (quality in intArrayOf(78, 66, 55, 45, 36, 28, 22)) {
            val jpegs = frames.map { bmp ->
                val baos = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                baos.toByteArray()
            }
            val maxSingleFrame = jpegs.maxOf { it.size }
            val avi = AviEncoder.buildMjpegAvi(jpegs, w, h, fps)
            chosenAvi = avi
            chosenQuality = quality
            if (maxSingleFrame <= Dg01Protocol.BG02_JPEG_MAX_BYTES && avi.size <= maxTotalBytes) {
                break
            }
        }

        val wirePayload = Dg01Protocol.buildBg02JpegPayload(chosenAvi)
        return EncodedAnimationResult(
            aviBytes = chosenAvi,
            wirePayload = wirePayload,
            frameCount = frames.size,
            fps = fps,
            jpegQuality = chosenQuality
        )
    }
}
