package com.qingye.reader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qingye.reader.data.Book
import com.qingye.reader.data.Bookmark
import com.qingye.reader.data.Chapter
import com.qingye.reader.data.Highlight
import com.qingye.reader.data.ReaderTheme
import com.qingye.reader.data.Themes
import com.qingye.reader.data.formatDuration
import com.qingye.reader.data.formatSize
import com.qingye.reader.reader.SearchHit
import com.qingye.reader.ui.C
import com.qingye.reader.ui.Divider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class TocTab(val label: String) { CHAPTERS("目录"), NOTES("笔记"), BOOKMARKS("书签") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TocSheet(
    theme: ReaderTheme,
    bookTitle: String,
    chapters: List<Chapter>,
    currentChapter: Int,
    percent: Float,
    highlights: List<Highlight>,
    bookmarks: List<Bookmark>,
    initialTab: Int = 0,
    onDismiss: () -> Unit,
    onJumpChapter: (Int) -> Unit,
    onJumpHighlight: (Highlight) -> Unit,
    onJumpBookmark: (Bookmark) -> Unit,
    onDeleteHighlight: (Highlight) -> Unit,
    onDeleteBookmark: (Bookmark) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember { mutableStateOf(TocTab.values()[initialTab.coerceIn(0, 2)]) }
    var descending by remember { mutableStateOf(false) }
    val ink = Color(theme.text)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(theme.bg),
        contentColor = ink,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(ink.copy(alpha = 0.18f)))
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f).padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(bookTitle, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(" ›", fontSize = 18.sp, color = ink.copy(alpha = 0.45f))
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "关闭", tint = ink.copy(alpha = 0.55f), modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(ink.copy(alpha = 0.075f)).padding(4.dp)
            ) {
                TocTab.values().forEach { t ->
                    val selected = tab == t
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(50))
                            .background(if (selected) ink else Color.Transparent)
                            .clickable { tab = t }.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            t.label,
                            fontSize = 13.sp,
                            color = if (selected) Color(theme.bg) else ink.copy(alpha = 0.55f),
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            when (tab) {
                TocTab.CHAPTERS -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("共 ${chapters.size} 章 · 已读 ${"%.1f".format(percent * 100)}%", fontSize = 11.sp, color = ink.copy(alpha = 0.45f))
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (descending) "倒序" else "正序",
                            fontSize = 11.sp,
                            color = ink.copy(alpha = 0.55f),
                            modifier = Modifier.clickable { descending = !descending }.padding(8.dp)
                        )
                    }
                    val list = if (descending) chapters.asReversed() else chapters
                    val initial = if (descending) (chapters.size - 1 - currentChapter).coerceAtLeast(0) else currentChapter
                    val state = rememberLazyListState(initialFirstVisibleItemIndex = initial)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = state, contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(list, key = { it.index }) { c ->
                            val active = c.index == currentChapter
                            Row(
                                Modifier.fillMaxWidth().clickable { onJumpChapter(c.index) }.padding(vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    c.title,
                                    fontSize = 14.sp,
                                    color = if (active) ink else ink.copy(alpha = 0.72f),
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (active) {
                                    Box(Modifier.size(5.dp).clip(CircleShape).background(Color(theme.accent)))
                                    Spacer(Modifier.width(2.dp))
                                }
                            }
                            Divider(color = ink.copy(alpha = 0.08f))
                        }
                    }
                }
                TocTab.NOTES -> {
                    Text("共 ${highlights.size} 条笔记", fontSize = 11.sp, color = ink.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 8.dp))
                    if (highlights.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("本书暂无笔记", fontSize = 14.sp, color = ink.copy(alpha = 0.4f))
                                Spacer(Modifier.height(8.dp))
                                Text("阅读时长按文字可划线或添加想法", fontSize = 11.sp, color = ink.copy(alpha = 0.3f))
                            }
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(highlights.sortedByDescending { it.createdAt }, key = { it.id }) { h ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { onJumpHighlight(h) }.padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        Modifier.width(3.dp).height(34.dp).clip(RoundedCornerShape(2.dp))
                                            .background(Color(Themes.highlightColors.getOrElse(h.color) { Themes.highlightColors[0] }))
                                    )
                                    Spacer(Modifier.width(11.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(h.chapterTitle, fontSize = 10.sp, color = ink.copy(alpha = 0.4f), maxLines = 1)
                                        Spacer(Modifier.height(4.dp))
                                        Text(h.snippet, fontSize = 13.sp, color = ink.copy(alpha = 0.72f), maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
                                        if (h.hasNote) {
                                            Spacer(Modifier.height(5.dp))
                                            Text("想法：${h.note}", fontSize = 12.sp, color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(formatDate(h.createdAt), fontSize = 9.sp, color = ink.copy(alpha = 0.3f))
                                    }
                                    IconButton(onClick = { onDeleteHighlight(h) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Outlined.Delete, "删除", tint = ink.copy(alpha = 0.35f), modifier = Modifier.size(16.dp))
                                    }
                                }
                                Divider(color = ink.copy(alpha = 0.08f))
                            }
                        }
                    }
                }
                TocTab.BOOKMARKS -> {
                    Text("共 ${bookmarks.size} 个书签", fontSize = 11.sp, color = ink.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 8.dp))
                    if (bookmarks.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text("本书还没有添加过书签", fontSize = 14.sp, color = ink.copy(alpha = 0.4f))
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(bookmarks.sortedByDescending { it.createdAt }, key = { it.id }) { b ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { onJumpBookmark(b) }.padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Bookmark, null, tint = Color(theme.accent).copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(b.chapterTitle, fontSize = 12.sp, color = ink, maxLines = 1)
                                        Spacer(Modifier.height(4.dp))
                                        Text(b.snippet, fontSize = 11.sp, color = ink.copy(alpha = 0.45f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.height(3.dp))
                                        Text("${"%.1f".format(b.percent * 100)}% · ${formatDate(b.createdAt)}", fontSize = 9.sp, color = ink.copy(alpha = 0.3f))
                                    }
                                    IconButton(onClick = { onDeleteBookmark(b) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Outlined.Delete, "删除", tint = ink.copy(alpha = 0.35f), modifier = Modifier.size(16.dp))
                                    }
                                }
                                Divider(color = ink.copy(alpha = 0.08f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SelectionToolbar(
    anchor: android.graphics.RectF,
    containerWidthPx: Float,
    showColors: Boolean,
    onHighlight: () -> Unit,
    onNote: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onFix: () -> Unit,
    onPickColor: (Int) -> Unit
) {
    val density = LocalDensity.current
    val widthDp = 278.dp
    val heightDp = if (showColors) 94.dp else 52.dp
    val toolbarW = with(density) { widthDp.toPx() }
    val toolbarH = with(density) { heightDp.toPx() }
    val margin = with(density) { 8.dp.toPx() }
    val x = (anchor.centerX() - toolbarW / 2f).coerceIn(margin, (containerWidthPx - toolbarW - margin).coerceAtLeast(margin))
    val above = anchor.top > toolbarH + margin * 2
    val rawY = if (above) anchor.top - toolbarH - margin else anchor.bottom + margin
    val y = rawY.coerceIn(margin, 2000f)
    Surface(
        modifier = Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.width(widthDp),
        shape = RoundedCornerShape(13.dp),
        color = Color(0xF21C1C1C),
        shadowElevation = 10.dp
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                ToolbarAction(Icons.Outlined.Edit, "划线", onHighlight, Modifier.weight(1f))
                ToolbarAction(Icons.Outlined.ChatBubbleOutline, "想法", onNote, Modifier.weight(1f))
                ToolbarAction(Icons.Outlined.ContentCopy, "复制", onCopy, Modifier.weight(1f))
                ToolbarAction(Icons.Outlined.Share, "分享", onShare, Modifier.weight(1f))
                ToolbarAction(Icons.Outlined.ErrorOutline, "纠错", onFix, Modifier.weight(1f))
            }
            if (showColors) {
                Spacer(Modifier.height(2.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Themes.highlightColors.forEach { c ->
                        Box(
                            Modifier.size(27.dp).clip(CircleShape)
                                .background(Color(c).copy(alpha = 0.95f))
                                .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                                .clickable { onPickColor(Themes.highlightColors.indexOf(c)) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 9.sp, color = Color.White.copy(alpha = 0.82f))
    }
}

@Composable
fun SearchNavBar(index: Int, total: Int, onPrev: () -> Unit, onNext: () -> Unit, onClose: () -> Unit) {
    Surface(shape = RoundedCornerShape(50), color = Color(0xF21C1C1C), shadowElevation = 8.dp) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1} / $total", fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(horizontal = 8.dp))
            IconButton(onClick = onPrev, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.KeyboardArrowUp, "上一处", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onNext, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.KeyboardArrowDown, "下一处", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, "关闭", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun AutoReadingChip(onStop: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(50), color = Color(0xE61C1C1C), shadowElevation = 4.dp) {
        Row(Modifier.clickable { onStop() }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(Color(0xFF8FCB8F)))
            Spacer(Modifier.width(7.dp))
            Text("自动阅读中 · 轻点退出", fontSize = 10.5.sp, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderSearchDialog(
    text: String,
    chapters: List<Chapter>,
    onDismiss: () -> Unit,
    onPick: (SearchHit, List<SearchHit>) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            results = emptyList(); searching = false; return@LaunchedEffect
        }
        searching = true
        delay(260)
        results = withContext(Dispatchers.IO) { searchBook(text, chapters, q) }
        searching = false
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = C.Bg) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 10.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭", tint = C.Ink) }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        placeholder = { Text("全文搜索", color = C.Ink3, fontSize = 14.sp) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = C.Ink3, modifier = Modifier.size(18.dp)) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        shape = RoundedCornerShape(50),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = C.Brand,
                            unfocusedBorderColor = C.Line,
                            cursorColor = C.Brand,
                            focusedContainerColor = C.Card,
                            unfocusedContainerColor = C.Card
                        )
                    )
                }
                Text(
                    when {
                        searching -> "搜索中…"
                        query.isBlank() -> "输入关键词，搜索全书内容"
                        results.isEmpty() -> "没有找到相关内容"
                        else -> "共找到 ${results.size} 处"
                    },
                    fontSize = 11.sp,
                    color = C.Ink3,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp)
                )
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                    items(results, key = { "${it.chapterIndex}-${it.start}" }) { hit ->
                        Column(
                            Modifier.fillMaxWidth().clickable { onPick(hit, results) }.padding(vertical = 12.dp)
                        ) {
                            Text(
                                chapters.getOrNull(hit.chapterIndex)?.title ?: "",
                                fontSize = 10.sp,
                                color = C.Ink3,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                highlightQuery(hit.snippet, query.trim()),
                                fontSize = 14.sp,
                                color = C.Ink,
                                lineHeight = 21.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Divider()
                    }
                }
            }
        }
    }
}

private fun searchBook(text: String, chapters: List<Chapter>, query: String): List<SearchHit> {
    if (query.isBlank() || chapters.isEmpty()) return emptyList()
    val q = query.lowercase()
    val out = ArrayList<SearchHit>()
    for (c in chapters) {
        val start = c.start.coerceIn(0, text.length)
        val end = c.end.coerceIn(start, text.length)
        val body = text.substring(start, end)
        val lower = body.lowercase()
        var from = 0
        var count = 0
        while (count < 10 && out.size < 300) {
            val idx = lower.indexOf(q, from)
            if (idx < 0) break
            val s = (idx - 24).coerceAtLeast(0)
            val e = (idx + q.length + 34).coerceAtMost(body.length)
            val snippet = body.substring(s, e).replace('\n', ' ').trim()
            out.add(SearchHit(c.index, idx, idx + q.length, snippet))
            from = idx + q.length
            count++
        }
        if (out.size >= 300) break
    }
    return out
}

private fun highlightQuery(snippet: String, query: String) = buildAnnotatedString {
    if (query.isEmpty()) { append(snippet); return@buildAnnotatedString }
    val lower = snippet.lowercase()
    val q = query.lowercase()
    var i = 0
    while (i < snippet.length) {
        val idx = lower.indexOf(q, i)
        if (idx < 0) { append(snippet.substring(i)); break }
        append(snippet.substring(i, idx))
        withStyle(SpanStyle(color = C.Brand, fontWeight = FontWeight.SemiBold)) {
            append(snippet.substring(idx, (idx + query.length).coerceAtMost(snippet.length)))
        }
        i = idx + query.length
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderOverflowSheet(
    isBookmarked: Boolean,
    onDismiss: () -> Unit,
    onBookmark: () -> Unit,
    onSearch: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(C.Line))
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                BigSheetAction(
                    icon = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    label = if (isBookmarked) "已添加书签" else "添加书签",
                    modifier = Modifier.weight(1f),
                    onClick = onBookmark
                )
                BigSheetAction(Icons.Outlined.Search, "全文搜索", Modifier.weight(1f), onSearch)
            }
            Divider()
            SheetRow(Icons.Outlined.Share, "分享这本书", onShare)
            SheetRow(Icons.Outlined.ChatBubbleOutline, "书籍信息", onInfo)
            Spacer(Modifier.height(6.dp))
            Text(
                "取消",
                modifier = Modifier.fillMaxWidth().clickable { onDismiss() }.padding(14.dp),
                textAlign = TextAlign.Center,
                fontSize = 13.sp,
                color = C.Ink3
            )
        }
    }
}

