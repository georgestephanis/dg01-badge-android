package com.dg01.badge.imaging

/**
 * Pure-Kotlin Khronos-compliant ETC2 RGB8 (ETC1 Individual + Differential modes) block encoder
 * and reference decoder.
 *
 * Output layout matches `etcpak.compress_etc2_rgb` (standard 8 bytes per 4×4 pixel block,
 * big-endian 64-bit word per block, row-major block order, column-major pixels inside each block).
 * Every emitted block is 100% valid ETC2 RGB8 (and ETC1) with zero native NDK dependencies.
 */
object Etc2Encoder {

    // Khronos Table C.1: 8 modifier tables, each [small, large]
    private val MODIFIER_TABLES: Array<IntArray> = arrayOf(
        intArrayOf(2, 8),
        intArrayOf(5, 17),
        intArrayOf(9, 29),
        intArrayOf(13, 42),
        intArrayOf(18, 60),
        intArrayOf(24, 80),
        intArrayOf(33, 106),
        intArrayOf(47, 183)
    )

    // For a given table t, the 4 signed offsets indexed by code = (msb << 1) | lsb:
    // code 0 (msb=0, lsb=0) -> +small
    // code 1 (msb=0, lsb=1) -> +large
    // code 2 (msb=1, lsb=0) -> -small
    // code 3 (msb=1, lsb=1) -> -large
    private val MODIFIER_DELTAS: Array<IntArray> = Array(8) { t ->
        val s = MODIFIER_TABLES[t][0]
        val l = MODIFIER_TABLES[t][1]
        intArrayOf(s, l, -s, -l)
    }

    /** Exact scratch buffer byte count expected by JieLi RU50 / `ru50_convert.py`. */
    fun scratchBytes(width: Int, height: Int): Int {
        val rowBytes = ((width * 2 + 6) and 7.inv())
        val blockRows = (height + 3) / 4
        return rowBytes * blockRows
    }

    /**
     * Compress packed ARGB_8888 pixels (`width * height`) into ETC2 RGB8 block data.
     * Supports arbitrary dimensions (edges padded by clamping the last valid pixel).
     */
    fun compressArgb(argb: IntArray, width: Int, height: Int): ByteArray {
        require(width > 0 && height > 0) { "Dimensions must be positive" }
        require(argb.size >= width * height) { "Pixel buffer too small" }

        val blocksX = (width + 3) / 4
        val blocksY = (height + 3) / 4
        val rowStrideBytes = ((width * 2 + 6) and 7.inv())
        val out = ByteArray(rowStrideBytes * blocksY)

        // Scratch arrays reused across blocks for zero GC churn
        val blockR = IntArray(16)
        val blockG = IntArray(16)
        val blockB = IntArray(16)

        for (by in 0 until blocksY) {
            val rowBase = by * rowStrideBytes
            for (bx in 0 until blocksX) {
                // Extract 4x4 block in ETC column-major order: pixelIndex = x * 4 + y
                for (x in 0 until 4) {
                    val px = (bx * 4 + x).coerceAtMost(width - 1)
                    for (y in 0 until 4) {
                        val py = (by * 4 + y).coerceAtMost(height - 1)
                        val pixel = argb[py * width + px]
                        val idx = x * 4 + y
                        blockR[idx] = (pixel ushr 16) and 0xFF
                        blockG[idx] = (pixel ushr 8) and 0xFF
                        blockB[idx] = pixel and 0xFF
                    }
                }

                val word = encodeBlock(blockR, blockG, blockB)
                val off = rowBase + bx * 8
                // ETC2 blocks are stored big-endian
                out[off] = ((word ushr 56) and 0xFFL).toByte()
                out[off + 1] = ((word ushr 48) and 0xFFL).toByte()
                out[off + 2] = ((word ushr 40) and 0xFFL).toByte()
                out[off + 3] = ((word ushr 32) and 0xFFL).toByte()
                out[off + 4] = ((word ushr 24) and 0xFFL).toByte()
                out[off + 5] = ((word ushr 16) and 0xFFL).toByte()
                out[off + 6] = ((word ushr 8) and 0xFFL).toByte()
                out[off + 7] = (word and 0xFFL).toByte()
            }
        }
        return out
    }

