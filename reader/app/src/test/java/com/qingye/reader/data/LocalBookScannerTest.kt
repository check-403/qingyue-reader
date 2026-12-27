package com.qingye.reader.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LocalBookScannerTest {

    @Test
    fun supportedFormatMatchesExpectedExtensions() {
        assertEquals("EPUB", LocalBookScanner.supportedFormat("novel.EPUB"))
        assertEquals("TXT", LocalBookScanner.supportedFormat("story.txt"))
        assertEquals("TXT", LocalBookScanner.supportedFormat("notes.md"))
        assertNull(LocalBookScanner.supportedFormat("photo.jpg"))
        assertNull(LocalBookScanner.supportedFormat("archive.zip"))
    }

    @Test
    fun isSupportedBookFiltersHiddenUnsupportedAndEmptyFiles() {
        val dir = Files.createTempDirectory("qingyue-scan-").toFile()
        dir.deleteOnExit()

        val hidden = File(dir, ".secret.txt").apply { writeText("hello") }
        val image = File(dir, "cover.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val emptyTxt = File(dir, "empty.txt").apply { createNewFile() }
        val validTxt = File(dir, "book.txt").apply { writeText("正文") }
        val validEpub = File(dir, "book.epub").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }

        assertFalse(LocalBookScanner.isSupportedBook(hidden))
        assertFalse(LocalBookScanner.isSupportedBook(image))
        assertFalse(LocalBookScanner.isSupportedBook(emptyTxt))
        assertTrue(LocalBookScanner.isSupportedBook(validTxt))
        assertTrue(LocalBookScanner.isSupportedBook(validEpub))
    }
}
