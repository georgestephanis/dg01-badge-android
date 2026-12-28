package com.dg01.badge.imaging

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin RIFF/AVI MJPEG container builder for BG02 / DG01 / SuperBand badge animations.
 *
 * Produces a standard `RIFF` / `AVI ` container (`hdrl` -> `avih` + `strl`/`vids`/`MJPG`,
 * `movi` -> `00dc` JPEG frames with 2-byte alignment padding, `idx1` index) verified against
 * BG02 (`V35922`) and `usokawa/web-badge-studio`.
 */
object AviEncoder {

    /**
     * Builds an MJPEG AVI file from a non-empty list of baseline JPEG frames.
     * All frames should share `width x height` (e.g., 240×240 for BG02 or 360×360 for DG01).
     */
    fun buildMjpegAvi(
        jpegFrames: List<ByteArray>,
        width: Int,
        height: Int,
        fps: Int
    ): ByteArray {
        require(jpegFrames.isNotEmpty()) { "At least one JPEG frame is required" }
        require(width > 0 && height > 0) { "Dimensions must be positive" }
        val clampedFps = fps.coerceIn(1, 30)

        val paddedSizes = jpegFrames.map { it.size + (it.size and 1) }
        val moviDataBytes = paddedSizes.sum()
        val maxFrameSize = paddedSizes.max()
        val totalCapacity = 232 + moviDataBytes + jpegFrames.size * 24

        val out = ByteArray(totalCapacity)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        fun writeFourCc(tag: String) {
            for (i in 0 until 4) bb.put(tag[i].code.toByte())
        }

        val usecPerFrame = (1_000_000.0 / clampedFps).toInt()
        val scale = 1000
        val rate = clampedFps * scale
        val maxByteRate = maxFrameSize * clampedFps

        // RIFF header
        writeFourCc("RIFF")
        val riffSizePos = bb.position()
        bb.putInt(0) // patched at end
        writeFourCc("AVI ")

        // LIST hdrl
        writeFourCc("LIST")
        val hdrlSizePos = bb.position()
        bb.putInt(0) // patched later
        writeFourCc("hdrl")

        // avih (Main AVI header, 56 bytes)
        writeFourCc("avih")
        bb.putInt(56)
        bb.putInt(usecPerFrame)
        bb.putInt(maxByteRate)
        bb.putInt(0) // paddingGranularity
        bb.putInt(0x0910) // AVIF_HASINDEX | AVIF_ISINTERLEAVED | AVIF_TRUSTCKTYPE
        bb.putInt(jpegFrames.size)
        bb.putInt(0) // initialFrames
        bb.putInt(1) // streams (video only)
        bb.putInt(maxFrameSize)
        bb.putInt(width)
        bb.putInt(height)
        bb.putInt(0); bb.putInt(0); bb.putInt(0); bb.putInt(0) // reserved[4]

        // LIST strl
        writeFourCc("LIST")
        val strlSizePos = bb.position()
        bb.putInt(0)
        writeFourCc("strl")

        // strh (Stream header, 56 bytes)
        writeFourCc("strh")
        bb.putInt(56)
        writeFourCc("vids")
        writeFourCc("MJPG")
        bb.putInt(0) // flags
        bb.putShort(0) // priority
        bb.putShort(0) // language
        bb.putInt(0) // initialFrames
        bb.putInt(scale)
        bb.putInt(rate)
        bb.putInt(0) // start
        bb.putInt(jpegFrames.size) // length
        bb.putInt(maxFrameSize) // suggestedBufferSize
        bb.putInt(-1) // quality (0xFFFFFFFF)
        bb.putInt(0) // sampleSize
        bb.putShort(0); bb.putShort(0) // rcFrame left, top
        bb.putShort(width.toShort()); bb.putShort(height.toShort()) // right, bottom

        // strf (BITMAPINFOHEADER, 40 bytes)
        writeFourCc("strf")
        bb.putInt(40)
        bb.putInt(40) // biSize
        bb.putInt(width)
        bb.putInt(height)
        bb.putShort(1) // biPlanes
        bb.putShort(24) // biBitCount
        writeFourCc("MJPG") // biCompression
        bb.putInt(maxFrameSize) // biSizeImage
        bb.putInt(0); bb.putInt(0); bb.putInt(0); bb.putInt(0)

        bb.putInt(strlSizePos, bb.position() - strlSizePos - 4)
        bb.putInt(hdrlSizePos, bb.position() - hdrlSizePos - 4)

        // LIST movi
        writeFourCc("LIST")
        val moviSizePos = bb.position()
        bb.putInt(0)
        val moviStart = bb.position()
        writeFourCc("movi")

        val offsets = IntArray(jpegFrames.size)
        for (i in jpegFrames.indices) {
            val frame = jpegFrames[i]
            offsets[i] = bb.position() - moviStart
            writeFourCc("00dc")
            bb.putInt(frame.size)
            bb.put(frame)
            if ((frame.size and 1) != 0) bb.put(0)
        }
        bb.putInt(moviSizePos, bb.position() - moviSizePos - 4)

        // idx1
        writeFourCc("idx1")
        bb.putInt(jpegFrames.size * 16)
        for (i in jpegFrames.indices) {
            writeFourCc("00dc")
            bb.putInt(0x10) // AVIIF_KEYFRAME
            bb.putInt(offsets[i])
            bb.putInt(jpegFrames[i].size)
        }

        val finalSize = bb.position()
        bb.putInt(riffSizePos, finalSize - 8)
        return if (finalSize == out.size) out else out.copyOf(finalSize)
    }
}
