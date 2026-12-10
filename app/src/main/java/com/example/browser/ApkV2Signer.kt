package com.example.browser

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Deterministic ZIP builder + APK Signature Scheme v2 signer (pure Kotlin, no external deps).
 * Ensures STORED entries (resources.arsc, uncompressed libs) remain 4/4096-byte aligned and
 * signs the rebuilt APK with a fresh RSA-2048 X.509 v3 certificate via APK Sig Block v2 (0x7109871a),
 * which is required by Android 11+ (API 30+) for targetSdk 36 packages.
 */
object ApkV2Signer {

    private const val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42"
    private const val APK_SIG_V2_BLOCK_ID = 0x7109871a
    private const val SIG_ALG_RSA_PKCS1_V15_SHA256 = 0x0103
    private const val CHUNK_SIZE_BYTES = 1024 * 1024 // 1 MB

    data class ZipLayout(
        val tempZipFile: File,
        val cdOffset: Long,
        val cdBytes: ByteArray,
        val eocdBytes: ByteArray
    )

    fun repackageAndSign(
        sourceApk: File,
        outputSignedApk: File,
        oldPackageName: String,
        newPackageName: String,
        newAppLabel: String,
        onProgress: ((String) -> Unit)? = null
    ) {
        val tempZip = File(outputSignedApk.parentFile, "${outputSignedApk.name}.tmp.zip")
        try {
            onProgress?.invoke("Patching manifest & repackaging...")
            val layout = buildRepackagedZip(
                sourceApk = sourceApk,
                tempZip = tempZip,
                oldPackageName = oldPackageName,
                newPackageName = newPackageName,
                newAppLabel = newAppLabel
            )

            onProgress?.invoke("Generating signing key...")
            val keyPair = generateRsaKeyPair()
            val certDer = buildSelfSignedX509Cert(keyPair, commonName = newAppLabel)

            onProgress?.invoke("Signing APK (v2)...")
            writeV2SignedApk(
                layout = layout,
                outputSignedApk = outputSignedApk,
                keyPair = keyPair,
                certDer = certDer
            )
        } finally {
            tempZip.delete()
        }
    }

    internal fun buildRepackagedZip(
        sourceApk: File,
        tempZip: File,
        oldPackageName: String,
        newPackageName: String,
        newAppLabel: String
    ): ZipLayout {
        val cdRecords = ArrayList<CentralDirRecord>()
        var currentOffset = 0L

        BufferedOutputStream(FileOutputStream(tempZip), 64 * 1024).use { out ->
            ZipFile(sourceApk).use { zipFile ->
                val entries = zipFile.entries()
                val copyBuf = ByteArray(64 * 1024)

                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (shouldStripSignatureEntry(name)) continue

                    val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
                    val isManifest = name == "AndroidManifest.xml"
                    val isStored = !isManifest && entry.method == ZipEntry.STORED

                    val dosTime = 0
                    val dosDate = 0x5421

                    if (isStored) {
                        val align = if (name.endsWith(".so", ignoreCase = true)) 4096 else 4
                        val headerBaseSize = 30 + nameBytes.size
                        val dataPosWithoutExtra = currentOffset + headerBaseSize
                        val rem = (dataPosWithoutExtra % align).toInt()
                        val padLen = if (rem == 0) 0 else align - rem
                        val extraBytes = ByteArray(padLen)

                        val crc = entry.crc
                        val size = entry.size
                        val localHeaderOffset = currentOffset

                        val lfh = buildLocalFileHeader(
                            nameBytes = nameBytes,
                            extraBytes = extraBytes,
                            method = ZipEntry.STORED,
                            flags = 0,
                            crc = crc,
                            compressedSize = size,
                            uncompressedSize = size,
                            dosTime = dosTime,
                            dosDate = dosDate
                        )
                        out.write(lfh)
                        currentOffset += lfh.size

                        zipFile.getInputStream(entry).use { input ->
                            while (true) {
                                val read = input.read(copyBuf)
                                if (read <= 0) break
                                out.write(copyBuf, 0, read)
                                currentOffset += read
                            }
                        }

                        cdRecords.add(
                            CentralDirRecord(
                                nameBytes = nameBytes,
                                method = ZipEntry.STORED,
                                flags = 0,
                                crc = crc,
                                compressedSize = size,
                                uncompressedSize = size,
                                localHeaderOffset = localHeaderOffset,
                                dosTime = dosTime,
                                dosDate = dosDate
                            )
                        )
                    } else {
                        val rawBytes: ByteArray = if (isManifest) {
                            val origManifest = zipFile.getInputStream(entry).use { it.readBytes() }
                            AxmlManifestPatcher.patchManifest(
                                axmlBytes = origManifest,
                                oldPackageName = oldPackageName,
                                newPackageName = newPackageName,
                                newAppLabel = newAppLabel
                            )
                        } else {
                            zipFile.getInputStream(entry).use { it.readBytes() }
                        }

                        val crc32 = CRC32().apply { update(rawBytes) }.value
                        val compressed = deflateRaw(rawBytes)
                        val localHeaderOffset = currentOffset

                        val lfh = buildLocalFileHeader(
                            nameBytes = nameBytes,
                            extraBytes = ByteArray(0),
                            method = ZipEntry.DEFLATED,
                            flags = 0,
                            crc = crc32,
                            compressedSize = compressed.size.toLong(),
                            uncompressedSize = rawBytes.size.toLong(),
                            dosTime = dosTime,
                            dosDate = dosDate
                        )
                        out.write(lfh)
                        currentOffset += lfh.size
                        out.write(compressed)
                        currentOffset += compressed.size

                        cdRecords.add(
                            CentralDirRecord(
                                nameBytes = nameBytes,
                                method = ZipEntry.DEFLATED,
                                flags = 0,
                                crc = crc32,
                                compressedSize = compressed.size.toLong(),
                                uncompressedSize = rawBytes.size.toLong(),
                                localHeaderOffset = localHeaderOffset,
                                dosTime = dosTime,
                                dosDate = dosDate
                            )
                        )
                    }
                }
            }
            out.flush()
        }

