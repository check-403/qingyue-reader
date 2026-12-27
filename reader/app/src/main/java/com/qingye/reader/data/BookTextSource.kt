package com.qingye.reader.data

import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile

/**
 * 书籍文本源：小书直接驻留内存，大书按章记录 UTF-8 字节区间并通过 RandomAccessFile 按需读取 + LRU 缓存，
 * 避免数十 MB TXT 在打开阅读器时整本读入内存导致 OOM。
 */
class BookTextSource private constructor(
    private val file: File?,
    private val inMemoryText: String?,
    private val chapters: List<Chapter>,
    private val byteStarts: LongArray,
    private val byteEnds: LongArray,
    private val maxCachedChapters: Int
) {
    private val cacheLock = Any()
    private val chapterCache = object : LinkedHashMap<Int, String>(maxCachedChapters.coerceAtLeast(1) + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?): Boolean =
            size > maxCachedChapters.coerceAtLeast(1)
    }

    val isEmpty: Boolean
        get() = when {
            inMemoryText != null -> inMemoryText.isBlank()
            file == null || !file.exists() || file.length() <= 0L -> true
            chapters.isEmpty() -> true
            else -> {
                var anyBytes = false
                for (i in chapters.indices) {
                    if (byteEnds[i] > byteStarts[i]) {
                        anyBytes = true
                        break
                    }
                }
                !anyBytes
            }
        }

    fun chapterText(index: Int): String {
        val c = chapters.getOrNull(index) ?: return ""
        inMemoryText?.let { text ->
            val len = text.length
            val start = c.start.coerceIn(0, len)
            val end = c.end.coerceIn(start, len)
            return text.substring(start, end)
        }
        val f = file ?: return ""
        val bs = byteStarts.getOrElse(index) { 0L }
        val be = byteEnds.getOrElse(index) { bs }
        if (be <= bs) return ""

        synchronized(cacheLock) {
            chapterCache[index]?.let { return it }
        }

        val length = (be - bs).toInt().coerceAtLeast(0)
        val bytes = ByteArray(length)
        val readText = runCatching {
            RandomAccessFile(f, "r").use { raf ->
                raf.seek(bs)
                raf.readFully(bytes)
            }
            String(bytes, Charsets.UTF_8)
        }.getOrDefault("")

        synchronized(cacheLock) {
            chapterCache[index] = readText
        }
        return readText
    }

    companion object {
        const val DEFAULT_INLINE_THRESHOLD_BYTES: Long = 4L * 1024 * 1024

        fun fromMemory(text: String, chapters: List<Chapter>): BookTextSource {
            return BookTextSource(
                file = null,
                inMemoryText = text,
                chapters = chapters,
                byteStarts = LongArray(0),
                byteEnds = LongArray(0),
                maxCachedChapters = 8
            )
        }

        fun open(
            file: File,
            chapters: List<Chapter>,
            inlineThresholdBytes: Long = DEFAULT_INLINE_THRESHOLD_BYTES,
            maxCachedChapters: Int = 8
        ): BookTextSource {
            if (!file.exists() || file.length() <= 0L) {
                return fromMemory("", chapters)
            }
            if (file.length() <= inlineThresholdBytes) {
                val text = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                return fromMemory(text, chapters)
            }
            val (starts, ends) = buildByteRanges(file, chapters)
            return BookTextSource(
                file = file,
                inMemoryText = null,
                chapters = chapters,
                byteStarts = starts,
                byteEnds = ends,
                maxCachedChapters = maxCachedChapters.coerceAtLeast(1)
            )
        }

        /**
         * 单次 64KB 缓冲扫描 UTF-8 文件，把所有章节的 UTF-16 char 偏移映射成精确的字节偏移。
         * 对 4 字节 UTF-8（emoji 等代理对）按 2 个 UTF-16 char 计。
         */
        private fun buildByteRanges(file: File, chapters: List<Chapter>): Pair<LongArray, LongArray> {
            val n = chapters.size
            val byteStarts = LongArray(n)
            val byteEnds = LongArray(n)
            if (n == 0) return byteStarts to byteEnds

            val offsetSet = HashSet<Int>(n * 2)
            for (c in chapters) {
                offsetSet.add(c.start.coerceAtLeast(0))
                offsetSet.add(c.end.coerceAtLeast(c.start.coerceAtLeast(0)))
            }
            val targets = offsetSet.toIntArray()
            targets.sort()
            val targetBytes = LongArray(targets.size)

            var tIdx = 0
            var charPos = 0L
            var bytePos = 0L
            val buf = ByteArray(64 * 1024)

            runCatching {
                FileInputStream(file).use { input ->
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        var i = 0
                        while (i < read) {
                            val b = buf[i].toInt() and 0xFF
                            if ((b and 0xC0) != 0x80) {
                                while (tIdx < targets.size && targets[tIdx] <= charPos) {
                                    targetBytes[tIdx] = bytePos
                                    tIdx++
                                }
                                charPos += if ((b and 0xF8) == 0xF0) 2L else 1L
                            }
                            bytePos++
                            i++
                        }
                    }
                }
            }

            while (tIdx < targets.size) {
                targetBytes[tIdx] = bytePos
                tIdx++
            }

            for (i in 0 until n) {
                val cs = chapters[i].start.coerceAtLeast(0)
                val ce = chapters[i].end.coerceAtLeast(cs)
                val si = targets.binarySearch(cs)
                val ei = targets.binarySearch(ce)
                val sByte = if (si >= 0) targetBytes[si] else 0L
                val eByte = if (ei >= 0) targetBytes[ei] else bytePos
                byteStarts[i] = sByte
                byteEnds[i] = eByte.coerceAtLeast(sByte)
            }
            return byteStarts to byteEnds
        }
    }
}