@Composable
private fun BigSheetAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(C.Soft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = C.Ink, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.height(7.dp))
        Text(label, fontSize = 11.sp, color = C.Ink2)
    }
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = C.Ink2, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 13.sp, color = C.Ink)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HighlightSheet(
    highlight: Highlight,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(C.Line))
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(Color(Themes.highlightColors.getOrElse(highlight.color) { Themes.highlightColors[0] })))
                Spacer(Modifier.width(9.dp))
                Text(if (highlight.hasNote) "想法" else "划线", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                Spacer(Modifier.weight(1f))
                Text(formatDate(highlight.createdAt), fontSize = 10.sp, color = C.Ink3)
            }
            Spacer(Modifier.height(14.dp))
            Surface(color = C.Soft, shape = RoundedCornerShape(10.dp)) {
                Text(
                    highlight.snippet,
                    modifier = Modifier.padding(14.dp),
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = C.Ink,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (highlight.hasNote) {
                Spacer(Modifier.height(12.dp))
                Text("想法", fontSize = 10.sp, color = C.Ink3)
                Spacer(Modifier.height(4.dp))
                Text(highlight.note, fontSize = 14.sp, lineHeight = 22.sp, color = C.Ink)
            }
            Spacer(Modifier.height(8.dp))
            Text(highlight.chapterTitle, fontSize = 10.sp, color = C.Ink3)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("编辑想法", C.Brand, onEdit)
                SmallButton("复制", C.Ink2, onCopy)
                SmallButton("删除划线", C.Danger, onDelete)
            }
        }
    }
}

