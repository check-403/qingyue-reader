package com.qingye.reader.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.qingye.reader.data.Book
import com.qingye.reader.data.formatDuration
import com.qingye.reader.ui.BookCover
import com.qingye.reader.ui.C
import com.qingye.reader.ui.LocalLibrary
import com.qingye.reader.ui.ThinProgress
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class RangeOption(val label: String, val days: Int, val all: Boolean)

private val ranges = listOf(
    RangeOption("本周", 7, false),
    RangeOption("本月", 30, false),
    RangeOption("全部", 30, true)
)

@Composable
fun StatsScreen(nav: NavController) {
    val library = LocalLibrary.current
    val data = library.data
    var rangeIndex by remember { mutableIntStateOf(0) }
    val range = ranges[rangeIndex]
    val today = LocalDate.now()
    val days = remember(rangeIndex) { (range.days - 1 downTo 0).map { today.minusDays(it.toLong()) } }
    val dayTotals = remember(days, data.stats) {
        days.map { d -> d to data.stats.filter { it.date == d.toString() }.sumOf { it.seconds } }
    }
    val total = remember(rangeIndex, data.stats) {
        if (range.all) data.stats.sumOf { it.seconds }
        else data.stats.filter { it.date >= days.first().toString() && it.date <= today.toString() }.sumOf { it.seconds }
    }
    val activeDays = dayTotals.count { it.second > 0 }
    val average = if (range.all) {
        if (activeDays == 0) 0L else total / activeDays
    } else total / range.days
    val streak = remember(data.stats) {
        var s = 0
        var d = today
        if (data.stats.none { it.date == d.toString() && it.seconds > 0 }) d = d.minusDays(1)
        while (data.stats.any { it.date == d.toString() && it.seconds > 0 }) {
            s++
            d = d.minusDays(1)
        }
        s
    }
    val bookMap = remember(data.books) { data.books.associateBy { it.id } }
    val ranking = remember(rangeIndex, data.stats, data.books) {
        val filtered = if (range.all) data.stats
        else data.stats.filter { it.date >= days.first().toString() && it.date <= today.toString() }
        filtered.groupBy { it.bookId }.mapNotNull { (id, list) ->
            val b = bookMap[id] ?: return@mapNotNull null
            b to list.sumOf { it.seconds }
        }.sortedByDescending { it.second }.take(8)
    }
    val finished = data.books.count { it.finished }
    val notes = data.highlights.size

    LazyColumn(
        Modifier.fillMaxSize().background(C.Bg),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 24.dp)
    ) {
        item {
            Text("统计", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.Ink)
            Spacer(Modifier.height(4.dp))
            Text("读过的时光，都算数", fontSize = 12.sp, color = C.Ink3)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ranges.forEachIndexed { i, r ->
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(if (i == rangeIndex) C.Brand else C.Card)
                            .clickable { rangeIndex = i }
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                    ) {
                        Text(r.label, fontSize = 12.sp, color = if (i == rangeIndex) Color.White else C.Ink2)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        item {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF2F5D4E), Color(0xFF4F7C69))))
                    .padding(22.dp)
            ) {
                Column {
                    Text(
                        if (rangeIndex == 0) "本周阅读" else if (rangeIndex == 1) "近三十天阅读" else "累计阅读",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(compactDuration(total), fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("日均", fontSize = 10.sp, color = Color.White.copy(alpha = 0.55f))
                            Spacer(Modifier.height(3.dp))
                            Text(compactDuration(average), fontSize = 14.sp, color = Color.White)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("连续阅读", fontSize = 10.sp, color = Color.White.copy(alpha = 0.55f))
                            Spacer(Modifier.height(3.dp))
                            Text("$streak 天", fontSize = 14.sp, color = Color.White)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("读完 / 笔记", fontSize = 10.sp, color = Color.White.copy(alpha = 0.55f))
                            Spacer(Modifier.height(3.dp))
                            Text("$finished / $notes", fontSize = 14.sp, color = Color.White)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        item {
            Surface(color = C.Card, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("每日阅读", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                        Spacer(Modifier.weight(1f))
                        Text("分钟", fontSize = 10.sp, color = C.Ink3)
                    }
                    Spacer(Modifier.height(12.dp))
                    ReadingChart(dayTotals, rangeIndex)
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("阅读书目", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                Spacer(Modifier.weight(1f))
                Text("${ranking.size} 本", fontSize = 10.sp, color = C.Ink3)
            }
            Spacer(Modifier.height(10.dp))
        }

        if (ranking.isEmpty()) {
            item {
                Surface(color = C.Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 38.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Outlined.MenuBook, null, tint = C.Ink3, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("还没有阅读记录", fontSize = 13.sp, color = C.Ink3)
                        Spacer(Modifier.height(4.dp))
                        Text("打开一本书，时间会留在这里", fontSize = 11.sp, color = C.Ink3.copy(alpha = 0.7f))
                    }
                }
            }
        } else {
            items(ranking, key = { it.first.id }) { (book, seconds) ->
                Surface(
                    color = C.Card,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(40.dp).height(54.dp).clip(RoundedCornerShape(4.dp))) {
                            BookCover(book, Modifier.fillMaxSize(), radius = 4.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(book.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            ThinProgress(
                                if (total > 0) seconds.toFloat() / total else 0f,
                                Modifier.fillMaxWidth(0.72f),
                                C.Brand.copy(alpha = 0.6f)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(formatDuration(seconds), fontSize = 11.sp, color = C.Ink2)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadingChart(data: List<Pair<LocalDate, Long>>, rangeIndex: Int) {
    val density = LocalDensity.current
    val ink = C.Ink3.toArgb()
    val brand = C.Brand
    val gold = C.Gold
    val today = LocalDate.now()
    Canvas(Modifier.fillMaxWidth().height(158.dp)) {
        if (data.isEmpty()) return@Canvas
        val left = with(density) { 28.dp.toPx() }
        val bottom = size.height - with(density) { 22.dp.toPx() }
        val top = with(density) { 8.dp.toPx() }
        val chartW = size.width - left - with(density) { 4.dp.toPx() }
        val maxVal = data.maxOf { it.second }.coerceAtLeast(60L)
        val niceMax = when {
            maxVal <= 600 -> 600L
            maxVal <= 1800 -> 1800L
            maxVal <= 3600 -> 3600L
            else -> ((maxVal / 3600) + 1) * 3600
        }
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = with(density) { 9.sp.toPx() }
            textAlign = android.graphics.Paint.Align.RIGHT
        }
        for (i in 0..2) {
            val y = top + (bottom - top) * (1f - i / 2f)
            drawLine(C.Line, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
            val mins = (niceMax / 60f) * (i / 2f)
            drawContext.canvas.nativeCanvas.drawText(
                if (mins >= 60) String.format(Locale.CHINA, "%.1fh", mins / 60f) else "${mins.toInt()}",
                left - with(density) { 5.dp.toPx() },
                y + with(density) { 3.dp.toPx() },
                paint
            )
        }
        val n = data.size
        val slot = chartW / n
        val barW = minOf(slot * 0.56f, with(density) { 16.dp.toPx() })
        data.forEachIndexed { i, (day, seconds) ->
            val frac = if (niceMax == 0L) 0f else (seconds.toFloat() / niceMax).coerceIn(0f, 1f)
            val h = (bottom - top) * frac
            val x = left + slot * i + (slot - barW) / 2f
            if (h > 0f) {
                drawRoundRect(
                    color = if (day == today) gold else brand.copy(alpha = 0.65f),
                    topLeft = Offset(x, bottom - h),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            } else {
                drawRoundRect(
                    color = C.Line,
                    topLeft = Offset(x, bottom - with(density) { 2.dp.toPx() }),
                    size = Size(barW, 2.dp.toPx()),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = with(density) { 8.5.sp.toPx() }
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val step = when (rangeIndex) {
            0 -> 1
            1 -> 5
            else -> 7
        }
        data.forEachIndexed { i, (day, _) ->
            if (i % step != 0 && i != n - 1) return@forEachIndexed
            val label = if (rangeIndex == 0) {
                when (day.dayOfWeek.value) {
                    1 -> "一"; 2 -> "二"; 3 -> "三"; 4 -> "四"; 5 -> "五"; 6 -> "六"; else -> "日"
                }
            } else day.format(DateTimeFormatter.ofPattern("d"))
            val cx = left + slot * i + slot / 2f
            drawContext.canvas.nativeCanvas.drawText(label, cx, size.height - with(density) { 5.dp.toPx() }, labelPaint)
        }
    }
}

private fun compactDuration(seconds: Long): String {
    if (seconds <= 0) return "0 分钟"
    val minutes = seconds / 60
    return if (minutes < 60) "$minutes 分钟"
    else String.format(Locale.CHINA, "%.1f 小时", minutes / 60f)
}
