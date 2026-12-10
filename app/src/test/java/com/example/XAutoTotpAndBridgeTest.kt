package com.example

import com.example.browser.QrCodeDecoder
import com.example.browser.TotpGenerator
import com.example.browser.XAutoSignupHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XAutoTotpAndBridgeTest {

    @Test
    fun totpGenerator_matchesRfc6238Sha1Vectors() {
        // RFC 6238 Table 1 ASCII "12345678901234567890" -> Base32:
        val secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        assertEquals("287082", TotpGenerator.generateTotp(secret, timeMillis = 59_000L))
        assertEquals("081804", TotpGenerator.generateTotp(secret, timeMillis = 1_111_111_109_000L))
        assertEquals("050471", TotpGenerator.generateTotp(secret, timeMillis = 1_111_111_111_000L))
    }

    @Test
    fun totpGenerator_formatsKeyAndExtractsSecret() {
        assertEquals(
            "ZCWW LZSI NJNN AUQ3",
            TotpGenerator.formatForMasterMine("zcww-lzsi njnn auq3")
        )
        assertEquals(
            "ZCWWLZSINJNNAUQ3",
            TotpGenerator.extractSecretFromOtpAuthUri(
                "otpauth://totp/X:user123?secret=zcwwlzsinjnnauq3&issuer=X"
            )
        )
        assertEquals(
            "ZCWWLZSINJNNAUQ3",
            TotpGenerator.extractSecretFromOtpAuthUri("Enter this key: ZCWW LZSI NJNN AUQ3")
        )
    }

    @Test
    fun qrCodeDecoder_decodesRenderedOtpAuthQrPixels() {
        val uri = "otpauth://totp/X?secret=ZCWWLZSINJNNAUQ3"
        // Version 3 (29x29), EC Level M (ecBits = 0, format word index for (ec=0, mask=0) = 0 -> 0x5412)
        // Capacity for V3-M = 44 data codewords (single block).
        val matrix = encodeVersion3Mask0ByteQr(uri)
        val n = matrix.size // 29
        val scale = 5
        val quiet = 15
        val imgSize = n * scale + quiet * 2
        val pixels = IntArray(imgSize * imgSize) { 0xFFFFFFFF.toInt() }

        for (r in 0 until n) {
            for (c in 0 until n) {
                val color = if (matrix[r][c]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                val py0 = quiet + r * scale
                val px0 = quiet + c * scale
                for (dy in 0 until scale) {
                    val rowOff = (py0 + dy) * imgSize
                    for (dx in 0 until scale) {
                        pixels[rowOff + px0 + dx] = color
                    }
                }
            }
        }

        val decoded = QrCodeDecoder.decodeArgbPixels(pixels, imgSize, imgSize)
        assertEquals(uri, decoded)
        assertEquals("ZCWWLZSINJNNAUQ3", TotpGenerator.extractSecretFromOtpAuthUri(decoded.orEmpty()))
    }

    @Test
    fun qrCodeDecoder_returnsNullOnBlankOrInvalidPixels() {
        val white = IntArray(100 * 100) { 0xFFFFFFFF.toInt() }
        assertNull(QrCodeDecoder.decodeArgbPixels(white, 100, 100))
        assertNull(QrCodeDecoder.decodeArgbPixels(IntArray(10), 10, 10))
    }

    @Test
    fun totpGenerator_generatesDistinctRandomMasterMine2faKeys() {
        val k1 = TotpGenerator.generateRandomMasterMine2faKey()
        val k2 = TotpGenerator.generateRandomMasterMine2faKey(k1)
        val pattern = Regex("^[A-Z2-7]{4} [A-Z2-7]{4} [A-Z2-7]{4} [A-Z2-7]{4}$")
        assertTrue(pattern.matches(k1))
        assertTrue(pattern.matches(k2))
        assertNotEquals(k1, k2)
    }

    @Test
    fun xAutoSignupScript_containsRequiredFlowsAndUrls() {
        val js = XAutoSignupHelper.buildInstallScript(true)
        assertFalse(js.contains("window.location.href = 'https://x.com/settings/account/login_verification'"))
        assertTrue(js.contains("requestXSignupOtp"))
        assertTrue(js.contains("requestX2faOtp"))
        assertTrue(js.contains("decodeXQrAndGenerateTotp"))
        assertTrue(js.contains("onX2faDoneAndCaptureCookies"))
        assertTrue(js.contains("getFreshXTotpCode"))
        assertTrue(js.contains("stillOnOnboardingPrompt"))
        assertTrue(js.contains("pick your interests"))
        assertTrue(js.contains("select 3 topics"))

        val tgJs = com.example.browser.TelegramAutomationScript.buildInstallScript("{}")
        assertTrue(tgJs.contains("Master_MIne_Income_1BOT"))
        assertTrue(tgJs.contains("tapTelegramButton"))
        assertTrue(tgJs.contains("getActiveChatContainer"))
        assertTrue(tgJs.contains("__tgScanXOtpNow"))
        assertTrue(tgJs.contains("scanAndSubmitXOtpIfPresent"))
    }

    private fun encodeVersion3Mask0ByteQr(text: String): Array<BooleanArray> {
        val version = 3
        val n = 17 + 4 * version // 29
        val matrix = Array(n) { BooleanArray(n) }
        val isFunc = Array(n) { BooleanArray(n) }

        fun placeFinder(r0: Int, c0: Int) {
            for (r in -1..7) {
                for (c in -1..7) {
                    val rr = r0 + r
                    val cc = c0 + c
                    if (rr !in 0 until n || cc !in 0 until n) continue
                    isFunc[rr][cc] = true
                    val dark = r in 0..6 && c in 0..6 && (
                        r == 0 || r == 6 || c == 0 || c == 6 || (r in 2..4 && c in 2..4)
                        )
                    matrix[rr][cc] = dark
                }
            }
        }
        placeFinder(0, 0)
        placeFinder(0, n - 7)
        placeFinder(n - 7, 0)

        // Timing patterns
        for (i in 0 until n) {
            isFunc[6][i] = true
            isFunc[i][6] = true
            matrix[6][i] = (i % 2 == 0)
            matrix[i][6] = (i % 2 == 0)
        }

        // Alignment pattern at (22, 22) for version 3
        val ac = 22
        for (dr in -2..2) {
            for (dc in -2..2) {
                isFunc[ac + dr][ac + dc] = true
                matrix[ac + dr][ac + dc] = (kotlin.math.max(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1)
            }
        }

        // Dark module + format reserves
        isFunc[n - 8][8] = true
        matrix[n - 8][8] = true

        // Format word for EC=M (0), Mask=0 -> info = 0 -> BCH ^ 0x5412 = 0x5412
        val fmtWord = 0x5412
        val copy1Coords = arrayOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        for (i in 0 until 15) {
            val bit = ((fmtWord ushr (14 - i)) and 1) == 1
            val (r1, c1) = copy1Coords[i]
            isFunc[r1][c1] = true
            matrix[r1][c1] = bit
        }
        for (i in 0 until 7) {
            val bit = ((fmtWord ushr (14 - i)) and 1) == 1
            isFunc[n - 1 - i][8] = true
            matrix[n - 1 - i][8] = bit
        }
        for (i in 0 until 8) {
            val bit = ((fmtWord ushr (7 - i)) and 1) == 1
            isFunc[8][n - 8 + i] = true
            matrix[8][n - 8 + i] = bit
        }

        // Build 44 data codewords for V3-M Byte mode
        val bytes = text.toByteArray(Charsets.UTF_8)
        val bits = ArrayList<Int>(44 * 8)
        fun pushBits(v: Int, count: Int) {
            for (i in (count - 1) downTo 0) bits.add((v ushr i) and 1)
        }
        pushBits(0x04, 4) // Byte mode
        pushBits(bytes.size, 8)
        for (b in bytes) pushBits(b.toInt() and 0xFF, 8)
        pushBits(0, 4) // Terminator
        while (bits.size % 8 != 0) bits.add(0)
        val dataCw = IntArray(44)
        var cwIdx = 0
        var bitIdx = 0
        while (bitIdx + 8 <= bits.size && cwIdx < 44) {
            var v = 0
            for (k in 0 until 8) v = (v shl 1) or bits[bitIdx++]
            dataCw[cwIdx++] = v
        }
        val pads = intArrayOf(0xEC, 0x11)
        var p = 0
        while (cwIdx < 44) {
            dataCw[cwIdx++] = pads[p % 2]
            p++
        }

        // Convert data + 26 dummy EC bytes into bitstream for zigzag placement
        val allBits = ArrayList<Int>(70 * 8)
        for (cw in dataCw) {
            for (b in 7 downTo 0) allBits.add((cw ushr b) and 1)
        }
        while (allBits.size < 70 * 8) allBits.add(0)

        var pos = 0
        var col = n - 1
        var goingUp = true
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until n) {
                val r = if (goingUp) (n - 1 - step) else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (!isFunc[r][c]) {
                        val rawBit = if (pos < allBits.size) (allBits[pos++] == 1) else false
                        matrix[r][c] = rawBit xor (((r + c) % 2) == 0)
                    }
                }
            }
            col -= 2
            goingUp = !goingUp
        }
        return matrix
    }
}
