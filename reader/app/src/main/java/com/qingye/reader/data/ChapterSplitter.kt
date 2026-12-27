package com.qingye.reader.data

import java.util.UUID

object ChapterSplitter {
    private val heading = Regex(
        "^\\s*(第[0-9０-９一二三四五六七八九十百千万零两〇]{1,10}[章节回卷篇部集](?:[\\s　:：、.．·\\-—]+.*)?)\\s*$"
    )
    private val special = Regex(
        "^\\s*((?:序章|序言|楔子|引子|前言|后记|尾声|终章|大结局|番外)(?:[\\s　:：、.．·\\-—]+.*)?)\\s*$"
    )
    private val english = Regex("^\\s*((?:chapter|part|book)\\s+[0-9ivxlcdm]+(?:[\\s:：.\\-]+.*)?)\\s*$", RegexOption.IGNORE_CASE)
    private val multiSpace = Regex("\\s+")

    private fun isHeading(line: String): Boolean {
        val t = line.trim()
        if (t.length !in 2..40) return false
        if (t.last() in "。！？，；、…") return false
        if (t.count { it in "。！？，；" } > 1) return false
        if (t.startsWith("这是") || t.startsWith("那是")) return false
        return heading.matches(t) || special.matches(t) || english.matches(t)
    }

    fun split(text: String, fallbackTitle: String = "正文"): List<Chapter> {
        if (text.isBlank()) return listOf(Chapter(0, fallbackTitle, 0, 0))
        val headings = ArrayList<Triple<Int, Int, String>>() // lineStart, bodyStart, title
        val textLen = text.length
        var offset = 0
        while (offset <= textLen) {
            val nl = text.indexOf('\n', offset)
            val lineEnd = if (nl < 0) textLen else nl
            var ts = offset
            while (ts < lineEnd && text[ts].isWhitespace()) ts++
            var te = lineEnd
            while (te > ts && text[te - 1].isWhitespace()) te--
            val trimmedLen = te - ts
            if (trimmedLen in 2..40) {
                val trimmed = text.substring(ts, te)
                if (isHeading(trimmed)) {
                    val bodyStart = (lineEnd + 1).coerceAtMost(textLen)
                    val title = trimmed.replace(multiSpace, " ")
                    val prev = headings.lastOrNull()
                    // 很多 TXT 的章标题会紧接着重复一行（常带全角缩进，OCR 还可能
                    // 多出间隔号或个别字符）。两个标题之间没有任何正文时视为同一章
                    // 的重复标题：保留首个标题的 lineStart 作为上一章 end，但把
                    // bodyStart 后移到最后一个重复标题之后，避免生成空章。
                    if (prev != null &&
                        prev.second <= offset && isBlankRange(text, prev.second, offset)
                    ) {
                        headings[headings.lastIndex] = Triple(prev.first, bodyStart, title)
                    } else {
                        headings.add(Triple(offset, bodyStart, title))
                    }
                }
            }
            if (nl < 0) break
            offset = nl + 1
        }

        if (headings.isEmpty()) {
            return splitBySize(text, fallbackTitle)
        }

        val chapters = ArrayList<Chapter>()
        if (headings.first().first > 0) {
            val preface = text.substring(0, headings.first().first).trim()
            if (preface.isNotBlank()) {
                chapters.add(Chapter(0, "前言", 0, headings.first().first))
            }
        }
        headings.forEachIndexed { i, (lineStart, bodyStart, title) ->
            val end = if (i + 1 < headings.size) headings[i + 1].first else text.length
            if (end > bodyStart || end > lineStart) {
                chapters.add(Chapter(chapters.size, title.take(48), bodyStart.coerceAtMost(text.length), end.coerceAtMost(text.length)))
            }
        }
        if (chapters.isEmpty()) return splitBySize(text, fallbackTitle)

        // Very long chapters hurt pagination; split them at paragraph boundaries.
        val out = ArrayList<Chapter>()
        for (c in chapters) {
            val len = c.end - c.start
            if (len <= 110_000) {
                out.add(c.copy(index = out.size))
                continue
            }
            var start = c.start
            var part = 1
            while (start < c.end) {
                var end = (start + 80_000).coerceAtMost(c.end)
                if (end < c.end) {
                    val nl = text.lastIndexOf('\n', end)
                    if (nl > start + 20_000) end = nl
                }
                out.add(Chapter(out.size, "${c.title}（${part}）", start, end))
                start = end
                while (start < c.end && text[start] == '\n') start++
                part++
            }
        }
        return out
    }

