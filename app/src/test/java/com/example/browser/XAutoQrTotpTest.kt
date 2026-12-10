package com.example.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class XAutoQrTotpTest {

    @Test
    fun totpGenerator_extractsSecretAndFormatsMasterMineAndComputesRfc6238() {
        val uri = "otpauth://totp/X:test_user?secret=jbswy3dpehpk3pxp&issuer=X"
        val secret = TotpGenerator.extractSecretFromOtpAuthUri(uri)
        assertEquals("JBSWY3DPEHPK3PXP", secret)
        assertEquals("JBSW Y3DP EHPK 3PXP", TotpGenerator.formatForMasterMine(secret))

        val grouped = "jbsw y3dp ehpk 3pxp"
        assertEquals("JBSWY3DPEHPK3PXP", TotpGenerator.extractSecretFromOtpAuthUri(grouped))

        // RFC 6238 Appendix B SHA1 test vector: secret = "12345678901234567890" (Base32 GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ), T=59s -> 287082 (6 digits)
        val rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        assertEquals("287082", TotpGenerator.generateTotp(rfcSecret, timeMillis = 59_000L, periodSeconds = 30L, digits = 6))
    }

    @Test
    fun qrDecoder_decodesCleanCorruptedDarkModeAndTransparentQrCodes() {
        val payload = "otpauth://totp/X:user?secret=JBSWY3DPEHPK3PXP&issuer=X"
        // Version 4 (33x33), EC level M (ecBits=0): 2 blocks x 32 data cw = 64 data cw, total 100 cw (18 ec cw per block)
        val encoded = encodeVersion4MByteQr(payload, maskId = 2)
        val n = 33

        // 1. Direct matrix decode
        assertEquals(payload, QrCodeDecoder.decodeBooleanMatrix(encoded, n, version = 4))

        // 2. Render to ARGB pixels with white quiet-zone border & verify decodeArgbPixels
        val scale = 8
        val border = 20
        val imgW = n * scale + border * 2
        val imgH = n * scale + border * 2
        val pixels = IntArray(imgW * imgH) { 0xFFFFFFFF.toInt() }
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (encoded[r][c]) {
                    for (dy in 0 until scale) {
                        for (dx in 0 until scale) {
                            pixels[(border + r * scale + dy) * imgW + (border + c * scale + dx)] = 0xFF000000.toInt()
                        }
                    }
                }
            }
        }
        val decodedClean = QrCodeDecoder.decodeArgbPixels(pixels, imgW, imgH)
        assertEquals(payload, decodedClean)
        assertEquals("JBSWY3DPEHPK3PXP", TotpGenerator.extractSecretFromOtpAuthUri(decodedClean.orEmpty()))

        // 3. Dark-mode / inverted QR (white modules on dark background)
        val darkModePixels = IntArray(imgW * imgH) { idx ->
            if (pixels[idx] == 0xFF000000.toInt()) 0xFFFFFFFF.toInt() else 0xFF101419.toInt()
        }
        assertEquals(payload, QrCodeDecoder.decodeArgbPixels(darkModePixels, imgW, imgH))

        // 4. Transparent background (0x00000000 background, 0xFF000000 foreground)
        val transparentPixels = IntArray(imgW * imgH) { idx ->
            if (pixels[idx] == 0xFF000000.toInt()) 0xFF000000.toInt() else 0x00000000
        }
        assertEquals(payload, QrCodeDecoder.decodeArgbPixels(transparentPixels, imgW, imgH))

        // 5. Corrupt 4 data modules across the bottom-right data region (triggers Reed-Solomon ECC!)
        val corrupted = Array(n) { r -> encoded[r].clone() }
        corrupted[n - 1][n - 1] = !corrupted[n - 1][n - 1]
        corrupted[n - 3][n - 2] = !corrupted[n - 3][n - 2]
        corrupted[n - 5][n - 4] = !corrupted[n - 5][n - 4]
        corrupted[n - 7][n - 5] = !corrupted[n - 7][n - 5]
        val decodedCorrupted = QrCodeDecoder.decodeBooleanMatrix(corrupted, n, version = 4)
        assertNotNull(decodedCorrupted)
        assertEquals(payload, decodedCorrupted)
    }

    // Minimal Version 4-M (33x33, 64 data cw, 2 blocks of 32 data + 18 EC) encoder for testing
    private fun encodeVersion4MByteQr(text: String, maskId: Int): Array<BooleanArray> {
        val n = 33
        val version = 4
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 62)

        val bits = ArrayList<Int>(64 * 8)
        fun pushBits(value: Int, count: Int) {
            for (i in (count - 1) downTo 0) bits.add((value ushr i) and 1)
        }
        pushBits(0x04, 4) // Byte mode
        pushBits(bytes.size, 8)
        for (b in bytes) pushBits(b.toInt() and 0xFF, 8)
        pushBits(0, minOf(4, 64 * 8 - bits.size))
        while (bits.size % 8 != 0) bits.add(0)
        var padToggle = true
        while (bits.size < 64 * 8) {
            pushBits(if (padToggle) 0xEC else 0x11, 8)
            padToggle = !padToggle
        }

        val dataCw = IntArray(64) { i ->
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            v
        }

        val block1 = dataCw.copyOfRange(0, 32)
        val block2 = dataCw.copyOfRange(32, 64)
        val ec1 = computeRsEc(block1, 18)
        val ec2 = computeRsEc(block2, 18)

        val interleaved = ArrayList<Int>(100)
        for (i in 0 until 32) {
            interleaved.add(block1[i])
            interleaved.add(block2[i])
        }
        for (i in 0 until 18) {
            interleaved.add(ec1[i])
            interleaved.add(ec2[i])
        }

        val finalBits = ArrayList<Int>(100 * 8 + 7)
        for (cw in interleaved) {
            for (b in 7 downTo 0) finalBits.add((cw ushr b) and 1)
        }
        repeat(7) { finalBits.add(0) } // V4 remainder bits

        val m = Array(n) { BooleanArray(n) }
        val isFunc = Array(n) { BooleanArray(n) }

        fun setFunc(r: Int, c: Int, dark: Boolean) {
            m[r][c] = dark
            isFunc[r][c] = true
        }

        fun drawFinder(top: Int, left: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val rr = top + dr
                    val cc = left + dc
                    if (rr !in 0 until n || cc !in 0 until n) continue
                    val dark = dr in 0..6 && dc in 0..6 &&
                        (dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr in 2..4 && dc in 2..4))
                    setFunc(rr, cc, dark)
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, n - 7)
        drawFinder(n - 7, 0)

        // Timing
        for (i in 8 until n - 8) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // Alignment pattern at (26, 26) for V4
        for (dr in -2..2) {
            for (dc in -2..2) {
                val dark = kotlin.math.max(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1
                setFunc(26 + dr, 26 + dc, dark)
            }
        }
        // Dark module
        setFunc(4 * version + 9, 8, true)

        // Format info reserve
        for (i in 0..8) {
            if (!isFunc[8][i]) isFunc[8][i] = true
            if (!isFunc[i][8]) isFunc[i][8] = true
        }
        for (i in 0 until 7) isFunc[n - 1 - i][8] = true
        for (i in 0 until 8) isFunc[8][n - 8 + i] = true

        // Place data bits zig-zag
        var bitIdx = 0
        var col = n - 1
        var goingUp = true
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until n) {
                val r = if (goingUp) (n - 1 - step) else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!isFunc[r][c]) {
                        val bit = if (bitIdx < finalBits.size) finalBits[bitIdx++] == 1 else false
                        val mask = when (maskId) {
                            2 -> c % 3 == 0
                            else -> (r + c) % 2 == 0
                        }
                        m[r][c] = bit xor mask
                    }
                }
            }
            col -= 2
            goingUp = !goingUp
        }

        // Write format word for EC=M (0), maskId
        val info = (0 shl 3) or maskId
        var d = info shl 10
        for (bit in 14 downTo 10) {
            if (((d ushr bit) and 1) != 0) d = d xor (0x537 shl (bit - 10))
        }
        val formatWord = ((info shl 10) or d) xor 0x5412
        val copy1 = arrayOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        for (i in 0 until 15) {
            val dark = ((formatWord ushr (14 - i)) and 1) != 0
            val (r1, c1) = copy1[i]
            m[r1][c1] = dark
            if (i < 7) {
                m[n - 1 - i][8] = dark
            } else {
                m[8][n - 15 + i] = dark
            }
        }
        return m
    }

    private fun computeRsEc(data: IntArray, ecCount: Int): IntArray {
        val exp = IntArray(512)
        val log = IntArray(256)
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
        fun mul(a: Int, b: Int) = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]

        var gen = intArrayOf(1)
        for (i in 0 until ecCount) {
            val next = IntArray(gen.size + 1)
            val root = exp[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor mul(gen[j], root)
            }
            gen = next
        }

        val rem = IntArray(data.size + ecCount)
        data.copyInto(rem)
        for (i in data.indices) {
            val factor = rem[i]
            if (factor != 0) {
                for (j in gen.indices) {
                    rem[i + j] = rem[i + j] xor mul(gen[j], factor)
                }
            }
        }
        return rem.copyOfRange(data.size, rem.size)
    }
}
