package com.qingye.reader.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterSplitterTest {

    @Test
    fun splitDetectsHeadingsAndCollapsesDuplicateOcrHeadings() {
        val text = buildString {
            appendLine("楔子")
            appendLine("这是楔子正文。")
            appendLine("第一章 初遇")
            appendLine("　第一章·初遇")
            appendLine("正文第一段。")
            appendLine("第二章 归途")
            append("正文第二段。")
        }
        val chapters = ChapterSplitter.split(text, "测试书")
        assertEquals(3, chapters.size)
        assertEquals("楔子", chapters[0].title)
        assertEquals("第一章·初遇", chapters[1].title)
        assertTrue(text.substring(chapters[1].start, chapters[1].end).contains("正文第一段。"))
        assertEquals("第二章 归途", chapters[2].title)
        assertTrue(text.substring(chapters[2].start, chapters[2].end).contains("正文第二段。"))
    }

    @Test
    fun splitBreaksOversizedChapterAtParagraphBoundaries() {
        val paragraph = "这是一段用于测试超长章节切分的中文文本。\n"
        val bigBody = paragraph.repeat(6000) // ~126,000 chars
        val text = "第一章 长章\n$bigBody"
        val chapters = ChapterSplitter.split(text, "超长测试")
        assertTrue("expected split into >= 2 parts, got ${chapters.size}", chapters.size >= 2)
        assertTrue(chapters[0].title.contains("（1）"))
        assertTrue(chapters[1].title.contains("（2）"))
        assertTrue(chapters.all { it.length > 0 })
    }

    @Test
    fun cleanCachedRemovesEmptyChaptersAndBuildsIndexMap() {
        val old = listOf(
            Chapter(0, "第一章", 10, 10),     // empty duplicate -> dropped, maps to 0
            Chapter(1, "第一章 重复", 20, 120), // kept -> 0
            Chapter(2, "第二章", 130, 130),    // empty duplicate -> dropped, maps to 1
            Chapter(3, "第二章 重复", 140, 240), // kept -> 1
            Chapter(4, "第三章", 250, 250)     // trailing empty -> dropped, clamped to 1
        )
        val cleaned = ChapterSplitter.cleanCached(old, progressChapter = 3, progressChar = 42)
        assertTrue(cleaned.changed)
        assertEquals(2, cleaned.chapters.size)
        assertEquals(0, cleaned.chapters[0].index)
        assertEquals(1, cleaned.chapters[1].index)
        assertArrayEquals(intArrayOf(0, 0, 1, 1, 1), cleaned.indexMap)
        assertEquals(1, cleaned.progressChapter)
        assertEquals(42, cleaned.progressChar)

        val onDropped = ChapterSplitter.cleanCached(old, progressChapter = 2, progressChar = 15)
        assertEquals(1, onDropped.progressChapter)
        assertEquals(0, onDropped.progressChar)
    }

    @Test
    fun cleanCachedNoOpWhenNoEmptyChapters() {
        val chapters = listOf(
            Chapter(0, "第一章", 0, 50),
            Chapter(1, "第二章", 50, 100)
        )
        val cleaned = ChapterSplitter.cleanCached(chapters, 1, 12)
        assertFalse(cleaned.changed)
        assertEquals(1, cleaned.progressChapter)
        assertEquals(12, cleaned.progressChar)
    }

    @Test
    fun remapHighlightsAndBookmarksOnlyAffectsTargetBook() {
        val indexMap = intArrayOf(0, 0, 1, 1)
        val highlights = listOf(
            Highlight("h1", "bookA", 3, 5, 10, 0, "note", "第二章", "snippet", 1L),
            Highlight("h2", "bookB", 3, 5, 10, 0, "other", "其他书", "snippet", 2L),
            Highlight("h3", "bookA", 1, 0, 8, 1, "", "第一章", "snippet", 3L)
        )
        val bookmarks = listOf(
            Bookmark("b1", "bookA", 2, 0, 0.5f, "第二章", "snippet", 1L),
            Bookmark("b2", "bookB", 2, 9, 0.5f, "其他书", "snippet", 2L)
        )

        val remappedH = ChapterSplitter.remapHighlights(highlights, "bookA", indexMap)
        assertEquals(1, remappedH[0].chapterIndex)
        assertEquals(3, remappedH[1].chapterIndex)
        assertEquals(0, remappedH[2].chapterIndex)

        val remappedB = ChapterSplitter.remapBookmarks(bookmarks, "bookA", indexMap)
        assertEquals(1, remappedB[0].chapterIndex)
        assertEquals(2, remappedB[1].chapterIndex)
    }
}