@Composable
private fun SmallButton(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text, fontSize = 11.sp, color = color)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteDialog(
    editing: Boolean,
    quote: String,
    value: String,
    color: Int,
    onValueChange: (String) -> Unit,
    onColor: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(18.dp), color = C.Card, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(if (editing) "编辑想法" else "添加想法", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                Spacer(Modifier.height(12.dp))
                Surface(color = C.Soft, shape = RoundedCornerShape(9.dp)) {
                    Text(
                        quote,
                        modifier = Modifier.padding(11.dp),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = C.Ink2,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                    placeholder = { Text("写点什么…", color = C.Ink3, fontSize = 13.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = C.Brand,
                        unfocusedBorderColor = C.Line,
                        cursorColor = C.Brand
                    )
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("颜色", fontSize = 11.sp, color = C.Ink3)
                    Spacer(Modifier.width(8.dp))
                    Themes.highlightColors.forEachIndexed { i, c ->
                        Box(
                            Modifier.size(23.dp).clip(CircleShape).background(Color(c))
                                .border(if (i == color) 2.dp else 1.dp, if (i == color) C.Brand else C.Line, CircleShape)
                                .clickable { onColor(i) }
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onDelete != null) {
                        Text("删除", fontSize = 12.sp, color = C.Danger, modifier = Modifier.clickable { onDelete() }.padding(8.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消", color = C.Ink2) }
                    TextButton(onClick = onSave, enabled = value.isNotBlank() || editing) { Text("保存", color = C.Brand) }
                }
            }
        }
    }
}

@Composable
fun BookInfoDialog(book: Book, percent: Float, chapterTitle: String, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = C.Card,
        title = { Text(book.title, color = C.Ink) },
        text = {
            Column {
                Text("${book.author} · ${book.format}", fontSize = 12.sp, color = C.Ink2)
                Spacer(Modifier.height(10.dp))
                Text("${book.chapterCount} 章 · ${"%,d".format(book.charCount)} 字 · ${formatSize(book.sizeBytes)}", fontSize = 12.sp, color = C.Ink3)
                Spacer(Modifier.height(6.dp))
                Text("当前：$chapterTitle", fontSize = 12.sp, color = C.Ink2)
                Spacer(Modifier.height(6.dp))
                Text("进度：${"%.2f".format(percent * 100)}%", fontSize = 12.sp, color = C.Ink2)
                Spacer(Modifier.height(6.dp))
                Text("累计阅读：${formatDuration(book.readingSeconds)}", fontSize = 12.sp, color = C.Ink3)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭", color = C.Brand) } }
    )
}

private fun formatDate(ts: Long): String {
    if (ts <= 0) return ""
    return SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.CHINA).format(Date(ts))
}
