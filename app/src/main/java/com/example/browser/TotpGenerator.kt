package com.example.browser

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.pow

/**
 * Pure-Kotlin RFC 6238 TOTP generator and Base32 2FA key formatter.
 */
object TotpGenerator {

    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val secureRandom = SecureRandom()

    fun generateRandomMasterMine2faKey(previousKey: String = ""): String {
        val normalizedPrev = normalizeSecret(previousKey)
        repeat(8) {
            val raw = buildString(16) {
                for (i in 0 until 16) {
                    append(BASE32_ALPHABET[secureRandom.nextInt(BASE32_ALPHABET.length)])
                }
            }
            if (raw != normalizedPrev) {
                return formatForMasterMine(raw)
            }
        }
        val fallback = buildString(16) {
            for (i in 0 until 16) {
                append(BASE32_ALPHABET[secureRandom.nextInt(BASE32_ALPHABET.length)])
            }
        }
        return formatForMasterMine(fallback)
    }

    fun normalizeSecret(raw: String): String {
        return raw.uppercase(Locale.US)
            .replace(Regex("[^A-Z2-7]"), "")
    }

    /**
     * Formats 16-char Base32 key as "XXXX XXXX XXXX XXXX" (matching Master Mine Income X).
     */
    fun formatForMasterMine(rawSecret: String): String {
        val clean = normalizeSecret(rawSecret)
        if (clean.isEmpty()) return ""
        return if (clean.length % 4 == 0) {
            clean.chunked(4).joinToString(" ")
        } else {
            clean
        }
    }

    fun extractSecretFromOtpAuthUri(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val uriMatch = Regex("[?&]secret=([A-Za-z2-7\\s=-]+)", RegexOption.IGNORE_CASE).find(trimmed)
        if (uriMatch != null) {
            val cleaned = normalizeSecret(uriMatch.groupValues[1])
            if (cleaned.length >= 16) return cleaned
        }
        val groupedMatch = Regex("\\b([A-Z2-7]{4}(?:[\\s-]+[A-Z2-7]{4}){3,7})\\b").find(trimmed)
        if (groupedMatch != null) {
            val cleaned = normalizeSecret(groupedMatch.groupValues[1])
            if (cleaned.length >= 16) return cleaned
        }
        val rawMatch = Regex("\\b([A-Z2-7]{16,64})\\b").find(trimmed)
        if (rawMatch != null) {
            val cleaned = normalizeSecret(rawMatch.groupValues[1])
            if (cleaned.length >= 16) return cleaned
        }
        return ""
    }

    fun decodeBase32(rawSecret: String): ByteArray {
        val clean = normalizeSecret(rawSecret)
        if (clean.isEmpty()) return ByteArray(0)
        val out = ArrayList<Byte>((clean.length * 5) / 8 + 1)
        var buffer = 0
        var bitsLeft = 0
        for (ch in clean) {
            val val5 = BASE32_ALPHABET.indexOf(ch)
            if (val5 < 0) continue
            buffer = (buffer shl 5) or val5
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out.add(((buffer shr (bitsLeft - 8)) and 0xFF).toByte())
                bitsLeft -= 8
            }
        }
        return out.toByteArray()
    }

    fun generateTotp(
        rawSecret: String,
        timeMillis: Long = System.currentTimeMillis(),
        periodSeconds: Long = 30L,
        digits: Int = 6
    ): String {
        val keyBytes = decodeBase32(rawSecret)
        if (keyBytes.isEmpty()) return ""
        val counter = (timeMillis / 1000L) / periodSeconds
        val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
        val hash = mac.doFinal(counterBytes)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val mod = 10.0.pow(digits.toDouble()).toInt()
        val otp = binary % mod
        return otp.toString().padStart(digits, '0')
    }
}
