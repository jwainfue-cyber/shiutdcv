package com.example

import com.example.browser.ApkCloneManager
import com.example.browser.ApkV2Signer
import com.example.browser.AxmlManifestPatcher
import com.example.browser.PrivacyFingerprintShield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ApkClonerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `axml patcher rewrites package id, authorities, and application plus MainActivity labels in UTF-8 and UTF-16LE`() {
        val oldPkg = "com.aistudio.multibrowser.m7x4kp"
        val newPkg = "com.aistudio.multibrowser.c99test"
        val newLabel = "Multi Browser 2"

        for (utf8 in listOf(true, false)) {
            val rawAxml = buildSyntheticManifestAxml(oldPkg = oldPkg, utf8 = utf8)
            val patchedAxml = AxmlManifestPatcher.patchManifest(
                axmlBytes = rawAxml,
                oldPackageName = oldPkg,
                newPackageName = newPkg,
                newAppLabel = newLabel
            )

            val parsed = parseSyntheticAxml(patchedAxml)
            assertTrue("Expected new package ID in string pool (utf8=$utf8)", newPkg in parsed.strings)
            assertFalse("Old package ID should be replaced (utf8=$utf8)", oldPkg in parsed.strings)
            assertTrue(
                "Provider authority should use new package ID",
                "$newPkg.telegrambridge" in parsed.strings
            )
            assertTrue(
                "Dynamic permission should use new package ID",
                "$newPkg.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" in parsed.strings
            )
            assertTrue(
                "Internal activity class name must remain com.example.MainActivity",
                "com.example.MainActivity" in parsed.strings
            )
            assertTrue(
                "New app label must be appended to string pool",
                newLabel in parsed.strings
            )

            // Verify <application android:label> and MainActivity android:label point to newLabel as TYPE_STRING (0x03)
            val appElem = parsed.elements.first { it.name == "application" }
            val appLabelAttr = appElem.attrs.first { it.name == "label" }
            assertEquals(0x03, appLabelAttr.dataType)
            assertEquals(newLabel, parsed.strings[appLabelAttr.data])

            val mainActElem = parsed.elements.first {
                it.name == "activity" && it.attrs.any { a -> a.name == "name" && parsed.strings[a.data] == "com.example.MainActivity" }
            }
            val mainActLabel = mainActElem.attrs.first { it.name == "label" }
            assertEquals(0x03, mainActLabel.dataType)
            assertEquals(newLabel, parsed.strings[mainActLabel.data])

            // Secondary activity should retain its reference type/value
            val otherActElem = parsed.elements.first {
                it.name == "activity" && it.attrs.any { a -> a.name == "name" && parsed.strings[a.data] == "com.example.TelegramActivity" }
            }
            val otherActLabel = otherActElem.attrs.first { it.name == "label" }
            assertEquals(0x01, otherActLabel.dataType)
        }
    }

    @Test
    fun `apk v2 signer strips old signatures, aligns stored entries, builds valid X509 cert, and embeds v2 block`() {
        val oldPkg = "com.aistudio.multibrowser.m7x4kp"
        val newPkg = "com.aistudio.multibrowser.c123ab"
        val newLabel = "Multi Browser 2"

        val sourceApk = tempFolder.newFile("base.apk")
        val signedApk = tempFolder.newFile("clone-signed.apk")

        val syntheticManifest = buildSyntheticManifestAxml(oldPkg = oldPkg, utf8 = true)
        val arscBytes = ByteArray(128) { (it * 7).toByte() }
        val soBytes = ByteArray(512) { (it * 13).toByte() }

        ZipOutputStream(FileOutputStream(sourceApk)).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(syntheticManifest)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
            zos.write("Manifest-Version: 1.0\r\n".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("META-INF/CERT.RSA"))
            zos.write(byteArrayOf(1, 2, 3, 4))
            zos.closeEntry()

            val arscEntry = ZipEntry("resources.arsc").apply {
                method = ZipEntry.STORED
                size = arscBytes.size.toLong()
                compressedSize = arscBytes.size.toLong()
                crc = CRC32().apply { update(arscBytes) }.value
            }
            zos.putNextEntry(arscEntry)
            zos.write(arscBytes)
            zos.closeEntry()

            val soEntry = ZipEntry("lib/arm64-v8a/libtest.so").apply {
                method = ZipEntry.STORED
                size = soBytes.size.toLong()
                compressedSize = soBytes.size.toLong()
                crc = CRC32().apply { update(soBytes) }.value
            }
            zos.putNextEntry(soEntry)
            zos.write(soBytes)
            zos.closeEntry()
        }

        // Verify self-signed X.509 cert builds and parses cleanly
        val keyPair = ApkV2Signer.generateRsaKeyPair()
        val certDer = ApkV2Signer.buildSelfSignedX509Cert(keyPair, newLabel)
        val parsedCert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        assertTrue(parsedCert.subjectX500Principal.name.contains(newLabel))
        parsedCert.verify(keyPair.public)

        // Repackage & v2-sign the synthetic APK
        ApkV2Signer.repackageAndSign(
            sourceApk = sourceApk,
            outputSignedApk = signedApk,
            oldPackageName = oldPkg,
            newPackageName = newPkg,
            newAppLabel = newLabel
        )

        ZipFile(signedApk).use { zip ->
            assertNull("Old MANIFEST.MF should be stripped", zip.getEntry("META-INF/MANIFEST.MF"))
            assertNull("Old CERT.RSA should be stripped", zip.getEntry("META-INF/CERT.RSA"))

            val manifestOut = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
            val parsedManifest = parseSyntheticAxml(manifestOut)
            assertTrue(newPkg in parsedManifest.strings)
            assertTrue(newLabel in parsedManifest.strings)

            val arscOut = zip.getEntry("resources.arsc")!!
            assertEquals(ZipEntry.STORED, arscOut.method)
            val soOut = zip.getEntry("lib/arm64-v8a/libtest.so")!!
            assertEquals(ZipEntry.STORED, soOut.method)
        }

        // Verify 4-byte alignment for resources.arsc, 4096-byte alignment for .so, and APK Sig Block 42
        verifyAlignmentAndV2Block(signedApk)
        verifyWithSdkApksignerIfAvailable(signedApk)
    }

    private fun verifyWithSdkApksignerIfAvailable(apk: File) {
        val sdkRoot = System.getenv("ANDROID_SDK_ROOT")
            ?: System.getenv("ANDROID_HOME")
            ?: "/opt/android/sdk"
        val buildToolsDir = File(sdkRoot, "build-tools")
        val apksigner = buildToolsDir.listFiles()
            ?.sortedByDescending { it.name }
            ?.map { File(it, "apksigner") }
            ?.firstOrNull { it.isFile && it.canExecute() }
            ?: return

        val proc = ProcessBuilder(
            apksigner.absolutePath,
            "verify",
            "--min-sdk-version", "24",
            "--max-sdk-version", "36",
            "--verbose",
            apk.absolutePath
        ).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        val exit = proc.waitFor()
        assertEquals("apksigner verify failed:\n$output", 0, exit)
        assertTrue("Expected v2 signature verified in apksigner output:\n$output", output.contains("Verified using v2 scheme (APK Signature Scheme v2): true"))
    }

    @Test
    fun `real debug apk clones cleanly with valid v2 signature and patched manifest when built`() {
        val candidatePaths = listOf(
            File("build/outputs/apk/debug/app-debug.apk"),
            File("app/build/outputs/apk/debug/app-debug.apk")
        )
        val realDebugApk = candidatePaths.firstOrNull { it.isFile && it.length() > 0L } ?: return

        val clonedApk = tempFolder.newFile("real-clone.apk")
        ApkV2Signer.repackageAndSign(
            sourceApk = realDebugApk,
            outputSignedApk = clonedApk,
            oldPackageName = "com.aistudio.multibrowser.m7x4kp",
            newPackageName = "com.aistudio.multibrowser.c88real",
            newAppLabel = "Multi Browser 2"
        )

        verifyWithSdkApksignerIfAvailable(clonedApk)

        val sdkRoot = System.getenv("ANDROID_SDK_ROOT")
            ?: System.getenv("ANDROID_HOME")
            ?: "/opt/android/sdk"
        val aapt2 = File(sdkRoot, "build-tools").listFiles()
            ?.sortedByDescending { it.name }
            ?.map { File(it, "aapt2") }
            ?.firstOrNull { it.isFile && it.canExecute() }
        if (aapt2 != null) {
            val proc = ProcessBuilder(aapt2.absolutePath, "dump", "badging", clonedApk.absolutePath)
                .redirectErrorStream(true)
                .start()
            val badging = proc.inputStream.bufferedReader().readText()
            assertEquals("aapt2 dump badging failed:\n$badging", 0, proc.waitFor())
            assertTrue(
                "Expected patched package ID in badging:\n$badging",
                badging.contains("package: name='com.aistudio.multibrowser.c88real'")
            )
            assertTrue(
                "Expected patched app label in badging:\n$badging",
                badging.contains("application-label:'Multi Browser 2'")
            )
            assertTrue(
                "Expected preserved MainActivity in badging:\n$badging",
                badging.contains("launchable-activity: name='com.example.MainActivity'")
            )
        }
    }

    @Test
    fun `clone manager identity validation enforces format, uniqueness, and label length`() {
        val currentPkg = "com.aistudio.multibrowser.m7x4kp"
        assertNull(ApkCloneManager.validateIdentity(currentPkg, "com.aistudio.multibrowser.c123ab", "Multi Browser 2"))

        assertNotNull(ApkCloneManager.validateIdentity(currentPkg, currentPkg, "Multi Browser 2"))
        assertNotNull(ApkCloneManager.validateIdentity(currentPkg, "Invalid.Pkg", "Multi Browser 2"))
        assertNotNull(ApkCloneManager.validateIdentity(currentPkg, "singleword", "Multi Browser 2"))
        assertNotNull(ApkCloneManager.validateIdentity(currentPkg, "com.aistudio.multibrowser.c2", ""))
        assertNotNull(ApkCloneManager.validateIdentity(currentPkg, "com.aistudio.multibrowser.c2", "A".repeat(31)))
        assertNull(ApkCloneManager.validateIdentity(currentPkg, "com.aistudio.multibrowser.clone_2", "Multi Work"))
    }

    @Test
    fun `document start script toggles camera permission state between denied and granted`() {
        val disabledScript = PrivacyFingerprintShield.buildDocumentStartScript(
            userAgentString = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 Chrome/135.0.0.0 Mobile Safari/537.36",
            identitySeed = 42L,
            cameraEnabled = false
        )
        assertTrue(disabledScript.contains("const allowCamera = false;"))
        assertTrue(disabledScript.contains("const camState = 'denied';"))

        val enabledScript = PrivacyFingerprintShield.buildDocumentStartScript(
            userAgentString = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 Chrome/135.0.0.0 Mobile Safari/537.36",
            identitySeed = 42L,
            cameraEnabled = true
        )
        assertTrue(enabledScript.contains("const allowCamera = true;"))
        assertTrue(enabledScript.contains("const camState = 'granted';"))
    }

    private fun verifyAlignmentAndV2Block(apk: File) {
        val bytes = apk.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // Locate EOCD at the end (no ZIP comment)
        val eocdPos = bytes.size - 22
        assertEquals(0x06054b50, buf.getInt(eocdPos))
        val cdOffset = buf.getInt(eocdPos + 16).toLong() and 0xFFFFFFFFL
        assertTrue(cdOffset > 24 && cdOffset < eocdPos)

        // Verify APK Sig Block 42 immediately before Central Directory
        val magicStart = cdOffset.toInt() - 16
        val magic = String(bytes, magicStart, 16, StandardCharsets.US_ASCII)
        assertEquals("APK Sig Block 42", magic)
        val sizeOfBlockBottom = buf.getLong(magicStart - 8)
        val blockStart = (cdOffset - sizeOfBlockBottom - 8).toInt()
        assertTrue(blockStart > 0)
        val sizeOfBlockTop = buf.getLong(blockStart)
        assertEquals(sizeOfBlockBottom, sizeOfBlockTop)

        val pairLen = buf.getLong(blockStart + 8)
        assertTrue(pairLen > 4)
        val blockId = buf.getInt(blockStart + 16)
        assertEquals(0x7109871a, blockId)

        // Walk Local File Headers inside [0, blockStart) to verify STORED entry data alignment
        var pos = 0
        var checkedArsc = false
        var checkedSo = false
        while (pos + 30 <= blockStart) {
            val sig = buf.getInt(pos)
            assertEquals("Expected LFH signature at $pos", 0x04034b50, sig)
            val compSize = buf.getInt(pos + 18)
            val nameLen = buf.getShort(pos + 26).toInt() and 0xFFFF
            val extraLen = buf.getShort(pos + 28).toInt() and 0xFFFF
            val name = String(bytes, pos + 30, nameLen, StandardCharsets.UTF_8)
            val dataOffset = pos + 30 + nameLen + extraLen
            if (name == "resources.arsc") {
                assertEquals("resources.arsc must be 4-byte aligned", 0, dataOffset % 4)
                checkedArsc = true
            } else if (name.endsWith(".so")) {
                assertEquals(".so lib must be 4096-byte aligned", 0, dataOffset % 4096)
                checkedSo = true
            }
            pos = dataOffset + compSize
        }
        assertTrue(checkedArsc)
        assertTrue(checkedSo)
    }

    // --- Minimal binary AXML builder & parser for testing ---

    private data class ParsedAttr(val name: String, val dataType: Int, val data: Int)
    private data class ParsedElement(val name: String, val attrs: List<ParsedAttr>)
    private data class ParsedAxml(val strings: List<String>, val elements: List<ParsedElement>)

    private fun buildSyntheticManifestAxml(oldPkg: String, utf8: Boolean): ByteArray {
        val strings = listOf(
            "package",                                              // 0
            "label",                                                // 1
            "name",                                                 // 2
            "authorities",                                          // 3
            "manifest",                                             // 4
            "application",                                          // 5
            "activity",                                             // 6
            "provider",                                             // 7
            "permission",                                           // 8
            oldPkg,                                                 // 9
            "$oldPkg.telegrambridge",                               // 10
            "$oldPkg.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",     // 11
            "com.example.MainActivity",                             // 12
            "com.example.TelegramActivity",                         // 13
            "http://schemas.android.com/apk/res/android"            // 14
        )
        val resIds = intArrayOf(
            0,          // 0: package
            0x01010001, // 1: android:label
            0x01010003, // 2: android:name
            0x01010018  // 3: android:authorities
        )

        val stringPool = encodeStringPool(strings, utf8)
        val resMap = encodeResourceMap(resIds)
        val elements = ByteArrayOutputStream().apply {
            // <manifest package=oldPkg>
            write(encodeStartElement("manifest", strings, listOf(Triple(-1, 0, AttrVal(0x03, 9)))))
            // <permission android:name="$oldPkg.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" />
            write(encodeStartElement("permission", strings, listOf(Triple(14, 2, AttrVal(0x03, 11)))))
            // <application android:label=@string/app_name (TYPE_REFERENCE=0x01)>
            write(encodeStartElement("application", strings, listOf(Triple(14, 1, AttrVal(0x01, 0x7f0b0001)))))
            // <activity android:name="com.example.MainActivity" android:label=@string/app_name />
            write(
                encodeStartElement(
                    "activity",
                    strings,
                    listOf(
                        Triple(14, 2, AttrVal(0x03, 12)),
                        Triple(14, 1, AttrVal(0x01, 0x7f0b0001))
                    )
                )
            )
            // <activity android:name="com.example.TelegramActivity" android:label=@string/tg />
            write(
                encodeStartElement(
                    "activity",
                    strings,
                    listOf(
                        Triple(14, 2, AttrVal(0x03, 13)),
                        Triple(14, 1, AttrVal(0x01, 0x7f0b0002))
                    )
                )
            )
            // <provider android:authorities="$oldPkg.telegrambridge" />
            write(encodeStartElement("provider", strings, listOf(Triple(14, 3, AttrVal(0x03, 10)))))
        }.toByteArray()

        val totalSize = 8 + stringPool.size + resMap.size + elements.size
        return ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0003.toShort())
            putShort(8.toShort())
            putInt(totalSize)
            put(stringPool)
            put(resMap)
            put(elements)
        }.array()
    }

    private data class AttrVal(val type: Int, val data: Int)

    private fun encodeStringPool(strings: List<String>, utf8: Boolean): ByteArray {
        val offsets = IntArray(strings.size)
        val dataOut = ByteArrayOutputStream()
        for (i in strings.indices) {
            offsets[i] = dataOut.size()
            val s = strings[i]
            if (utf8) {
                dataOut.write(s.length)
                val b = s.toByteArray(StandardCharsets.UTF_8)
                dataOut.write(b.size)
                dataOut.write(b)
                dataOut.write(0)
            } else {
                dataOut.write(s.length and 0xFF)
                dataOut.write((s.length shr 8) and 0xFF)
                dataOut.write(s.toByteArray(StandardCharsets.UTF_16LE))
                dataOut.write(0)
                dataOut.write(0)
            }
        }
        while (dataOut.size() % 4 != 0) dataOut.write(0)
        val dataBytes = dataOut.toByteArray()
        val stringsStart = 28 + strings.size * 4
        val chunkSize = stringsStart + dataBytes.size
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001.toShort())
            putShort(28.toShort())
            putInt(chunkSize)
            putInt(strings.size)
            putInt(0)
            putInt(if (utf8) 0x0100 else 0)
            putInt(stringsStart)
            putInt(0)
            offsets.forEach { putInt(it) }
            put(dataBytes)
        }.array()
    }

    private fun encodeResourceMap(resIds: IntArray): ByteArray {
        val size = 8 + resIds.size * 4
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0180.toShort())
            putShort(8.toShort())
            putInt(size)
            resIds.forEach { putInt(it) }
        }.array()
    }

    private fun encodeStartElement(
        name: String,
        strings: List<String>,
        attrs: List<Triple<Int, Int, AttrVal>>
    ): ByteArray {
        val headerSize = 16
        val extSize = 20
        val chunkSize = headerSize + extSize + attrs.size * 20
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0102.toShort())
            putShort(headerSize.toShort())
            putInt(chunkSize)
            putInt(1) // lineNumber
            putInt(-1) // comment

            putInt(-1) // ns
            putInt(strings.indexOf(name))
            putShort(20.toShort()) // attrStart
            putShort(20.toShort()) // attrSize
            putShort(attrs.size.toShort()) // attrCount
            putShort(0) // idIndex
            putShort(0) // classIndex
            putShort(0) // styleIndex

            for ((nsIdx, nameIdx, valInfo) in attrs) {
                putInt(nsIdx)
                putInt(nameIdx)
                putInt(if (valInfo.type == 0x03) valInfo.data else -1) // rawValue
                putShort(8.toShort()) // size
                put(0.toByte()) // res0
                put(valInfo.type.toByte())
                putInt(valInfo.data)
            }
        }.array()
    }

    private fun parseSyntheticAxml(axml: ByteArray): ParsedAxml {
        val buf = ByteBuffer.wrap(axml).order(ByteOrder.LITTLE_ENDIAN)
        val rootHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val poolStart = rootHeaderSize
        val poolChunkSize = buf.getInt(poolStart + 4)
        val stringCount = buf.getInt(poolStart + 8)
        val flags = buf.getInt(poolStart + 16)
        val isUtf8 = (flags and 0x0100) != 0
        val stringsBase = poolStart + buf.getInt(poolStart + 20)
        val offsetsStart = poolStart + (buf.getShort(poolStart + 2).toInt() and 0xFFFF)

        val strings = (0 until stringCount).map { i ->
            var p = stringsBase + buf.getInt(offsetsStart + i * 4)
            if (isUtf8) {
                val cLen = axml[p++].toInt() and 0xFF
                if ((cLen and 0x80) != 0) p++
                var bLen = axml[p++].toInt() and 0xFF
                if ((bLen and 0x80) != 0) bLen = ((bLen and 0x7F) shl 8) or (axml[p++].toInt() and 0xFF)
                String(axml, p, bLen, StandardCharsets.UTF_8)
            } else {
                var cLen = buf.getShort(p).toInt() and 0xFFFF
                p += 2
                if ((cLen and 0x8000) != 0) {
                    val low = buf.getShort(p).toInt() and 0xFFFF
                    p += 2
                    cLen = ((cLen and 0x7FFF) shl 16) or low
                }
                String(axml, p, cLen * 2, StandardCharsets.UTF_16LE)
            }
        }

        val elements = mutableListOf<ParsedElement>()
        var pos = poolStart + poolChunkSize
        while (pos + 8 <= axml.size) {
            val type = buf.getShort(pos).toInt() and 0xFFFF
            val headerSize = buf.getShort(pos + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(pos + 4)
            if (type == 0x0102) {
                val ext = pos + headerSize
                val elemName = strings[buf.getInt(ext + 4)]
                val attrStart = buf.getShort(ext + 8).toInt() and 0xFFFF
                val attrSize = buf.getShort(ext + 10).toInt() and 0xFFFF
                val attrCount = buf.getShort(ext + 12).toInt() and 0xFFFF
                val attrs = (0 until attrCount).map { idx ->
                    val a = ext + attrStart + idx * attrSize
                    val attrName = strings[buf.getInt(a + 4)]
                    val dataType = buf.get(a + 15).toInt() and 0xFF
                    val data = buf.getInt(a + 16)
                    ParsedAttr(attrName, dataType, data)
                }
                elements.add(ParsedElement(elemName, attrs))
            }
            pos += chunkSize
        }
        return ParsedAxml(strings, elements)
    }
}
