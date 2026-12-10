package com.example.browser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-Kotlin digital QR code decoder for extracting otpauth:// 2FA secrets
 * directly from rendered QR PNG/Canvas/WebView bitmaps without external dependencies.
 */
object QrCodeDecoder {

    private data class RsLayout(
        val g1Blocks: Int,
        val g1DataCw: Int,
        val g2Blocks: Int = 0,
        val g2DataCw: Int = 0
    )

    private val ALIGNMENT_CENTERS: Map<Int, IntArray> = mapOf(
        1 to intArrayOf(),
        2 to intArrayOf(6, 18),
        3 to intArrayOf(6, 22),
        4 to intArrayOf(6, 26),
        5 to intArrayOf(6, 30),
        6 to intArrayOf(6, 34),
        7 to intArrayOf(6, 22, 38),
        8 to intArrayOf(6, 24, 42),
        9 to intArrayOf(6, 26, 46),
        10 to intArrayOf(6, 28, 50),
        11 to intArrayOf(6, 30, 54),
        12 to intArrayOf(6, 32, 58)
    )

    // Keyed by (version, ecLevelBits: L=1, M=0, Q=3, H=2)
    private val RS_LAYOUTS: Map<Pair<Int, Int>, RsLayout> = mapOf(
        (1 to 1) to RsLayout(1, 19),
        (1 to 0) to RsLayout(1, 16),
        (1 to 3) to RsLayout(1, 13),
        (1 to 2) to RsLayout(1, 9),

        (2 to 1) to RsLayout(1, 34),
        (2 to 0) to RsLayout(1, 28),
        (2 to 3) to RsLayout(1, 22),
        (2 to 2) to RsLayout(1, 16),

        (3 to 1) to RsLayout(1, 55),
        (3 to 0) to RsLayout(1, 44),
        (3 to 3) to RsLayout(2, 17),
        (3 to 2) to RsLayout(2, 13),

        (4 to 1) to RsLayout(1, 80),
        (4 to 0) to RsLayout(2, 32),
        (4 to 3) to RsLayout(2, 24),
        (4 to 2) to RsLayout(4, 9),

        (5 to 1) to RsLayout(1, 108),
        (5 to 0) to RsLayout(2, 43),
        (5 to 3) to RsLayout(2, 15, 2, 16),
        (5 to 2) to RsLayout(2, 11, 2, 12),

        (6 to 1) to RsLayout(2, 68),
        (6 to 0) to RsLayout(4, 27),
        (6 to 3) to RsLayout(4, 19),
        (6 to 2) to RsLayout(4, 15),

        (7 to 1) to RsLayout(2, 78),
        (7 to 0) to RsLayout(4, 31),
        (7 to 3) to RsLayout(2, 14, 4, 15),
        (7 to 2) to RsLayout(4, 13, 1, 14),

        (8 to 1) to RsLayout(2, 97),
        (8 to 0) to RsLayout(2, 38, 2, 39),
        (8 to 3) to RsLayout(4, 18, 2, 19),
        (8 to 2) to RsLayout(4, 14, 2, 15),

        (9 to 1) to RsLayout(2, 116),
        (9 to 0) to RsLayout(3, 36, 2, 37),
        (9 to 3) to RsLayout(4, 16, 4, 17),
        (9 to 2) to RsLayout(4, 12, 4, 13),

        (10 to 1) to RsLayout(2, 68, 2, 69),
        (10 to 0) to RsLayout(4, 43, 1, 44),
        (10 to 3) to RsLayout(6, 19, 2, 20),
        (10 to 2) to RsLayout(6, 15, 2, 16),

        (11 to 1) to RsLayout(4, 81),
        (11 to 0) to RsLayout(1, 50, 4, 51),
        (11 to 3) to RsLayout(4, 22, 4, 23),
        (11 to 2) to RsLayout(3, 12, 8, 13),

        (12 to 1) to RsLayout(2, 92, 2, 93),
        (12 to 0) to RsLayout(6, 36, 2, 37),
        (12 to 3) to RsLayout(4, 20, 6, 21),
        (12 to 2) to RsLayout(7, 14, 4, 15)
    )

