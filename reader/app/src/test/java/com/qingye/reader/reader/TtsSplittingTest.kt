package com.qingye.reader.reader

import org.junit.Assert.assertTrue
import org.junit.Test

class TtsSplittingTest {

    @Test
    fun systemTtsSplitsLongChapterIntoSafeChunks() {
        val chapter = "山风吹过松林，夜色渐渐沉了下来，远处传来断续的钟声。".repeat(220) // > 5700 chars
        val chunks = SystemTtsEngine.splitForSystemTts(chapter, maxChunkLen = 800)
        assertTrue("expected multiple chunks", chunks.size >= 7)
        assertTrue("every chunk must be <= 800 chars", chunks.all { it.length <= 800 })
        assertTrue("must preserve text content", chunks.sumOf { it.length } >= chapter.length - 50)
    }

    @Test
    fun systemTtsHardSplitsUnpunctuatedLongRun() {
        val unpunctuated = "汉".repeat(2100)
        val chunks = SystemTtsEngine.splitForSystemTts(unpunctuated, maxChunkLen = 800)
        assertTrue(chunks.size == 3)
        assertTrue(chunks.all { it.length <= 800 })
    }

    @Test
    fun sherpaSplitSentencesBreaksAtPunctuationAndSkipsNoise() {
        val text = "……\n第一句。\n第二句，很长很长" + "非常长".repeat(25) + "，这里应该断句。第三句！"
        val sentences = SherpaTtsEngine.splitSentences(text, maxLen = 60)
        assertTrue(sentences.none { it == "……" })
        assertTrue(sentences.first() == "第一句。")
        assertTrue(sentences.last() == "第三句！")
        assertTrue(sentences.all { it.length <= 120 })
    }
}
