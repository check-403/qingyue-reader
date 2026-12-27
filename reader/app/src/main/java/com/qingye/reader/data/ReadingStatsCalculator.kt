package com.qingye.reader.data

import java.time.LocalDate

data class ReadingStatsSummary(
    val dayTotals: List<Pair<LocalDate, Long>>,
    val totalSeconds: Long,
    val averageSeconds: Long,
    val streakDays: Int,
    val ranking: List<Pair<Book, Long>>,
    val finishedCount: Int,
    val notesCount: Int
)

fun computeReadingStats(
    stats: List<ReadingStat>,
    books: List<Book>,
    highlightsCount: Int,
    rangeDays: Int,
    allTime: Boolean,
    today: LocalDate = LocalDate.now()
): ReadingStatsSummary {
    val safeDays = rangeDays.coerceAtLeast(1)
    val days = (safeDays - 1 downTo 0).map { today.minusDays(it.toLong()) }
    val totalsByDate = stats.groupBy { it.date }.mapValues { (_, list) -> list.sumOf { it.seconds } }
    val dayTotals = days.map { d -> d to (totalsByDate[d.toString()] ?: 0L) }

    val startStr = days.first().toString()
    val todayStr = today.toString()
    val filteredStats = if (allTime) {
        stats
    } else {
        stats.filter { it.date >= startStr && it.date <= todayStr }
    }

    val totalSeconds = filteredStats.sumOf { it.seconds }
    val averageSeconds = if (allTime) {
        val allActiveDays = totalsByDate.values.count { it > 0L }
        if (allActiveDays == 0) 0L else totalSeconds / allActiveDays
    } else {
        totalSeconds / safeDays
    }

    var streak = 0
    var cursor = today
    if ((totalsByDate[cursor.toString()] ?: 0L) <= 0L) {
        cursor = cursor.minusDays(1)
    }
    while ((totalsByDate[cursor.toString()] ?: 0L) > 0L) {
        streak++
        cursor = cursor.minusDays(1)
    }

    val bookMap = books.associateBy { it.id }
    val ranking = filteredStats
        .groupBy { it.bookId }
        .mapNotNull { (id, list) ->
            val b = bookMap[id] ?: return@mapNotNull null
            val sum = list.sumOf { it.seconds }
            if (sum <= 0L) null else b to sum
        }
        .sortedByDescending { it.second }
        .take(8)

    return ReadingStatsSummary(
        dayTotals = dayTotals,
        totalSeconds = totalSeconds,
        averageSeconds = averageSeconds,
        streakDays = streak,
        ranking = ranking,
        finishedCount = books.count { it.finished },
        notesCount = highlightsCount
    )
}
