package com.qingye.reader.data

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object TextDecoder {
    data class Decoded(val text: String, val charset: String)

    fun decode(bytes: ByteArray): Decoded {
        if (bytes.isEmpty()) return Decoded("", "UTF-8")
        // BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return Decoded(normalize(String(bytes, 3, bytes.size - 3, Charsets.UTF_8)), "UTF-8")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return Decoded(normalize(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)), "UTF-16LE")
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return Decoded(normalize(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)), "UTF-16BE")
        }
        // Tolerant UTF-8 check: a couple of stray invalid bytes in a huge UTF-8 novel
        // shouldn't force fallback to GB18030 and garble the entire book.
        if (looksLikeUtf8(bytes)) {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
            val utf8 = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            return Decoded(normalize(utf8), "UTF-8")
        }

        val gb = try {
            String(bytes, Charset.forName("GB18030"))
        } catch (_: Exception) {
            String(bytes, Charset.forName("GBK"))
        }
        return Decoded(normalize(gb), "GB18030")
    }

    internal fun looksLikeUtf8(bytes: ByteArray, sampleLimit: Int = 256 * 1024): Boolean {
        val limit = bytes.size.coerceAtMost(sampleLimit)
        var i = 0
        var validMultiByte = 0
        var invalidBytes = 0
        while (i < limit) {
            val b0 = bytes[i].toInt() and 0xFF
            when {
                b0 < 0x80 -> {
                    i++
                }
                b0 in 0xC2..0xDF -> {
                    if (i + 1 >= limit) break
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    if ((b1 and 0xC0) == 0x80) {
                        validMultiByte++
                        i += 2
                    } else {
                        invalidBytes++
                        i++
                    }
                }
                b0 in 0xE0..0xEF -> {
                    if (i + 2 >= limit) break
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    val validSecond = when (b0) {
                        0xE0 -> b1 in 0xA0..0xBF
                        0xED -> b1 in 0x80..0x9F // reject UTF-16 surrogates U+D800..U+DFFF
                        else -> (b1 and 0xC0) == 0x80
                    }
                    if (validSecond && (b2 and 0xC0) == 0x80) {
                        validMultiByte++
                        i += 3
                    } else {
                        invalidBytes++
                        i++
                    }
                }
                b0 in 0xF0..0xF4 -> {
                    if (i + 3 >= limit) break
                    val b1 = bytes[i + 1].toInt() and 0xFF
                    val b2 = bytes[i + 2].toInt() and 0xFF
                    val b3 = bytes[i + 3].toInt() and 0xFF
                    val validSecond = when (b0) {
                        0xF0 -> b1 in 0x90..0xBF
                        0xF4 -> b1 in 0x80..0x8F
                        else -> (b1 and 0xC0) == 0x80
                    }
                    if (validSecond && (b2 and 0xC0) == 0x80 && (b3 and 0xC0) == 0x80) {
                        validMultiByte++
                        i += 4
                    } else {
                        invalidBytes++
                        i++
                    }
                }
                else -> {
                    invalidBytes++
                    i++
                }
            }
        }
        if (invalidBytes == 0) return true
        return validMultiByte >= 10 && invalidBytes * 20 <= validMultiByte
    }

    /**
     * 单遍扫描规范化文本，避免 split('\n') + 多轮 Regex.replace 造成大 TXT 内存峰值放大。
     */
    fun normalize(raw: String): String {
        val len = raw.length
        if (len == 0) return ""
        val sb = StringBuilder(len)
        var i = if (raw[0] == '\uFEFF') 1 else 0
        var started = false
        var pendingNewlines = 0

        fun trimTrailingLineWhitespace() {
            while (sb.isNotEmpty()) {
                val last = sb[sb.length - 1]
                if (last != '\n' && last.isWhitespace()) {
                    sb.deleteCharAt(sb.length - 1)
                } else {
                    break
                }
            }
        }

        while (i < len) {
            var ch = raw[i]
            if (ch == '\u0000') {
                i++
                continue
            }
            if (ch == '\r') {
                if (i + 1 < len && raw[i + 1] == '\n') i++
                ch = '\n'
            } else if (ch == '\u00A0') {
                ch = ' '
            }

            if (ch == '\n') {
                trimTrailingLineWhitespace()
                if (started && pendingNewlines < 2) {
                    pendingNewlines++
                }
            } else if (!started && ch.isWhitespace()) {
                // Skip leading whitespace before the first non-blank character
            } else {
                if (pendingNewlines > 0) {
                    repeat(pendingNewlines) { sb.append('\n') }
                    pendingNewlines = 0
                }
                sb.append(ch)
                started = true
            }
            i++
        }

        while (sb.isNotEmpty() && sb[sb.length - 1].isWhitespace()) {
            sb.deleteCharAt(sb.length - 1)
        }
        return sb.toString()
    }
}