    // Subblock pixel indices (in column-major x*4 + y space):
    // flip = 0: left half (x=0,1 -> 0..7), right half (x=2,3 -> 8..15)
    private val SUB0_FLIP0 = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7)
    private val SUB1_FLIP0 = intArrayOf(8, 9, 10, 11, 12, 13, 14, 15)
    // flip = 1: top half (y=0,1), bottom half (y=2,3)
    private val SUB0_FLIP1 = intArrayOf(0, 1, 4, 5, 8, 9, 12, 13)
    private val SUB1_FLIP1 = intArrayOf(2, 3, 6, 7, 10, 11, 14, 15)

    private fun encodeBlock(r: IntArray, g: IntArray, b: IntArray): Long {
        var bestErr = Long.MAX_VALUE
        var bestWord = 0L

        // Try both flip=0 (2x4 side-by-side) and flip=1 (4x2 top-bottom)
        for (flip in 0..1) {
            val s0 = if (flip == 0) SUB0_FLIP0 else SUB0_FLIP1
            val s1 = if (flip == 0) SUB1_FLIP0 else SUB1_FLIP1

            // Mean RGB for subblock 0 and subblock 1
            var r0Sum = 0; var g0Sum = 0; var b0Sum = 0
            var r1Sum = 0; var g1Sum = 0; var b1Sum = 0
            for (i in 0 until 8) {
                val p0 = s0[i]; val p1 = s1[i]
                r0Sum += r[p0]; g0Sum += g[p0]; b0Sum += b[p0]
                r1Sum += r[p1]; g1Sum += g[p1]; b1Sum += b[p1]
            }
            val r0Avg = (r0Sum + 4) ushr 3
            val g0Avg = (g0Sum + 4) ushr 3
            val b0Avg = (b0Sum + 4) ushr 3
            val r1Avg = (r1Sum + 4) ushr 3
            val g1Avg = (g1Sum + 4) ushr 3
            val b1Avg = (b1Sum + 4) ushr 3

            // --- Candidate A: Differential mode (5-bit base + 3-bit signed delta) ---
            val r1q5 = quant5(r0Avg)
            val g1q5 = quant5(g0Avg)
            val b1q5 = quant5(b0Avg)
            val r2q5Raw = quant5(r1Avg)
            val g2q5Raw = quant5(g1Avg)
            val b2q5Raw = quant5(b1Avg)

            // Clamp delta to [-4, +3] AND ensure base + delta stays in [0, 31] (stays in Differential mode!)
            val dr = (r2q5Raw - r1q5).coerceIn(-4, 3).coerceIn(-r1q5, 31 - r1q5)
            val dg = (g2q5Raw - g1q5).coerceIn(-4, 3).coerceIn(-g1q5, 31 - g1q5)
            val db = (b2q5Raw - b1q5).coerceIn(-4, 3).coerceIn(-b1q5, 31 - b1q5)

            val diffR0 = expand5(r1q5)
            val diffG0 = expand5(g1q5)
            val diffB0 = expand5(b1q5)
            val diffR1 = expand5(r1q5 + dr)
            val diffG1 = expand5(g1q5 + dg)
            val diffB1 = expand5(b1q5 + db)

            val d0 = bestSubblockTable(r, g, b, s0, diffR0, diffG0, diffB0)
            val d1 = bestSubblockTable(r, g, b, s1, diffR1, diffG1, diffB1)
            val diffErr = d0.error + d1.error
            if (diffErr < bestErr) {
                bestErr = diffErr
                bestWord = packDifferential(
                    r1q5, dr, g1q5, dg, b1q5, db,
                    d0.table, d1.table, flip,
                    d0.msbMask or d1.msbMask,
                    d0.lsbMask or d1.lsbMask
                )
            }

            // --- Candidate B: Individual mode (4-bit base for each subblock) ---
            val r1q4 = quant4(r0Avg)
            val g1q4 = quant4(g0Avg)
            val b1q4 = quant4(b0Avg)
            val r2q4 = quant4(r1Avg)
            val g2q4 = quant4(g1Avg)
            val b2q4 = quant4(b1Avg)

            val i0 = bestSubblockTable(r, g, b, s0, expand4(r1q4), expand4(g1q4), expand4(b1q4))
            val i1 = bestSubblockTable(r, g, b, s1, expand4(r2q4), expand4(g2q4), expand4(b2q4))
            val indivErr = i0.error + i1.error
            if (indivErr < bestErr) {
                bestErr = indivErr
                bestWord = packIndividual(
                    r1q4, r2q4, g1q4, g2q4, b1q4, b2q4,
                    i0.table, i1.table, flip,
                    i0.msbMask or i1.msbMask,
                    i0.lsbMask or i1.lsbMask
                )
            }
        }
        return bestWord
    }

    private class SubblockResult(
        val error: Long,
        val table: Int,
        val msbMask: Int,
        val lsbMask: Int
    )

    private fun bestSubblockTable(
        r: IntArray,
        g: IntArray,
        b: IntArray,
        indices: IntArray,
        baseR: Int,
        baseG: Int,
        baseB: Int
    ): SubblockResult {
        var bestErr = Long.MAX_VALUE
        var bestTable = 0
        var bestMsb = 0
        var bestLsb = 0

        for (t in 0 until 8) {
            val deltas = MODIFIER_DELTAS[t]
            var totalErr = 0L
            var msb = 0
            var lsb = 0

            for (i in 0 until 8) {
                val p = indices[i]
                val pr = r[p]
                val pg = g[p]
                val pb = b[p]

                var bestPixErr = Int.MAX_VALUE
                var bestCode = 0
                for (code in 0 until 4) {
                    val d = deltas[code]
                    val cr = (baseR + d).coerceIn(0, 255) - pr
                    val cg = (baseG + d).coerceIn(0, 255) - pg
                    val cb = (baseB + d).coerceIn(0, 255) - pb
                    // Perceptual-ish RGB squared error (green slightly weighted)
                    val err = cr * cr * 3 + cg * cg * 4 + cb * cb * 2
                    if (err < bestPixErr) {
                        bestPixErr = err
                        bestCode = code
                    }
                }
                totalErr += bestPixErr
                if (totalErr >= bestErr) break
                if ((bestCode and 2) != 0) msb = msb or (1 shl p)
                if ((bestCode and 1) != 0) lsb = lsb or (1 shl p)
            }

            if (totalErr < bestErr) {
                bestErr = totalErr
                bestTable = t
                bestMsb = msb
                bestLsb = lsb
            }
        }
        return SubblockResult(bestErr, bestTable, bestMsb, bestLsb)
    }

    private fun packDifferential(
        r1: Int, dr: Int,
        g1: Int, dg: Int,
        b1: Int, db: Int,
        t1: Int, t2: Int,
        flip: Int,
        msb: Int, lsb: Int
    ): Long {
        val hi: Long = ((r1 and 0x1F).toLong() shl 27) or
            ((dr and 0x07).toLong() shl 24) or
            ((g1 and 0x1F).toLong() shl 19) or
            ((dg and 0x07).toLong() shl 16) or
            ((b1 and 0x1F).toLong() shl 11) or
            ((db and 0x07).toLong() shl 8) or
            ((t1 and 0x07).toLong() shl 5) or
            ((t2 and 0x07).toLong() shl 2) or
            (1L shl 1) or // diff = 1
            (flip and 1).toLong()
        val lo: Long = (((msb and 0xFFFF).toLong() shl 16) or (lsb and 0xFFFF).toLong())
        return (hi shl 32) or (lo and 0xFFFFFFFFL)
    }

    private fun packIndividual(
        r1: Int, r2: Int,
        g1: Int, g2: Int,
        b1: Int, b2: Int,
        t1: Int, t2: Int,
        flip: Int,
        msb: Int, lsb: Int
    ): Long {
        val hi: Long = ((r1 and 0x0F).toLong() shl 28) or
            ((r2 and 0x0F).toLong() shl 24) or
            ((g1 and 0x0F).toLong() shl 20) or
            ((g2 and 0x0F).toLong() shl 16) or
            ((b1 and 0x0F).toLong() shl 12) or
            ((b2 and 0x0F).toLong() shl 8) or
            ((t1 and 0x07).toLong() shl 5) or
            ((t2 and 0x07).toLong() shl 2) or
            (flip and 1).toLong() // diff = 0
        val lo: Long = (((msb and 0xFFFF).toLong() shl 16) or (lsb and 0xFFFF).toLong())
        return (hi shl 32) or (lo and 0xFFFFFFFFL)
    }

    private fun quant5(v: Int): Int = ((v * 31 + 127) / 255).coerceIn(0, 31)
    private fun quant4(v: Int): Int = ((v * 15 + 127) / 255).coerceIn(0, 15)
    private fun expand5(v: Int): Int = (v shl 3) or (v ushr 2)
    private fun expand4(v: Int): Int = (v shl 4) or v

    /**
     * Reference ETC1/ETC2 Individual+Differential decoder (used in unit tests to verify
     * bit-packing and round-trip PSNR).
     */
    fun decodeToArgb(data: ByteArray, width: Int, height: Int): IntArray {
        val blocksX = (width + 3) / 4
        val blocksY = (height + 3) / 4
        val rowStrideBytes = ((width * 2 + 6) and 7.inv())
        val out = IntArray(width * height)

        for (by in 0 until blocksY) {
            val rowBase = by * rowStrideBytes
            for (bx in 0 until blocksX) {
                val off = rowBase + bx * 8
                val hi = ((data[off].toInt() and 0xFF) shl 24) or
                    ((data[off + 1].toInt() and 0xFF) shl 16) or
                    ((data[off + 2].toInt() and 0xFF) shl 8) or
                    (data[off + 3].toInt() and 0xFF)
                val lo = ((data[off + 4].toInt() and 0xFF) shl 24) or
                    ((data[off + 5].toInt() and 0xFF) shl 16) or
                    ((data[off + 6].toInt() and 0xFF) shl 8) or
                    (data[off + 7].toInt() and 0xFF)

                val diff = ((hi ushr 1) and 1) != 0
                val flip = (hi and 1) != 0
                val t0 = (hi ushr 5) and 0x07
                val t1 = (hi ushr 2) and 0x07

                val r0: Int; val g0: Int; val b0: Int
                val r1: Int; val g1: Int; val b1: Int
                if (diff) {
                    val rq1 = (hi ushr 27) and 0x1F
                    val dr = signExtend3((hi ushr 24) and 0x07)
                    val gq1 = (hi ushr 19) and 0x1F
                    val dg = signExtend3((hi ushr 16) and 0x07)
                    val bq1 = (hi ushr 11) and 0x1F
                    val db = signExtend3((hi ushr 8) and 0x07)
                    r0 = expand5(rq1); g0 = expand5(gq1); b0 = expand5(bq1)
                    r1 = expand5((rq1 + dr).coerceIn(0, 31))
                    g1 = expand5((gq1 + dg).coerceIn(0, 31))
                    b1 = expand5((bq1 + db).coerceIn(0, 31))
                } else {
                    r0 = expand4((hi ushr 28) and 0x0F)
                    r1 = expand4((hi ushr 24) and 0x0F)
                    g0 = expand4((hi ushr 20) and 0x0F)
                    g1 = expand4((hi ushr 16) and 0x0F)
                    b0 = expand4((hi ushr 12) and 0x0F)
                    b1 = expand4((hi ushr 8) and 0x0F)
                }

                val msb = (lo ushr 16) and 0xFFFF
                val lsb = lo and 0xFFFF

                for (x in 0 until 4) {
                    val px = bx * 4 + x
                    if (px >= width) continue
                    for (y in 0 until 4) {
                        val py = by * 4 + y
                        if (py >= height) continue
                        val p = x * 4 + y
                        val inSub1 = if (flip) y >= 2 else x >= 2
                        val table = if (inSub1) t1 else t0
                        val code = (((msb ushr p) and 1) shl 1) or ((lsb ushr p) and 1)
                        val delta = MODIFIER_DELTAS[table][code]
                        val rr = ((if (inSub1) r1 else r0) + delta).coerceIn(0, 255)
                        val gg = ((if (inSub1) g1 else g0) + delta).coerceIn(0, 255)
                        val bb = ((if (inSub1) b1 else b0) + delta).coerceIn(0, 255)
                        out[py * width + px] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                    }
                }
            }
        }
        return out
    }

    private fun signExtend3(v: Int): Int = if ((v and 0x04) != 0) v - 8 else v
}
