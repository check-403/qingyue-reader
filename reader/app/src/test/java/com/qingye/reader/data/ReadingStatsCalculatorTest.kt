package com.qingye.reader.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ReadingStatsCalculatorTest {

    private fun book(id: String, title: String, finished: Boolean = false) = Book(
        id = id,
        title = title,
        author = "作者",
        format = "TXT",
        textFile = "$id.txt",
        coverFile = null,
        hash = id,
        sizeBytes = 100L,
        addedAt = 0L,
        lastReadAt = 0L,
        chapterCount = 1,
        charCount = 100,
        finished = finished
    )

    @Test
    fun allTimeAverageUsesAllHistoricalActiveDays() {
        val today = LocalDate.of(2026, 12, 26)
        val stats = listOf(
            ReadingStat(today.minusDays(90).toString(), "b1", 600L),
            ReadingStat(today.minusDays(60).toString(), "b1", 1200L),
            ReadingStat(today.minusDays(45).toString(), "b1", 600L)
        )
        val summary = computeReadingStats(
            stats = stats,
            books = listOf(book("b1", "旧书")),
            highlightsCount = 2,
            rangeDays = 30,
            allTime = true,
            today = today
        )
        assertEquals(2400L, summary.totalSeconds)
        // 3 active days > 30 days ago; previously averageSeconds was wrongly 0
        assertEquals(800L, summary.averageSeconds)
        assertEquals(0, summary.streakDays)
        assertEquals(1, summary.ranking.size)
        assertEquals(2, summary.notesCount)
    }

    @Test
    fun weeklyRangeComputesStreakAndIgnoresDeletedBooksInRanking() {
        val today = LocalDate.of(2026, 12, 26)
        val stats = listOf(
            ReadingStat(today.minusDays(1).toString(), "b1", 700L),
            ReadingStat(today.minusDays(2).toString(), "b1", 700L),
            ReadingStat(today.minusDays(2).toString(), "deleted", 999L),
            ReadingStat(today.minusDays(10).toString(), "b1", 5000L)
        )
        val summary = computeReadingStats(
            stats = stats,
            books = listOf(book("b1", "在读", finished = true)),
            highlightsCount = 0,
            rangeDays = 7,
            allTime = false,
            today = today
        )
        assertEquals(2399L, summary.totalSeconds)
        assertEquals(2399L / 7, summary.averageSeconds)
        assertEquals(2, summary.streakDays) // yesterday + day before
        assertEquals(1, summary.ranking.size)
        assertEquals("b1", summary.ranking[0].first.id)
        assertEquals(1, summary.finishedCount)
    }
}