        val cdOffset = currentOffset
        val cdOut = ByteArrayOutputStream()
        for (rec in cdRecords) {
            cdOut.write(rec.toByteArray())
        }
        val cdBytes = cdOut.toByteArray()
        val eocdBytes = buildEocd(
            entryCount = cdRecords.size,
            cdSize = cdBytes.size,
            cdOffset = cdOffset
        )
        return ZipLayout(
            tempZipFile = tempZip,
            cdOffset = cdOffset,
            cdBytes = cdBytes,
            eocdBytes = eocdBytes
        )
    }

    internal fun writeV2SignedApk(
        layout: ZipLayout,
        outputSignedApk: File,
        keyPair: KeyPair,
        certDer: ByteArray
    ) {
        val dummyDigest = ByteArray(32)
        val dummySignedData = buildSignedData(dummyDigest, certDer)
        val dummySignature = signSha256WithRsa(keyPair, dummySignedData)
        val dummySigBlock = buildApkSigningBlock(
            signedData = dummySignedData,
            signatureBytes = dummySignature,
            publicKeyDer = keyPair.public.encoded
        )
        val newCdOffset = layout.cdOffset + dummySigBlock.size
        val patchedEocd = layout.eocdBytes.copyOf()
        ByteBuffer.wrap(patchedEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset.toInt())

        val contentDigest = computeV2Sha256Digest(
            entriesFile = layout.tempZipFile,
            entriesLen = layout.cdOffset,
            cdBytes = layout.cdBytes,
            eocdForDigestBytes = layout.eocdBytes
        )

        val realSignedData = buildSignedData(contentDigest, certDer)
        val realSignature = signSha256WithRsa(keyPair, realSignedData)
        val realSigBlock = buildApkSigningBlock(
            signedData = realSignedData,
            signatureBytes = realSignature,
            publicKeyDer = keyPair.public.encoded
        )
        check(realSigBlock.size == dummySigBlock.size) {
            "Unexpected signature block size change (${realSigBlock.size} vs ${dummySigBlock.size})"
        }

        BufferedOutputStream(FileOutputStream(outputSignedApk), 64 * 1024).use { out ->
            RandomAccessFile(layout.tempZipFile, "r").use { raf ->
                val buf = ByteArray(64 * 1024)
                var remaining = layout.cdOffset
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val read = raf.read(buf, 0, toRead)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
            }
            out.write(realSigBlock)
            out.write(layout.cdBytes)
            out.write(patchedEocd)
            out.flush()
        }
    }

    private fun computeV2Sha256Digest(
        entriesFile: File,
        entriesLen: Long,
        cdBytes: ByteArray,
        eocdForDigestBytes: ByteArray
    ): ByteArray {
        val chunkDigests = ByteArrayOutputStream()
        var chunkCount = 0
        val chunkDigestMd = MessageDigest.getInstance("SHA-256")
        val prefix = ByteArray(5)

        fun feedChunk(data: ByteArray, off: Int, len: Int) {
            chunkDigestMd.reset()
            prefix[0] = 0xa5.toByte()
            prefix[1] = (len and 0xFF).toByte()
            prefix[2] = ((len ushr 8) and 0xFF).toByte()
            prefix[3] = ((len ushr 16) and 0xFF).toByte()
            prefix[4] = ((len ushr 24) and 0xFF).toByte()
            chunkDigestMd.update(prefix)
            chunkDigestMd.update(data, off, len)
            chunkDigests.write(chunkDigestMd.digest())
            chunkCount++
        }

        // Section 1: ZIP entries [0, entriesLen)
        RandomAccessFile(entriesFile, "r").use { raf ->
            val chunkBuf = ByteArray(CHUNK_SIZE_BYTES)
            var remaining = entriesLen
            while (remaining > 0L) {
                val want = minOf(CHUNK_SIZE_BYTES.toLong(), remaining).toInt()
                raf.readFully(chunkBuf, 0, want)
                feedChunk(chunkBuf, 0, want)
                remaining -= want
            }
        }

        // Section 3: ZIP Central Directory
        var cdPos = 0
        while (cdPos < cdBytes.size) {
            val len = minOf(CHUNK_SIZE_BYTES, cdBytes.size - cdPos)
            feedChunk(cdBytes, cdPos, len)
            cdPos += len
        }

        // Section 4: EOCD with cdOffset pointing to apkSigningBlockOffset (layout.cdOffset)
        var eocdPos = 0
        while (eocdPos < eocdForDigestBytes.size) {
            val len = minOf(CHUNK_SIZE_BYTES, eocdForDigestBytes.size - eocdPos)
            feedChunk(eocdForDigestBytes, eocdPos, len)
            eocdPos += len
        }

        val topMd = MessageDigest.getInstance("SHA-256")
        val topHeader = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
            .put(0x5a.toByte())
            .putInt(chunkCount)
            .array()
        topMd.update(topHeader)
        topMd.update(chunkDigests.toByteArray())
        return topMd.digest()
    }

    private fun buildSignedData(contentDigest: ByteArray, certDer: ByteArray): ByteArray {
        val digestEntry = ByteBuffer.allocate(8 + contentDigest.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(SIG_ALG_RSA_PKCS1_V15_SHA256)
            .putInt(contentDigest.size)
            .put(contentDigest)
            .array()
        val digestsSeq = lengthPrefixed(lengthPrefixed(digestEntry))
        val certsSeq = lengthPrefixed(lengthPrefixed(certDer))
        val additionalAttrs = ByteArray(4) // uint32(0)

        val out = ByteArrayOutputStream()
        out.write(digestsSeq)
        out.write(certsSeq)
        out.write(additionalAttrs)
        return out.toByteArray()
    }

    private fun buildApkSigningBlock(
        signedData: ByteArray,
        signatureBytes: ByteArray,
        publicKeyDer: ByteArray
    ): ByteArray {
        val sigEntry = ByteBuffer.allocate(8 + signatureBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(SIG_ALG_RSA_PKCS1_V15_SHA256)
            .putInt(signatureBytes.size)
            .put(signatureBytes)
            .array()
        val signaturesSeq = lengthPrefixed(lengthPrefixed(sigEntry))

        val signerContent = ByteArrayOutputStream().apply {
            write(lengthPrefixed(signedData))
            write(signaturesSeq)
            write(lengthPrefixed(publicKeyDer))
        }.toByteArray()

        val v2BlockValue = lengthPrefixed(lengthPrefixed(signerContent))
        val pairLen = 4L + v2BlockValue.size.toLong()
        val pairsTotalLen = 8 + pairLen.toInt()
        val sizeOfBlock = pairsTotalLen.toLong() + 8L + 16L

        val totalBlockBytes = 8 + sizeOfBlock.toInt()
        val buf = ByteBuffer.allocate(totalBlockBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(sizeOfBlock)
        buf.putLong(pairLen)
        buf.putInt(APK_SIG_V2_BLOCK_ID)
        buf.put(v2BlockValue)
        buf.putLong(sizeOfBlock)
        buf.put(APK_SIG_BLOCK_MAGIC.toByteArray(StandardCharsets.US_ASCII))
        return buf.array()
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
        return ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(data.size)
            .put(data)
            .array()
    }

    private fun signSha256WithRsa(keyPair: KeyPair, data: ByteArray): ByteArray {
        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(keyPair.private)
        sig.update(data)
        return sig.sign()
    }

    internal fun generateRsaKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        return kpg.generateKeyPair()
    }

    /**
     * Generates a valid DER-encoded X.509 v3 self-signed certificate using pure ASN.1 DER encoding,
     * compatible with Android PackageManager and CertificateFactory.
     */
    internal fun buildSelfSignedX509Cert(keyPair: KeyPair, commonName: String): ByteArray {
        val cleanCn = commonName.replace(Regex("[^A-Za-z0-9 ._\\-]"), "").ifBlank { "Multi Browser Clone" }.take(48)

        // OIDs:
        // sha256WithRSAEncryption: 1.2.840.113549.1.1.11
        val sigAlgId = derSeq(
            derOid(byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b)),
            byteArrayOf(0x05, 0x00) // NULL
        )
        // commonName (2.5.4.3)
        val cnAttr = derSet(
            derSeq(
                derOid(byteArrayOf(0x55, 0x04, 0x03)),
                derUtf8String(cleanCn)
            )
        )
        val nameSeq = derSeq(cnAttr)

        // Validity: 2024-01-01 to 2050-01-01 (UTCTime YYMMDDHHMMSSZ)
        val validity = derSeq(
            derUtcTime("240101000000Z"),
            derUtcTime("500101000000Z")
        )

        val serialBytes = ByteArray(8).also { SecureRandom().nextBytes(it) }
        val serialInt = derInteger(BigInteger(1, serialBytes))
        val versionField = derExplicitTag(0, derInteger(BigInteger.valueOf(2))) // v3 = 2

        val tbsCert = derSeq(
            versionField,
            serialInt,
            sigAlgId,
            nameSeq, // issuer
            validity,
            nameSeq, // subject
            keyPair.public.encoded // SubjectPublicKeyInfo (already valid DER)
        )

        val sigBytes = signSha256WithRsa(keyPair, tbsCert)
        return derSeq(
            tbsCert,
            sigAlgId,
            derBitString(sigBytes)
        )
    }

    private fun derSeq(vararg items: ByteArray): ByteArray = derTag(0x30, concat(*items))
    private fun derSet(vararg items: ByteArray): ByteArray = derTag(0x31, concat(*items))
    private fun derExplicitTag(tagNum: Int, inner: ByteArray): ByteArray = derTag(0xA0 or tagNum, inner)
    private fun derOid(encodedOidBytes: ByteArray): ByteArray = derTag(0x06, encodedOidBytes)
    private fun derUtf8String(value: String): ByteArray = derTag(0x0C, value.toByteArray(StandardCharsets.UTF_8))
    private fun derUtcTime(utc: String): ByteArray = derTag(0x17, utc.toByteArray(StandardCharsets.US_ASCII))
    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())
    private fun derBitString(bytes: ByteArray): ByteArray {
        val body = ByteArray(bytes.size + 1)
        body[0] = 0 // unused bits = 0
        System.arraycopy(bytes, 0, body, 1, bytes.size)
        return derTag(0x03, body)
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val len = content.size
        val lenBytes = when {
            len < 128 -> byteArrayOf(len.toByte())
            len <= 0xFF -> byteArrayOf(0x81.toByte(), len.toByte())
            len <= 0xFFFF -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
            else -> byteArrayOf(
                0x83.toByte(),
                (len shr 16).toByte(),
                (len shr 8).toByte(),
                len.toByte()
            )
        }
        val out = ByteArray(1 + lenBytes.size + content.size)
        out[0] = tag.toByte()
        System.arraycopy(lenBytes, 0, out, 1, lenBytes.size)
        System.arraycopy(content, 0, out, 1 + lenBytes.size, content.size)
        return out
    }

    private fun concat(vararg arrays: ByteArray): ByteArray {
        var total = 0
        for (a in arrays) total += a.size
        val out = ByteArray(total)
        var pos = 0
        for (a in arrays) {
            System.arraycopy(a, 0, out, pos, a.size)
            pos += a.size
        }
        return out
    }

    private fun shouldStripSignatureEntry(name: String): Boolean {
        if (!name.startsWith("META-INF/")) return false
        val upper = name.uppercase()
        return upper == "META-INF/MANIFEST.MF" ||
            upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC") ||
            upper == "META-INF/STAMP" ||
            upper == "META-INF/STAMP-CERT-SHA256"
    }

    private fun deflateRaw(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED, true)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(maxOf(64, input.size / 2))
            val buf = ByteArray(32 * 1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count > 0) {
                    out.write(buf, 0, count)
                } else if (deflater.needsInput()) {
                    break
                }
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun buildLocalFileHeader(
        nameBytes: ByteArray,
        extraBytes: ByteArray,
        method: Int,
        flags: Int,
        crc: Long,
        compressedSize: Long,
        uncompressedSize: Long,
        dosTime: Int,
        dosDate: Int
    ): ByteArray {
        val buf = ByteBuffer.allocate(30 + nameBytes.size + extraBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x04034b50) // LFH signature
        buf.putShort(20.toShort()) // version needed
        buf.putShort(flags.toShort())
        buf.putShort(method.toShort())
        buf.putShort(dosTime.toShort())
        buf.putShort(dosDate.toShort())
        buf.putInt(crc.toInt())
        buf.putInt(compressedSize.toInt())
        buf.putInt(uncompressedSize.toInt())
        buf.putShort(nameBytes.size.toShort())
        buf.putShort(extraBytes.size.toShort())
        buf.put(nameBytes)
        if (extraBytes.isNotEmpty()) {
            buf.put(extraBytes)
        }
        return buf.array()
    }

    private fun buildEocd(entryCount: Int, cdSize: Int, cdOffset: Long): ByteArray {
        val buf = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(0x06054b50) // EOCD signature
        buf.putShort(0) // disk number
        buf.putShort(0) // cd start disk
        buf.putShort(entryCount.toShort())
        buf.putShort(entryCount.toShort())
        buf.putInt(cdSize)
        buf.putInt(cdOffset.toInt())
        buf.putShort(0) // comment length
        return buf.array()
    }

    private class CentralDirRecord(
        val nameBytes: ByteArray,
        val method: Int,
        val flags: Int,
        val crc: Long,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localHeaderOffset: Long,
        val dosTime: Int,
        val dosDate: Int
    ) {
        fun toByteArray(): ByteArray {
            val buf = ByteBuffer.allocate(46 + nameBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(0x02014b50) // CD header signature
            buf.putShort(20.toShort()) // version made by
            buf.putShort(20.toShort()) // version needed
            buf.putShort(flags.toShort())
            buf.putShort(method.toShort())
            buf.putShort(dosTime.toShort())
            buf.putShort(dosDate.toShort())
            buf.putInt(crc.toInt())
            buf.putInt(compressedSize.toInt())
            buf.putInt(uncompressedSize.toInt())
            buf.putShort(nameBytes.size.toShort())
            buf.putShort(0) // extra length
            buf.putShort(0) // comment length
            buf.putShort(0) // disk start
            buf.putShort(0) // internal attrs
            buf.putInt(0) // external attrs
            buf.putInt(localHeaderOffset.toInt())
            buf.put(nameBytes)
            return buf.array()
        }
    }
}