    private val FORMAT_WORDS: IntArray = IntArray(32) { info ->
        var d = info shl 10
        for (bit in 14 downTo 10) {
            if (((d ushr bit) and 1) != 0) {
                d = d xor (0x537 shl (bit - 10))
            }
        }
        ((info shl 10) or d) xor 0x5412
    }

    // Total codewords (data + EC) per QR version 1..12
    private val TOTAL_CODEWORDS: IntArray = intArrayOf(
        0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346, 404, 466
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) {
                x = x xor 0x11D
            }
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun gfDiv(a: Int, b: Int): Int {
        if (b == 0) return 0
        if (a == 0) return 0
        return GF_EXP[(GF_LOG[a] + 255 - GF_LOG[b]) % 255]
    }

    private data class FinderCenter(val x: Double, val y: Double, val mod: Double)

    fun decodeOtpAuthSecretFromDataUrl(dataUrl: String): String {
        val decodedText = decodeFromDataUrl(dataUrl) ?: return ""
        return TotpGenerator.extractSecretFromOtpAuthUri(decodedText)
    }

    fun decodeFromDataUrl(dataUrl: String): String? {
        val commaIdx = dataUrl.indexOf(',')
        if (commaIdx <= 0) return null
        val base64 = dataUrl.substring(commaIdx + 1)
        val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull() ?: return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return try {
            decodeBitmap(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    fun decodeBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 21 || h < 21) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return decodeArgbPixels(pixels, w, h)
    }

    fun decodeArgbPixels(pixels: IntArray, width: Int, height: Int): String? {
        if (width < 21 || height < 21 || pixels.size < width * height) return null
        val lum = IntArray(width * height)
        var minLum = 255
        var maxLum = 0
        for (idx in 0 until width * height) {
            val argb = pixels[idx]
            val a = (argb ushr 24) and 0xFF
            val r = ((argb ushr 16) and 0xFF) * a / 255 + (255 - a)
            val g = ((argb ushr 8) and 0xFF) * a / 255 + (255 - a)
            val b = (argb and 0xFF) * a / 255 + (255 - a)
            val l = (r * 299 + g * 587 + b * 114) / 1000
            lum[idx] = l
            if (l < minLum) minLum = l
            if (l > maxLum) maxLum = l
        }
        val midThresh = ((minLum + maxLum) / 2).coerceIn(60, 210)
        val thresholds = listOf(midThresh, 135, 165, 105).distinct()

        for (thresh in thresholds) {
            val darkNormal = BooleanArray(width * height) { i -> lum[i] < thresh }
            decodeWithBinaryImage(darkNormal, width, height)?.let { return it }
        }
        // Fallback for inverted/dark-mode QR codes
        val darkInverted = BooleanArray(width * height) { i -> lum[i] > midThresh }
        return decodeWithBinaryImage(darkInverted, width, height)
    }

    private fun decodeWithBinaryImage(isDark: BooleanArray, width: Int, height: Int): String? {
        // 1. Try finder-pattern-guided grid sampling first (robust against borders/margins)
        val finders = detectFinderCenters(isDark, width, height)
        if (finders != null) {
            val (tl, tr, bl) = finders
            val avgMod = (tl.mod + tr.mod + bl.mod) / 3.0
            val distX = tr.x - tl.x
            val distY = bl.y - tl.y
            val estN = (((distX + distY) / 2.0) / avgMod).roundToInt() + 7
            val baseV = ((estN - 17 + 2) / 4).coerceIn(1, 12)
            val candidates = listOf(baseV, (baseV - 1).coerceAtLeast(1), (baseV + 1).coerceAtMost(12)).distinct()
            for (v in candidates) {
                val n = 17 + 4 * v
                val modW = distX / (n - 7.0)
                val modH = distY / (n - 7.0)
                if (modW < 1.0 || modH < 1.0) continue
                val startX = tl.x - 3.5 * modW
                val startY = tl.y - 3.5 * modH
                val matrix = sampleMatrixAtOrigin(isDark, width, height, startX, startY, modW, modH, n)
                if (verifyFinderAndTiming(matrix, n)) {
                    val text = decodeBooleanMatrix(matrix, n, v)
                    if (!text.isNullOrBlank()) return text
                }
            }
        }

        // 2. Fallback: bounding box of dark modules
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                if (isDark[rowOff + x]) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        val boxW = maxX - minX + 1
        val boxH = maxY - minY + 1
        if (maxX < minX || maxY < minY || boxW < 21 || boxH < 21) return null

        val measuredMod = estimateModuleSize(isDark, width, minX, minY, maxX, maxY) ?: return null
        val estSize = (boxW.toDouble() / measuredMod).roundToInt()
        val baseVersion = ((estSize - 17 + 2) / 4).coerceIn(1, 12)
        val candidates = listOf(baseVersion, (baseVersion - 1).coerceAtLeast(1), (baseVersion + 1).coerceAtMost(12)).distinct()

        for (v in candidates) {
            val n = 17 + 4 * v
            val matrix = sampleMatrix(isDark, width, minX, minY, boxW, boxH, n)
            if (verifyFinderAndTiming(matrix, n)) {
                val text = decodeBooleanMatrix(matrix, n, v)
                if (!text.isNullOrBlank()) return text
            }
        }
        return null
    }

    private fun detectFinderCenters(
        isDark: BooleanArray,
        width: Int,
        height: Int
    ): Triple<FinderCenter, FinderCenter, FinderCenter>? {
        val found = ArrayList<FinderCenter>()
        val step = (height / 80).coerceAtLeast(1)
        for (y in 0 until height step step) {
            val runs = ArrayList<Int>(32)
            val runStarts = ArrayList<Int>(32)
            var x = 0
            while (x < width && !isDark[y * width + x]) x++
            if (x >= width) continue
            var curDark = true
            var start = x
            var count = 0
            while (x < width) {
                val d = isDark[y * width + x]
                if (d == curDark) {
                    count++
                } else {
                    runs.add(count)
                    runStarts.add(start)
                    curDark = d
                    start = x
                    count = 1
                }
                x++
            }
            if (count > 0) {
                runs.add(count)
                runStarts.add(start)
            }
            var idx = 0
            while (idx + 4 < runs.size) {
                val a = runs[idx]
                val b = runs[idx + 1]
                val c = runs[idx + 2]
                val d = runs[idx + 3]
                val e = runs[idx + 4]
                val total = a + b + c + d + e
                val mod = total / 7.0
                val tol = mod * 0.55
                if (mod >= 1.2 &&
                    abs(a - mod) <= tol &&
                    abs(b - mod) <= tol &&
                    abs(c - 3.0 * mod) <= 1.5 * tol &&
                    abs(d - mod) <= tol &&
                    abs(e - mod) <= tol
                ) {
                    val cx = runStarts[idx] + total / 2.0
                    val cy = refineVerticalCenter(isDark, width, height, cx.roundToInt(), y, mod)
                    if (cy != null) {
                        val merged = found.any { abs(it.x - cx) < mod * 3.0 && abs(it.y - cy) < mod * 3.0 }
                        if (!merged) {
                            found.add(FinderCenter(cx, cy, mod))
                        }
                    }
                }
                idx += 2
            }
        }
        if (found.size < 3) return null
        val tl = found.minByOrNull { it.x + it.y } ?: return null
        val tr = found.filter { it !== tl && it.x > tl.x + tl.mod * 8 && abs(it.y - tl.y) < tl.mod * 6 }
            .maxByOrNull { it.x } ?: return null
        val bl = found.filter { it !== tl && it !== tr && it.y > tl.y + tl.mod * 8 && abs(it.x - tl.x) < tl.mod * 6 }
            .maxByOrNull { it.y } ?: return null
        return Triple(tl, tr, bl)
    }

    private fun refineVerticalCenter(
        isDark: BooleanArray,
        width: Int,
        height: Int,
        cx: Int,
        yHint: Int,
        mod: Double
    ): Double? {
        if (cx !in 0 until width || yHint !in 0 until height) return null
        if (!isDark[yHint * width + cx]) return null
        var topDark = yHint
        while (topDark > 0 && isDark[(topDark - 1) * width + cx]) topDark--
        var botDark = yHint
        while (botDark < height - 1 && isDark[(botDark + 1) * width + cx]) botDark++
        val centerLen = botDark - topDark + 1
        if (centerLen < mod * 1.5 || centerLen > mod * 5.0) return null
        return (topDark + botDark) / 2.0
    }

    private fun sampleMatrixAtOrigin(
        isDark: BooleanArray,
        imgW: Int,
        imgH: Int,
        startX: Double,
        startY: Double,
        modW: Double,
        modH: Double,
        n: Int
    ): Array<BooleanArray> {
        return Array(n) { r ->
            val py = (startY + (r + 0.5) * modH).roundToInt().coerceIn(0, imgH - 1)
            BooleanArray(n) { c ->
                val px = (startX + (c + 0.5) * modW).roundToInt().coerceIn(0, imgW - 1)
                isDark[py * imgW + px]
            }
        }
    }

    private fun estimateModuleSize(
        isDark: BooleanArray,
        width: Int,
        minX: Int,
        minY: Int,
        maxX: Int,
        maxY: Int
    ): Double? {
        val boxH = maxY - minY + 1
        val scanEndY = (minY + (boxH / 3)).coerceAtMost(maxY)
        val ratios = ArrayList<Double>()
        for (y in minY..scanEndY) {
            val runs = ArrayList<Int>(16)
            var curDark = true
            var runStart = minX
            while (runStart <= maxX && !isDark[y * width + runStart]) runStart++
            if (runStart > maxX) continue
            var x = runStart
            var count = 0
            while (x <= maxX) {
                val d = isDark[y * width + x]
                if (d == curDark) {
                    count++
                } else {
                    runs.add(count)
                    curDark = d
                    count = 1
                }
                x++
            }
            if (count > 0) runs.add(count)
            // Find 1:1:3:1:1 dark-light-dark-light-dark at even start indices (first run is dark)
            var idx = 0
            while (idx + 4 < runs.size) {
                val a = runs[idx]
                val b = runs[idx + 1]
                val c = runs[idx + 2]
                val d = runs[idx + 3]
                val e = runs[idx + 4]
                val total = a + b + c + d + e
                val mod = total / 7.0
                val tol = mod * 0.65
                if (mod >= 1.0 &&
                    abs(a - mod) <= tol &&
                    abs(b - mod) <= tol &&
                    abs(c - 3.0 * mod) <= 1.5 * tol &&
                    abs(d - mod) <= tol &&
                    abs(e - mod) <= tol
                ) {
                    ratios.add(mod)
                    break
                }
                idx += 2
            }
        }
        if (ratios.isEmpty()) return null
        ratios.sort()
        return ratios[ratios.size / 2]
    }

    private fun sampleMatrix(
        isDark: BooleanArray,
        imgW: Int,
        minX: Int,
        minY: Int,
        boxW: Int,
        boxH: Int,
        n: Int
    ): Array<BooleanArray> {
        val modW = boxW.toDouble() / n.toDouble()
        val modH = boxH.toDouble() / n.toDouble()
        return Array(n) { r ->
            val py = (minY + (r + 0.5) * modH).toInt().coerceIn(minY, minY + boxH - 1)
            BooleanArray(n) { c ->
                val px = (minX + (c + 0.5) * modW).toInt().coerceIn(minX, minX + boxW - 1)
                isDark[py * imgW + px]
            }
        }
    }

    private fun verifyFinderAndTiming(m: Array<BooleanArray>, n: Int): Boolean {
        // Check 3 finder pattern centers are dark and surrounding separator ring has light corners
        if (!m[3][3] || !m[3][n - 4] || !m[n - 4][3]) return false
        if (m[0][0] != true || m[6][6] != true) return false
        if (m[1][1] != false || m[n - 2][1] != false || m[1][n - 2] != false) return false
        return true
    }

    fun decodeBooleanMatrix(matrix: Array<BooleanArray>, n: Int, version: Int): String? {
        val (ecLevel, maskId) = readFormatInfo(matrix, n) ?: return null
        val layout = RS_LAYOUTS[version to ecLevel] ?: return null
        val totalCwForVersion = TOTAL_CODEWORDS.getOrNull(version) ?: return null
        val isFunc = buildFunctionMask(n, version)

        val totalDataCodewords = layout.g1Blocks * layout.g1DataCw + layout.g2Blocks * layout.g2DataCw
        val totalBlocks = layout.g1Blocks + layout.g2Blocks
        val ecCwPerBlock = ((totalCwForVersion - totalDataCodewords) / totalBlocks).coerceAtLeast(0)

        val rawBits = ArrayList<Int>(n * n)
        var col = n - 1
        var goingUp = true
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until n) {
                val r = if (goingUp) (n - 1 - step) else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!isFunc[r][c]) {
                        val unmasked = matrix[r][c] xor isMasked(maskId, r, c)
                        rawBits.add(if (unmasked) 1 else 0)
                    }
                }
            }
            col -= 2
            goingUp = !goingUp
        }

        val numRawCw = rawBits.size / 8
        if (numRawCw < totalDataCodewords) return null
        val allCwCount = minOf(numRawCw, totalCwForVersion)
        val allCw = IntArray(allCwCount) { i ->
            var v = 0
            for (b in 0 until 8) {
                v = (v shl 1) or rawBits[i * 8 + b]
            }
            v
        }

        val dataCw = deinterleaveAndCorrect(allCw, layout, ecCwPerBlock) ?: return null
        return parseDataCodewords(dataCw, version)
    }

    private fun readFormatInfo(matrix: Array<BooleanArray>, n: Int): Pair<Int, Int>? {
        val copy1Coords = arrayOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        var f1 = 0
        for ((r, c) in copy1Coords) {
            f1 = (f1 shl 1) or (if (matrix[r][c]) 1 else 0)
        }

        var f2 = 0
        for (i in 0 until 7) {
            f2 = (f2 shl 1) or (if (matrix[n - 1 - i][8]) 1 else 0)
        }
        for (i in 0 until 8) {
            f2 = (f2 shl 1) or (if (matrix[8][n - 8 + i]) 1 else 0)
        }

        var bestInfo = -1
        var bestDist = Int.MAX_VALUE
        for (info in 0 until 32) {
            val target = FORMAT_WORDS[info]
            val d1 = Integer.bitCount(f1 xor target)
            val d2 = Integer.bitCount(f2 xor target)
            val d = minOf(d1, d2)
            if (d < bestDist) {
                bestDist = d
                bestInfo = info
            }
        }
        if (bestInfo < 0 || bestDist > 3) return null
        val ecLevel = (bestInfo ushr 3) and 0x03
        val maskId = bestInfo and 0x07
        return ecLevel to maskId
    }

    private fun isMasked(maskId: Int, r: Int, c: Int): Boolean = when (maskId) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2 + (r * c) % 3) == 0
        6 -> (((r * c) % 2 + (r * c) % 3) % 2) == 0
        7 -> (((r + c) % 2 + (r * c) % 3) % 2) == 0
        else -> false
    }

    private fun buildFunctionMask(n: Int, version: Int): Array<BooleanArray> {
        val m = Array(n) { BooleanArray(n) }
        // Finder + separators + format info
        for (r in 0..8) {
            for (c in 0..8) m[r][c] = true
            for (c in (n - 8) until n) m[r][c] = true
        }
        for (r in (n - 8) until n) {
            for (c in 0..8) m[r][c] = true
        }
        // Timing
        for (i in 0 until n) {
            m[6][i] = true
            m[i][6] = true
        }
        // Alignment patterns
        val centers = ALIGNMENT_CENTERS[version] ?: intArrayOf()
        for (cy in centers) {
            for (cx in centers) {
                if ((cy <= 8 && cx <= 8) || (cy <= 8 && cx >= n - 8) || (cy >= n - 8 && cx <= 8)) {
                    continue
                }
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        m[cy + dr][cx + dc] = true
                    }
                }
            }
        }
        // Version info
        if (version >= 7) {
            for (a in 0..5) {
                for (b in (n - 11)..(n - 9)) {
                    m[a][b] = true
                    m[b][a] = true
                }
            }
        }
        return m
    }

    private fun deinterleaveAndCorrect(allCw: IntArray, layout: RsLayout, ecCwPerBlock: Int): IntArray? {
        val totalBlocks = layout.g1Blocks + layout.g2Blocks
        val dataCapacities = IntArray(totalBlocks) { b ->
            if (b < layout.g1Blocks) layout.g1DataCw else layout.g2DataCw
        }
        val totalDataCw = dataCapacities.sum()
        if (allCw.size < totalDataCw) return null

        val blocks = Array(totalBlocks) { b -> IntArray(dataCapacities[b] + ecCwPerBlock) }
        val maxDataCw = maxOf(layout.g1DataCw, layout.g2DataCw)
        var cursor = 0
        for (col in 0 until maxDataCw) {
            for (b in 0 until totalBlocks) {
                if (col < dataCapacities[b]) {
                    if (cursor >= allCw.size) return null
                    blocks[b][col] = allCw[cursor++]
                }
            }
        }

        val hasFullEcc = ecCwPerBlock > 0 && allCw.size >= totalDataCw + totalBlocks * ecCwPerBlock
        if (hasFullEcc) {
            for (col in 0 until ecCwPerBlock) {
                for (b in 0 until totalBlocks) {
                    if (cursor >= allCw.size) return null
                    blocks[b][dataCapacities[b] + col] = allCw[cursor++]
                }
            }
            for (b in 0 until totalBlocks) {
                val ecAllZero = (0 until ecCwPerBlock).all { idx -> blocks[b][dataCapacities[b] + idx] == 0 }
                if (!correctReedSolomonBlock(blocks[b], ecCwPerBlock) && !ecAllZero) {
                    return null
                }
            }
        }

        val out = IntArray(totalDataCw)
        var outPos = 0
        for (b in 0 until totalBlocks) {
            val k = dataCapacities[b]
            for (i in 0 until k) {
                out[outPos++] = blocks[b][i]
            }
        }
        return out
    }

    private fun correctReedSolomonBlock(received: IntArray, ecCount: Int): Boolean {
        val n = received.size
        if (ecCount <= 0 || n <= ecCount) return true

        // Evaluate syndromes S_i = received(alpha^i) for i = 0 .. ecCount - 1
        val syndromes = IntArray(ecCount)
        var hasError = false
        for (i in 0 until ecCount) {
            val alphaI = GF_EXP[i]
            var s = 0
            for (cw in received) {
                s = gfMul(s, alphaI) xor cw
            }
            syndromes[i] = s
            if (s != 0) hasError = true
        }
        if (!hasError) return true

        // Berlekamp-Massey to find error locator polynomial sigma(x)
        var sigma = intArrayOf(1)
        var oldSigma = intArrayOf(1)
        var shift = 1
        for (k in 0 until ecCount) {
            var delta = syndromes[k]
            for (j in 1 until sigma.size) {
                delta = delta xor gfMul(sigma[j], syndromes[k - j])
            }
            if (delta != 0) {
                val shifted = IntArray(oldSigma.size + shift)
                for (i in oldSigma.indices) shifted[i + shift] = gfMul(oldSigma[i], delta)
                val nextSigma = IntArray(maxOf(sigma.size, shifted.size))
                for (i in sigma.indices) nextSigma[i] = nextSigma[i] xor sigma[i]
                for (i in shifted.indices) nextSigma[i] = nextSigma[i] xor shifted[i]

                if (2 * (sigma.size - 1) <= k) {
                    val invDelta = gfDiv(1, delta)
                    oldSigma = IntArray(sigma.size) { i -> gfMul(sigma[i], invDelta) }
                    shift = 1
                } else {
                    shift++
                }
                sigma = nextSigma
            } else {
                shift++
            }
        }

        val numErrors = sigma.size - 1
        if (numErrors <= 0 || numErrors > ecCount / 2) return false

        // Chien search for roots of sigma(x): sigma(alpha^-pos) == 0 where pos is power from right (0..n-1)
        val errorPositions = IntArray(numErrors)
        val errorLocInv = IntArray(numErrors)
        var found = 0
        for (pos in 0 until n) {
            // xInv = alpha^(-pos) = alpha^((255 - pos) % 255)
            val xInv = GF_EXP[(255 - (pos % 255)) % 255]
            var eval = 0
            var powX = 1
            for (coeff in sigma) {
                eval = eval xor gfMul(coeff, powX)
                powX = gfMul(powX, xInv)
            }
            if (eval == 0) {
                if (found >= numErrors) return false
                errorPositions[found] = n - 1 - pos
                errorLocInv[found] = xInv
                found++
            }
        }
        if (found != numErrors) return false

        // Compute error evaluator polynomial omega(x) = (S(x) * sigma(x)) mod x^ecCount
        val omega = IntArray(ecCount)
        for (i in 0 until ecCount) {
            var acc = 0
            for (j in 0 until minOf(i + 1, sigma.size)) {
                acc = acc xor gfMul(syndromes[i - j], sigma[j])
            }
            omega[i] = acc
        }

        // Formal derivative sigma'(x) (odd powers only in GF(2^m))
        val sigmaPrime = IntArray(maxOf(1, sigma.size - 1))
        for (i in 1 until sigma.size step 2) {
            sigmaPrime[i - 1] = sigma[i]
        }

        // Forney algorithm: e_k = X_k * omega(X_k^-1) / sigma'(X_k^-1) (for FCR=0, factor is 1 * omega / sigma')
        for (k in 0 until numErrors) {
            val xInv = errorLocInv[k]
            var omegaVal = 0
            var powX = 1
            for (coeff in omega) {
                omegaVal = omegaVal xor gfMul(coeff, powX)
                powX = gfMul(powX, xInv)
            }
            var derivVal = 0
            var powX2 = 1
            val xInv2 = gfMul(xInv, xInv)
            for (i in sigmaPrime.indices step 2) {
                derivVal = derivVal xor gfMul(sigmaPrime[i], powX2)
                powX2 = gfMul(powX2, xInv2)
            }
            if (derivVal == 0) return false
            val magnitude = gfMul(gfDiv(1, xInv), gfDiv(omegaVal, derivVal))
            val idx = errorPositions[k]
            if (idx !in 0 until n) return false
            received[idx] = received[idx] xor magnitude
        }

        // Re-verify syndromes are zero
        for (i in 0 until ecCount) {
            val alphaI = GF_EXP[i]
            var s = 0
            for (cw in received) {
                s = gfMul(s, alphaI) xor cw
            }
            if (s != 0) return false
        }
        return true
    }

    private fun parseDataCodewords(dataCw: IntArray, version: Int): String? {
        val bits = IntArray(dataCw.size * 8)
        for (i in dataCw.indices) {
            val cw = dataCw[i]
            for (b in 0 until 8) {
                bits[i * 8 + b] = (cw ushr (7 - b)) and 1
            }
        }
        var pos = 0
        fun readBits(count: Int): Int {
            if (pos + count > bits.size) return -1
            var v = 0
            for (i in 0 until count) {
                v = (v shl 1) or bits[pos++]
            }
            return v
        }

        val sb = StringBuilder()
        while (pos + 4 <= bits.size) {
            val mode = readBits(4)
            if (mode == 0 || mode < 0) break
            when (mode) {
                0x07 -> { // ECI
                    val first = readBits(8)
                    if (first < 0) break
                    if ((first and 0x80) != 0) {
                        if ((first and 0x40) == 0) readBits(8) else readBits(16)
                    }
                }
                0x04 -> { // Byte mode
                    val countBits = if (version <= 9) 8 else 16
                    val len = readBits(countBits)
                    if (len < 0) break
                    val buf = ByteArray(len)
                    for (i in 0 until len) {
                        val b = readBits(8)
                        if (b < 0) break
                        buf[i] = b.toByte()
                    }
                    sb.append(String(buf, Charsets.UTF_8))
                }
                0x02 -> { // Alphanumeric mode
                    val alnumTable = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ \$%*+-./:"
                    val countBits = if (version <= 9) 9 else 11
                    var remaining = readBits(countBits)
                    if (remaining < 0) break
                    while (remaining >= 2) {
                        val pair = readBits(11)
                        if (pair < 0) break
                        sb.append(alnumTable[pair / 45])
                        sb.append(alnumTable[pair % 45])
                        remaining -= 2
                    }
                    if (remaining == 1) {
                        val single = readBits(6)
                        if (single >= 0 && single < alnumTable.length) {
                            sb.append(alnumTable[single])
                        }
                    }
                }
                0x01 -> { // Numeric mode
                    val countBits = if (version <= 9) 10 else 12
                    var remaining = readBits(countBits)
                    if (remaining < 0) break
                    while (remaining >= 3) {
                        val v = readBits(10)
                        if (v < 0) break
                        sb.append(v.toString().padStart(3, '0'))
                        remaining -= 3
                    }
                    if (remaining == 2) {
                        val v = readBits(7)
                        if (v >= 0) sb.append(v.toString().padStart(2, '0'))
                    } else if (remaining == 1) {
                        val v = readBits(4)
                        if (v >= 0) sb.append(v.toString())
                    }
                }
                else -> break
            }
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }
}
