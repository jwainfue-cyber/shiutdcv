package com.example.browser

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Rewrites compiled Android binary XML (AndroidManifest.xml) in-memory:
 * 1. Replaces every exact or dot-prefixed occurrence of [oldPackageName] with [newPackageName]
 *    (updating <manifest package>, <provider android:authorities>, dynamic permissions, etc.,
 *    while leaving com.example.* class names untouched).
 * 2. Appends [newAppLabel] to the string pool and points <application android:label> and
 *    MainActivity's android:label to it as a TYPE_STRING value.
 */
object AxmlManifestPatcher {

    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102

    private const val UTF8_FLAG = 0x0100
    private const val SORTED_FLAG = 0x0001

    private const val ATTR_LABEL_RES_ID = 0x01010001
    private const val ATTR_NAME_RES_ID = 0x01010003
    private const val TYPE_STRING = 0x03

    fun patchManifest(
        axmlBytes: ByteArray,
        oldPackageName: String,
        newPackageName: String,
        newAppLabel: String
    ): ByteArray {
        require(axmlBytes.size >= 8) { "Invalid AXML header" }
        val rootBuf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        val rootType = rootBuf.getShort(0).toInt() and 0xFFFF
        val rootHeaderSize = rootBuf.getShort(2).toInt() and 0xFFFF
        require(rootType == RES_XML_TYPE) { "Not a binary Android XML file (type=0x${rootType.toString(16)})" }

        // First chunk after XML header must be the string pool
        val poolStart = rootHeaderSize
        require(axmlBytes.size >= poolStart + 28) { "Missing AXML string pool" }
        val poolType = rootBuf.getShort(poolStart).toInt() and 0xFFFF
        require(poolType == RES_STRING_POOL_TYPE) { "Expected string pool chunk at offset $poolStart" }

        val poolHeaderSize = rootBuf.getShort(poolStart + 2).toInt() and 0xFFFF
        val poolChunkSize = rootBuf.getInt(poolStart + 4)
        val stringCount = rootBuf.getInt(poolStart + 8)
        val styleCount = rootBuf.getInt(poolStart + 12)
        val flags = rootBuf.getInt(poolStart + 16)
        val stringsStartRel = rootBuf.getInt(poolStart + 20)
        val stylesStartRel = rootBuf.getInt(poolStart + 24)
        val isUtf8 = (flags and UTF8_FLAG) != 0

        val stringOffsetsPos = poolStart + poolHeaderSize
        val originalStrings = ArrayList<String>(stringCount + 1)
        val stringsBase = poolStart + stringsStartRel
        for (i in 0 until stringCount) {
            val relOff = rootBuf.getInt(stringOffsetsPos + i * 4)
            val strPos = stringsBase + relOff
            originalStrings.add(readPoolString(axmlBytes, strPos, isUtf8))
        }

        // Preserve any raw style span data verbatim
        val styleOffsetsBytes = if (styleCount > 0) {
            val pos = stringOffsetsPos + stringCount * 4
            axmlBytes.copyOfRange(pos, pos + styleCount * 4)
        } else {
            ByteArray(0)
        }
        val styleDataBytes = if (styleCount > 0 && stylesStartRel > 0) {
            val start = poolStart + stylesStartRel
            val end = poolStart + poolChunkSize
            if (end > start) axmlBytes.copyOfRange(start, end) else ByteArray(0)
        } else {
            ByteArray(0)
        }

        // Rewrite package references in-place (keeping indices identical so resourceMap stays valid)
        val patchedStrings = ArrayList<String>(stringCount + 1)
        for (s in originalStrings) {
            val updated = when {
                s == oldPackageName -> newPackageName
                s.startsWith("$oldPackageName.") -> newPackageName + s.substring(oldPackageName.length)
                else -> s
            }
            patchedStrings.add(updated)
        }
        val newLabelIdx = patchedStrings.size
        patchedStrings.add(newAppLabel)

        // Rebuild the string pool chunk
        val newPoolChunk = buildStringPoolChunk(
            strings = patchedStrings,
            styleCount = styleCount,
            styleOffsetsBytes = styleOffsetsBytes,
            styleDataBytes = styleDataBytes,
            flags = flags and SORTED_FLAG.inv(),
            isUtf8 = isUtf8
        )

        // Copy & patch the remaining XML chunks (resourceMap + XML tree nodes)
        val restStart = poolStart + poolChunkSize
        val restBytes = axmlBytes.copyOfRange(restStart, axmlBytes.size)
        patchXmlTreeChunks(
            restBytes = restBytes,
            strings = patchedStrings,
            newLabelIdx = newLabelIdx
        )

        val totalSize = rootHeaderSize + newPoolChunk.size + restBytes.size
        val out = ByteArray(totalSize)
        System.arraycopy(axmlBytes, 0, out, 0, rootHeaderSize)
        ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).putInt(4, totalSize)
        System.arraycopy(newPoolChunk, 0, out, rootHeaderSize, newPoolChunk.size)
        System.arraycopy(restBytes, 0, out, rootHeaderSize + newPoolChunk.size, restBytes.size)
        return out
    }

    private fun readPoolString(data: ByteArray, offset: Int, isUtf8: Boolean): String {
        var pos = offset
        return if (isUtf8) {
            // Two lengths: UTF-16 char count, then UTF-8 byte count
            val firstCharLen = data[pos++].toInt() and 0xFF
            if ((firstCharLen and 0x80) != 0) {
                pos++
            }
            var byteLen = data[pos++].toInt() and 0xFF
            if ((byteLen and 0x80) != 0) {
                val low = data[pos++].toInt() and 0xFF
                byteLen = ((byteLen and 0x7F) shl 8) or low
            }
            String(data, pos, byteLen, StandardCharsets.UTF_8)
        } else {
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            var charLen = buf.getShort(pos).toInt() and 0xFFFF
            pos += 2
            if ((charLen and 0x8000) != 0) {
                val low = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                charLen = ((charLen and 0x7FFF) shl 16) or low
            }
            String(data, pos, charLen * 2, StandardCharsets.UTF_16LE)
        }
    }

    private fun buildStringPoolChunk(
        strings: List<String>,
        styleCount: Int,
        styleOffsetsBytes: ByteArray,
        styleDataBytes: ByteArray,
        flags: Int,
        isUtf8: Boolean
    ): ByteArray {
        val strCount = strings.size
        val strOffsets = IntArray(strCount)
        val strDataOut = ByteArrayOutputStream()

        for (i in 0 until strCount) {
            strOffsets[i] = strDataOut.size()
            val s = strings[i]
            if (isUtf8) {
                writeLength8(strDataOut, s.length)
                val utf8 = s.toByteArray(StandardCharsets.UTF_8)
                writeLength8(strDataOut, utf8.size)
                strDataOut.write(utf8)
                strDataOut.write(0)
            } else {
                writeLength16(strDataOut, s.length)
                strDataOut.write(s.toByteArray(StandardCharsets.UTF_16LE))
                strDataOut.write(0)
                strDataOut.write(0)
            }
        }

        // Pad string data to 4-byte boundary
        while (strDataOut.size() % 4 != 0) {
            strDataOut.write(0)
        }
        val strDataBytes = strDataOut.toByteArray()

        val headerSize = 28
        val offsetsSize = strCount * 4 + styleCount * 4
        val stringsStartRel = headerSize + offsetsSize
        val stylesStartRel = if (styleCount > 0 && styleDataBytes.isNotEmpty()) {
            stringsStartRel + strDataBytes.size
        } else {
            0
        }
        var totalSize = stringsStartRel + strDataBytes.size + styleDataBytes.size
        val trailingPad = (4 - (totalSize % 4)) % 4
        totalSize += trailingPad

        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(RES_STRING_POOL_TYPE.toShort())
        buf.putShort(headerSize.toShort())
        buf.putInt(totalSize)
        buf.putInt(strCount)
        buf.putInt(styleCount)
        buf.putInt(flags)
        buf.putInt(stringsStartRel)
        buf.putInt(stylesStartRel)
        for (off in strOffsets) {
            buf.putInt(off)
        }
        if (styleOffsetsBytes.isNotEmpty()) {
            buf.put(styleOffsetsBytes)
        }
        buf.put(strDataBytes)
        if (styleDataBytes.isNotEmpty()) {
            buf.put(styleDataBytes)
        }
        return buf.array()
    }

    private fun writeLength8(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x80) {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len and 0x7F)
        }
    }

    private fun writeLength16(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x8000) {
            val high = ((len shr 16) and 0x7FFF) or 0x8000
            val low = len and 0xFFFF
            out.write(high and 0xFF)
            out.write((high shr 8) and 0xFF)
            out.write(low and 0xFF)
            out.write((low shr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
    }

    private fun patchXmlTreeChunks(
        restBytes: ByteArray,
        strings: List<String>,
        newLabelIdx: Int
    ) {
        val buf = ByteBuffer.wrap(restBytes).order(ByteOrder.LITTLE_ENDIAN)
        var resourceMap = IntArray(0)
        var pos = 0

        while (pos + 8 <= restBytes.size) {
            val chunkType = buf.getShort(pos).toInt() and 0xFFFF
            val headerSize = buf.getShort(pos + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(pos + 4)
            if (chunkSize <= 0 || pos + chunkSize > restBytes.size) break

            if (chunkType == RES_XML_RESOURCE_MAP_TYPE) {
                val count = (chunkSize - headerSize) / 4
                resourceMap = IntArray(count)
                for (i in 0 until count) {
                    resourceMap[i] = buf.getInt(pos + headerSize + i * 4)
                }
            } else if (chunkType == RES_XML_START_ELEMENT_TYPE && chunkSize >= headerSize + 20) {
                val attrExtStart = pos + headerSize
                val elemNameIdx = buf.getInt(attrExtStart + 4)
                val elemName = strings.getOrNull(elemNameIdx).orEmpty()
                val attrStart = buf.getShort(attrExtStart + 8).toInt() and 0xFFFF
                val attrSize = buf.getShort(attrExtStart + 10).toInt() and 0xFFFF
                val attrCount = buf.getShort(attrExtStart + 12).toInt() and 0xFFFF

                val shouldCheckLabel = when (elemName) {
                    "application" -> true
                    "activity" -> {
                        var isMainActivity = false
                        for (i in 0 until attrCount) {
                            val attrPos = attrExtStart + attrStart + i * attrSize
                            if (attrPos + 20 > pos + chunkSize) break
                            val attrNameIdx = buf.getInt(attrPos + 4)
                            val isNameAttr = (attrNameIdx in resourceMap.indices && resourceMap[attrNameIdx] == ATTR_NAME_RES_ID) ||
                                strings.getOrNull(attrNameIdx) == "name"
                            if (isNameAttr) {
                                val valIdx = buf.getInt(attrPos + 16)
                                val valStr = strings.getOrNull(valIdx).orEmpty()
                                if (valStr.endsWith("MainActivity")) {
                                    isMainActivity = true
                                    break
                                }
                            }
                        }
                        isMainActivity
                    }
                    else -> false
                }

                if (shouldCheckLabel) {
                    for (i in 0 until attrCount) {
                        val attrPos = attrExtStart + attrStart + i * attrSize
                        if (attrPos + 20 > pos + chunkSize) break
                        val attrNameIdx = buf.getInt(attrPos + 4)
                        val isLabelAttr = (attrNameIdx in resourceMap.indices && resourceMap[attrNameIdx] == ATTR_LABEL_RES_ID) ||
                            strings.getOrNull(attrNameIdx) == "label"
                        if (isLabelAttr) {
                            buf.putInt(attrPos + 8, newLabelIdx) // rawValue
                            buf.putShort(attrPos + 12, 8.toShort()) // Res_value.size
                            buf.put(attrPos + 14, 0.toByte()) // Res_value.res0
                            buf.put(attrPos + 15, TYPE_STRING.toByte()) // Res_value.dataType
                            buf.putInt(attrPos + 16, newLabelIdx) // Res_value.data
                        }
                    }
                }
            }

            pos += chunkSize
        }
    }
}
