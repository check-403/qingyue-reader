package com.qingye.reader.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class TextDecoderTest {

    @Test
    fun decodesUtf8BomAndNormalizesWhitespace() {
        val raw = "\uFEFF第一行\r\n第二行\u00A0测试\u0000\r\n\r\n\r\n第三行   "
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + raw.toByteArray(Charsets.UTF_8)
        val decoded = TextDecoder.decode(bytes)
        assertEquals("UTF-8", decoded.charset)
        assertEquals("第一行\n第二行 测试\n\n第三行", decoded.text)
    }

    @Test
    fun decodesUtf16LeAndBeBom() {
        val text = "山海小筑"
        val leBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        val beBytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)

        assertEquals("UTF-16LE", TextDecoder.decode(leBytes).charset)
        assertEquals(text, TextDecoder.decode(leBytes).text)
        assertEquals("UTF-16BE", TextDecoder.decode(beBytes).charset)
        assertEquals(text, TextDecoder.decode(beBytes).text)
    }

    @Test
    fun fallsBackToGb18030ForChineseText() {
        val text = "长夜行：第一章 启程"
        val bytes = text.toByteArray(Charset.forName("GB18030"))
        val decoded = TextDecoder.decode(bytes)
        assertEquals("GB18030", decoded.charset)
        assertEquals(text, decoded.text)
    }

    @Test
    fun tolerantUtf8HandlesSingleStrayInvalidByteWithoutGbGarble() {
        val prefix = "第一章 山海小筑，春风拂面，夜里读书正好。".repeat(2).toByteArray(Charsets.UTF_8)
        val suffix = "第二章 归途。".toByteArray(Charsets.UTF_8)
        val corrupted = prefix + byteArrayOf(0xFF.toByte()) + suffix
        val decoded = TextDecoder.decode(corrupted)
        assertEquals("UTF-8", decoded.charset)
    }

    @Test
    fun singlePassNormalizeHandlesEdgeCases() {
        val raw = "\uFEFF\r\n  \r\n开头第一行   \t\r\n\r\n\r\n\r\n第二行\u00A0A\u0000B  \r第三行   \r\n\r\n"
        assertEquals("开头第一行\n\n第二行 AB\n第三行", TextDecoder.normalize(raw))
    }
}
