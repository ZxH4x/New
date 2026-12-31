package com.sinan.ffgodmode

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object PacketDecoder {
    @Volatile var sessionKey: ByteArray? = null
    @Volatile var sessionIv: ByteArray? = null

    data class DecodeResult(
        val aesUsed: String?,
        val plainBytes: ByteArray?,
        val plainHex: String?,
        val protobufFlat: Map<String, Any>?,
        val protobufTree: Any?
    )

    private fun aesDecrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray? {
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            val keySpec = SecretKeySpec(key, "AES")
            val ivSpec = IvParameterSpec(iv)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
            cipher.doFinal(data)
        } catch (_: Exception) { null }
    }

    fun tryDecrypt(raw: ByteArray, isMajorLogin: Boolean = false): Triple<String?, ByteArray?, String?> {
        val offset = if (isMajorLogin) Constants.MAJOR_LOGIN_OFFSET else 0
        val candidates = mutableListOf<Pair<String, ByteArray>>()

        for (off in Constants.AES_OFFSETS) {
            val start = offset + off
            if (start >= raw.size) continue
            val slice = raw.copyOfRange(start, raw.size)
            val dec = aesDecrypt(slice, Constants.AES_KEY, Constants.AES_IV)
            if (dec != null && dec.isNotEmpty()) candidates.add("static@$start" to dec)
        }

        val sk = sessionKey
        val sv = sessionIv
        if (sk != null && sv != null) {
            for (off in Constants.AES_OFFSETS) {
                val start = offset + off
                if (start >= raw.size) continue
                val slice = raw.copyOfRange(start, raw.size)
                val dec = aesDecrypt(slice, sk, sv)
                if (dec != null && dec.isNotEmpty()) candidates.add("session@$start" to dec)
            }
        }

        val best = candidates.maxByOrNull { it.second.size } ?: return Triple(null, null, null)
        return Triple(best.first, best.second, best.second.toHexString())
    }

    fun decodeProtobuf(data: ByteArray): Pair<Map<String, Any>, Any?> {
        val flat = mutableMapOf<String, Any>()
        val tree = mutableListOf<Map<String, Any>>()
        var idx = 0
        var fieldCount = 0

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (idx < data.size) {
                val b = data[idx++].toLong() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0L) break
                shift += 7
            }
            return result
        }

        while (idx < data.size && fieldCount < 200) {
            val tag = try { readVarint() } catch (_: Exception) { break }
            if (tag == 0L) break
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            val entry = mutableMapOf<String, Any>("field" to fieldNum, "wire" to wireType)

            when (wireType) {
                0 -> {
                    val v = readVarint()
                    entry["type"] = "varint"
                    entry["value"] = v
                    flat["f${fieldNum}_int"] = v
                }
                1 -> {
                    if (idx + 8 > data.size) break
                    val bytes = data.copyOfRange(idx, idx + 8); idx += 8
                    entry["type"] = "64bit"
                    entry["value"] = bytes.toHexString()
                    flat["f${fieldNum}_64b"] = bytes.toHexString()
                }
                2 -> {
                    val len = readVarint().toInt()
                    if (len < 0 || idx + len > data.size) break
                    val bytes = data.copyOfRange(idx, idx + len); idx += len
                    val str = try {
                        val s = bytes.toString(Charsets.UTF_8)
                        if (s.all { it.code in 32..126 || it == '\n' || it == '\r' }) s else null
                    } catch (_: Exception) { null }
                    if (str != null && str.isNotBlank()) {
                        entry["type"] = "string"
                        entry["value"] = str
                        flat["f${fieldNum}_str"] = str
                    } else {
                        entry["type"] = "bytes"
                        entry["value"] = bytes.toHexString()
                        entry["len"] = len
                        flat["f${fieldNum}_bytes"] = bytes.toHexString()
                        if (len > 2) {
                            val nested = try { decodeProtobuf(bytes).first } catch (_: Exception) { null }
                            if (nested != null && nested.isNotEmpty()) entry["nested"] = nested
                        }
                    }
                }
                5 -> {
                    if (idx + 4 > data.size) break
                    val bytes = data.copyOfRange(idx, idx + 4); idx += 4
                    entry["type"] = "32bit"
                    entry["value"] = bytes.toHexString()
                    flat["f${fieldNum}_32b"] = bytes.toHexString()
                }
                else -> break
            }
            tree.add(entry)
            fieldCount++
        }
        return Pair(flat, if (tree.isEmpty()) null else tree)
    }

    fun decode(raw: ByteArray, isMajorLogin: Boolean = false): DecodeResult {
        val (aesUsed, plain, plainHex) = tryDecrypt(raw, isMajorLogin)
        val (flat, tree) = if (plain != null && plain.size > 2) decodeProtobuf(plain) else Pair(emptyMap(), null)
        return DecodeResult(aesUsed, plain, plainHex, flat.ifEmpty { null }, tree)
    }

    fun parseTcpType(data: ByteArray): String? {
        if (data.size < 2) return null
        val t = ((data[1].toInt() and 0xFF) shl 8) or (data[0].toInt() and 0xFF)
        return t.toString(16).padStart(4, '0')
    }

    fun parseUdpMsgId(data: ByteArray, offset: Int = 0): Int? {
        if (data.size < offset + 2) return null
        return ((data[offset + 1].toInt() and 0xFF) shl 8) or (data[offset].toInt() and 0xFF)
    }
}

fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