    data class CleanedChapters(
        val chapters: List<Chapter>,
        val progressChapter: Int,
        val progressChar: Int,
        val changed: Boolean,
        val indexMap: IntArray = IntArray(chapters.size) { it }
    )

    /**
     * 兼容旧版本已经写入缓存的分章：旧版把重复标题拆成了没有正文的空章。
     * 没有正文且后面还有章节的 chapter 视为重复标题删掉，并把保存的进度与章节索引映射表一起算出。
     */
    fun cleanCached(chapters: List<Chapter>, progressChapter: Int, progressChar: Int): CleanedChapters {
        if (chapters.size < 2) return CleanedChapters(chapters, progressChapter, progressChar, false)
        val out = ArrayList<Chapter>(chapters.size)
        val indexMap = IntArray(chapters.size)
        val dropped = BooleanArray(chapters.size)
        var changed = false
        for (i in chapters.indices) {
            val c = chapters[i]
            val next = chapters.getOrNull(i + 1)
            val drop = c.end <= c.start && (next != null || out.isNotEmpty())
            indexMap[i] = out.size
            if (drop) {
                changed = true
                dropped[i] = true
                continue
            }
            out.add(if (c.index == out.size) c else c.copy(index = out.size))
        }
        if (!changed || out.isEmpty()) return CleanedChapters(chapters, progressChapter, progressChar, false)
        for (i in indexMap.indices) {
            indexMap[i] = indexMap[i].coerceIn(0, out.lastIndex)
        }
        val (mappedChapter, mappedChar) = when {
            progressChapter < 0 -> 0 to 0
            progressChapter >= chapters.size -> out.lastIndex to 0
            dropped[progressChapter] -> indexMap[progressChapter] to 0
            else -> indexMap[progressChapter] to progressChar.coerceAtLeast(0)
        }
        return CleanedChapters(out, mappedChapter, mappedChar, true, indexMap)
    }

    fun remapHighlights(highlights: List<Highlight>, bookId: String, indexMap: IntArray): List<Highlight> {
        if (indexMap.isEmpty()) return highlights
        return highlights.map { h ->
            if (h.bookId == bookId && h.chapterIndex in indexMap.indices) {
                val mapped = indexMap[h.chapterIndex]
                if (mapped != h.chapterIndex) h.copy(chapterIndex = mapped) else h
            } else {
                h
            }
        }
    }

    fun remapBookmarks(bookmarks: List<Bookmark>, bookId: String, indexMap: IntArray): List<Bookmark> {
        if (indexMap.isEmpty()) return bookmarks
        return bookmarks.map { b ->
            if (b.bookId == bookId && b.chapterIndex in indexMap.indices) {
                val mapped = indexMap[b.chapterIndex]
                if (mapped != b.chapterIndex) b.copy(chapterIndex = mapped) else b
            } else {
                b
            }
        }
    }

    private fun splitBySize(text: String, fallbackTitle: String): List<Chapter> {
        if (text.length <= 12_000) return listOf(Chapter(0, fallbackTitle, 0, text.length))
        val out = ArrayList<Chapter>()
        var start = 0
        while (start < text.length) {
            var end = (start + 9_000).coerceAtMost(text.length)
            if (end < text.length) {
                val nl = text.lastIndexOf('\n', end)
                if (nl > start + 2_000) end = nl
            }
            out.add(Chapter(out.size, "第 ${out.size + 1} 节", start, end))
            start = end
            while (start < text.length && text[start] == '\n') start++
        }
        return out.ifEmpty { listOf(Chapter(0, fallbackTitle, 0, text.length)) }
    }

    private fun isBlankRange(text: String, start: Int, end: Int): Boolean {
        for (i in start until end) {
            if (!text[i].isWhitespace()) return false
        }
        return true
    }

    fun newId(): String = UUID.randomUUID().toString()
}
