package com.qingye.reader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class BookTextSourceTest {

    @Test
    fun streamingMatchesInMemoryAcrossAsciiCjkEmojiAndEmptyChapters() {
        val ch0 = "Hello world!\n"
        val ch1 = "第一章 中文内容与标点符号。\n"
        val ch2 = "" // empty chapter
        val ch3 = "表情测试😀🚀✨与后续正文继续阅读。\nEnd."
        val full = ch0 + ch1 + ch2 + ch3

        val s0 = 0
        val e0 = ch0.length
        val s1 = e0
        val e1 = s1 + ch1.length
        val s2 = e1
        val e2 = e1
        val s3 = e2
        val e3 = s3 + ch3.length

        val chapters = listOf(
            Chapter(0, "英文", s0, e0),
            Chapter(1, "中文", s1, e1),
            Chapter(2, "空章", s2, e2),
            Chapter(3, "表情", s3, e3)
        )

        val temp = Files.createTempFile("qingyue-stream-", ".txt").toFile()
        temp.deleteOnExit()
        temp.writeText(full, Charsets.UTF_8)

        val memory = BookTextSource.fromMemory(full, chapters)
        val streaming = BookTextSource.open(temp, chapters, inlineThresholdBytes = 0L, maxCachedChapters = 2)

        assertFalse(memory.isEmpty)
        assertFalse(streaming.isEmpty)
        for (i in chapters.indices) {
            assertEquals("mismatch at chapter $i", memory.chapterText(i), streaming.chapterText(i))
        }
        // Trigger LRU eviction and verify reload still matches exactly
        assertEquals(ch3, streaming.chapterText(3))
        assertEquals(ch1, streaming.chapterText(1))
        assertEquals(ch0, streaming.chapterText(0))
        assertEquals("", streaming.chapterText(99))
    }

    @Test
    fun emptyFileReportsIsEmpty() {
        val temp = Files.createTempFile("qingyue-empty-", ".txt").toFile()
        temp.deleteOnExit()
        val src = BookTextSource.open(temp, listOf(Chapter(0, "空", 0, 0)), inlineThresholdBytes = 0L)
        assertTrue(src.isEmpty)
        assertEquals("", src.chapterText(0))
    }
}
