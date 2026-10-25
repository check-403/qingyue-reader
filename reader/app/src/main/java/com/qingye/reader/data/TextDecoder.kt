package com.qingye.reader.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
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
        // Strict UTF-8 test
        val utf8 = try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            null
        }
        if (utf8 != null) return Decoded(normalize(utf8), "UTF-8")

        val gb = try {
            String(bytes, Charset.forName("GB18030"))
        } catch (_: Exception) {
            String(bytes, Charset.forName("GBK"))
        }
        return Decoded(normalize(gb), "GB18030")
    }

    fun normalize(raw: String): String {
        var s = raw.removePrefix("\uFEFF")
        s = s.replace("\r\n", "\n").replace('\r', '\n')
        s = s.replace('\u00A0', ' ').replace("\u0000", "")
        val lines = s.split('\n').map { it.trimEnd() }
        s = lines.joinToString("\n")
        s = s.replace(Regex("\n{3,}"), "\n\n")
        return s.trim()
    }
}
