package com.qingye.reader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryJsonTest {

    @Test
    fun roundTripsFullLibraryData() {
        val original = LibraryData(
            books = listOf(
                Book(
                    id = "b1", title = "长夜行", author = "青梧", format = "TXT",
                    textFile = "b1.txt", coverFile = "b1.img", hash = "abc", sizeBytes = 4096L,
                    addedAt = 100L, lastReadAt = 200L, chapterCount = 5, charCount = 12345,
                    progressChapter = 2, progressChar = 88, percent = 0.42f, finished = false,
                    groupId = "g1", pinned = true, readingSeconds = 900L, sourcePath = "/sdcard/Books/a.txt"
                )
            ),
            groups = listOf(ShelfGroup("g1", "武侠", 10L)),
            highlights = listOf(Highlight("h1", "b1", 2, 10, 20, 1, "想法", "第三章", "原文", 30L)),
            bookmarks = listOf(Bookmark("m1", "b1", 2, 10, 0.4f, "第三章", "书签片段", 40L)),
            stats = listOf(ReadingStat("2026-12-26", "b1", 300L))
        )
        val json = LibraryJson.toJson(original)
        val decoded = LibraryJson.fromJson(json)
        assertEquals(original, decoded)
    }

    @Test
    fun roundTripsNullOptionalBookFields() {
        val original = LibraryData(
            books = listOf(
                Book(
                    id = "b2", title = "无封面", author = "佚名", format = "EPUB",
                    textFile = "b2.txt", coverFile = null, hash = "def", sizeBytes = 10L,
                    addedAt = 1L, lastReadAt = 0L, chapterCount = 1, charCount = 10,
                    groupId = null, sourcePath = null
                )
            )
        )
        val decoded = LibraryJson.fromJson(LibraryJson.toJson(original))
        assertNull(decoded.books[0].coverFile)
        assertNull(decoded.books[0].groupId)
        assertNull(decoded.books[0].sourcePath)
    }

    @Test
    fun isSafeFileNameRejectsTraversalAndSeparators() {
        assertTrue(LibraryJson.isSafeFileName("abc-123.txt"))
        assertTrue(LibraryJson.isSafeFileName("cover_1.img"))
        assertFalse(LibraryJson.isSafeFileName(""))
        assertFalse(LibraryJson.isSafeFileName("."))
        assertFalse(LibraryJson.isSafeFileName("../evil.txt"))
        assertFalse(LibraryJson.isSafeFileName("sub/file.txt"))
        assertFalse(LibraryJson.isSafeFileName("sub\\file.txt"))
        assertFalse(LibraryJson.isSafeFileName("a..b.txt"))
        assertFalse(LibraryJson.isSafeFileName("a\u0000.txt"))
    }
}
