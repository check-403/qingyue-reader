package com.qingye.reader.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavController
import com.qingye.reader.data.Book
import com.qingye.reader.data.SampleBooks
import com.qingye.reader.data.ShelfGroup
import com.qingye.reader.data.formatDuration
import com.qingye.reader.ui.C
import com.qingye.reader.ui.LocalLibrary
import com.qingye.reader.ui.LocalPrefs
import com.qingye.reader.ui.BookCover
import com.qingye.reader.ui.Divider as Line
import com.qingye.reader.ui.EmptyState
import com.qingye.reader.ui.LabelPill
import com.qingye.reader.ui.StatChip
import com.qingye.reader.ui.ThinProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ProgressFilter(val label: String) { ALL("全部"), READING("在读"), FINISHED("已读完"), UNREAD("未读") }

private data class SortOption(val key: String, val label: String)

private val sortOptions = listOf(
    SortOption("recent", "最近阅读"),
    SortOption("added", "添加时间"),
    SortOption("title", "书名"),
    SortOption("progress", "阅读进度")
)

internal fun computeBulkPinTarget(books: List<Book>): Boolean = books.any { !it.pinned }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ShelfScreen(nav: NavController) {
    val library = LocalLibrary.current
    val prefs = LocalPrefs.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val books = library.data.books
    val groups = library.data.groups

    var selectionMode by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var showFilter by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var detailBook by remember { mutableStateOf<Book?>(null) }
    var groupTargets by remember { mutableStateOf<Set<String>?>(null) }
    var deleteTargets by remember { mutableStateOf<Set<String>?>(null) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var managingGroup by remember { mutableStateOf<ShelfGroup?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    var groupFilter by remember { mutableStateOf<String?>(null) }
    var progressFilter by remember { mutableStateOf(ProgressFilter.ALL) }
    var sort by remember { mutableStateOf(prefs.sort) }
    var view by remember { mutableStateOf(prefs.shelfView) }

    val filtered = remember(books, groupFilter, progressFilter, sort, groups) {
        val collator = Collator.getInstance(Locale.CHINA)
        val list = books.asSequence()
            .filter {
                when (groupFilter) {
                    null -> true
                    "none" -> it.groupId == null
                    else -> it.groupId == groupFilter
                }
            }
            .filter {
                when (progressFilter) {
                    ProgressFilter.ALL -> true
                    ProgressFilter.READING -> !it.finished && !it.isUnread
                    ProgressFilter.FINISHED -> it.finished
                    ProgressFilter.UNREAD -> it.isUnread
                }
            }
            .toList()
        val comparator: Comparator<Book> = when (sort) {
            "recent" -> compareByDescending<Book> { it.lastReadAt }.thenByDescending { it.addedAt }
            "added" -> compareByDescending { it.addedAt }
            "title" -> Comparator { a, b -> collator.compare(a.title, b.title) }
            "progress" -> compareByDescending { it.percent }
            else -> compareByDescending { it.lastReadAt }
        }
        list.sortedWith(compareByDescending<Book> { it.pinned }.then(comparator))
    }

    LaunchedEffect(books) {
        val ids = books.map { it.id }.toSet()
        selected.retainAll(ids)
        if (selected.isEmpty() && selectionMode) selectionMode = false
    }

    fun openBook(book: Book) {
        prefs.saveLastBook(book.id)
        nav.navigate("reader/${book.id}")
    }

    fun enterSelection(id: String) {
        if (!selectionMode) {
            selectionMode = true
            selected.clear()
        }
        if (selected.contains(id)) selected.remove(id) else selected.add(id)
    }

    fun exitSelection() {
        selectionMode = false
        selected.clear()
    }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Column(Modifier.fillMaxSize()) {
            if (selectionMode) {
                SelectionHeader(
                    count = selected.size,
                    allSelected = filtered.isNotEmpty() && selected.size == filtered.size,
                    onSelectAll = {
                        if (selected.size == filtered.size) selected.clear()
                        else { selected.clear(); selected.addAll(filtered.map { it.id }) }
                    },
                    onDone = { exitSelection() }
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("书架", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.Ink)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { showSearch = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Outlined.Search, "搜索", tint = C.Ink, modifier = Modifier.size(23.dp))
                    }
                    IconButton(onClick = { showOverflow = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Outlined.MoreVert, "更多", tint = C.Ink, modifier = Modifier.size(23.dp))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 22.dp, end = 18.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatChip("本周阅读 ${formatDuration(library.weekSeconds())}") { nav.navigate("stats") }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "筛选",
                        fontSize = 12.sp,
                        color = C.Ink2,
                        modifier = Modifier.clickable { showFilter = true }.padding(horizontal = 7.dp, vertical = 6.dp)
                    )
                    Box(Modifier.width(1.dp).height(11.dp).background(C.Line))
                    Text(
                        "编辑",
                        fontSize = 12.sp,
                        color = C.Ink2,
                        modifier = Modifier.clickable {
                            selectionMode = true
                            selected.clear()
                        }.padding(horizontal = 7.dp, vertical = 6.dp)
                    )
                }
            }

            if (filtered.isEmpty()) {
                EmptyState(
                    icon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = C.Brand, modifier = Modifier.size(32.dp)) },
                    title = if (books.isEmpty()) "书架还是空的" else "没有符合条件的书",
                    subtitle = if (books.isEmpty()) "导入本地 TXT / EPUB，开始安静的阅读" else "换个筛选条件看看",
                    action = {
                        if (books.isEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PrimaryButton("本机导入") { nav.navigate("localImport") }
                                SecondaryButton("示例书") {
                                    scope.launch {
                                        showImport = true
                                        importText = "正在放入示例书"
                                        SampleBooks.seedIfNeeded(context, library, force = true)
                                        showImport = false
                                    }
                                }
                            }
                        } else {
                            SecondaryButton("清除筛选") {
                                groupFilter = null
                                progressFilter = ProgressFilter.ALL
                            }
                        }
                    }
                )
            } else if (view == "grid") {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = if (selectionMode) 150.dp else 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { book ->
                        GridBook(
                            book = book,
                            selected = selected.contains(book.id),
                            selectionMode = selectionMode,
                            onClick = { if (selectionMode) enterSelection(book.id) else openBook(book) },
                            onLongClick = { enterSelection(book.id) }
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = if (selectionMode) 150.dp else 20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.id }) { book ->
                        ListBook(
                            book = book,
                            selected = selected.contains(book.id),
                            selectionMode = selectionMode,
                            onClick = { if (selectionMode) enterSelection(book.id) else openBook(book) },
                            onLongClick = { enterSelection(book.id) }
                        )
                    }
                }
            }
        }

        if (selectionMode) {
            SelectionBar(
                modifier = Modifier.align(Alignment.BottomCenter),
                enabled = selected.isNotEmpty(),
                onPin = {
                    val targetBooks = selected.mapNotNull { library.bookById(it) }
                    val pin = computeBulkPinTarget(targetBooks)
                    library.setPinned(selected.toSet(), pin)
                    Toast.makeText(context, if (pin) "已置顶" else "已取消置顶", Toast.LENGTH_SHORT).show()
                },
                onGroup = { groupTargets = selected.toSet() },
                onShare = {
                    val list = selected.mapNotNull { library.bookById(it) }
                    shareBooks(context, list)
                },
                onMarkRead = {
                    val markRead = selected.mapNotNull { library.bookById(it) }.any { !it.finished }
                    library.setFinished(selected.toSet(), markRead)
                    Toast.makeText(context, if (markRead) "已标记为已读完" else "已重置为未读", Toast.LENGTH_SHORT).show()
                },
                onDelete = { deleteTargets = selected.toSet() },
                onMore = {
                    if (selected.size == 1) {
                        detailBook = library.bookById(selected.first())
                    } else {
                        Toast.makeText(context, "已选择 ${selected.size} 本书", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }

    if (showFilter) {
        FilterSheet(
            groups = groups,
            groupFilter = groupFilter,
            sort = sort,
            view = view,
            progressFilter = progressFilter,
            onDismiss = { showFilter = false },
            onGroup = { groupFilter = it },
            onSort = { sort = it; prefs.saveSort(it) },
            onView = { view = it; prefs.saveShelfView(it) },
            onProgress = { progressFilter = it },
            onCreateGroup = { showCreateGroupDialog = true },
            onManageGroup = { managingGroup = it }
        )
    }

    if (showCreateGroupDialog) {
        var groupName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            containerColor = C.Card,
            title = { Text("新建分组", color = C.Ink) },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    placeholder = { Text("输入分组名称", color = C.Ink3) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = C.Brand,
                        unfocusedBorderColor = C.Line,
                        cursorColor = C.Brand
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = groupName.isNotBlank(),
                    onClick = {
                        val g = library.addGroup(groupName.trim())
                        groupFilter = g.id
                        showCreateGroupDialog = false
                    }
                ) { Text("创建", color = C.Brand) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroupDialog = false }) { Text("取消", color = C.Ink2) }
            }
        )
    }

    managingGroup?.let { g ->
        var groupName by remember(g.id) { mutableStateOf(g.name) }
        AlertDialog(
            onDismissRequest = { managingGroup = null },
            containerColor = C.Card,
            title = { Text("管理分组", color = C.Ink) },
            text = {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    placeholder = { Text("分组名称", color = C.Ink3) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = C.Brand,
                        unfocusedBorderColor = C.Line,
                        cursorColor = C.Brand
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = groupName.isNotBlank(),
                    onClick = {
                        library.renameGroup(g.id, groupName.trim())
                        managingGroup = null
                    }
                ) { Text("保存", color = C.Brand) }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            library.deleteGroup(g.id)
                            if (groupFilter == g.id) groupFilter = null
                            managingGroup = null
                        }
                    ) { Text("删除", color = C.Danger) }
                    TextButton(onClick = { managingGroup = null }) { Text("取消", color = C.Ink2) }
                }
            }
        )
    }

    if (showOverflow) {
        ModalBottomSheet(
            onDismissRequest = { showOverflow = false },
            containerColor = C.Card,
            dragHandle = { SheetHandle() }
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                SheetAction(Icons.Outlined.Add, "本机导入") {
                    showOverflow = false
                    nav.navigate("localImport")
                }
                SheetAction(Icons.AutoMirrored.Outlined.MenuBook, "导入示例书") {
                    showOverflow = false
                    scope.launch {
                        showImport = true
                        importText = "正在放入示例书"
                        SampleBooks.seedIfNeeded(context, library, force = true)
                        showImport = false
                    }
                }
                SheetAction(
                    if (view == "grid") Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                    if (view == "grid") "切换为列表" else "切换为网格"
                ) {
                    view = if (view == "grid") "list" else "grid"
                    prefs.saveShelfView(view)
                    showOverflow = false
                }
                SheetAction(Icons.AutoMirrored.Outlined.Sort, "书架排序与筛选") {
                    showOverflow = false
                    showFilter = true
                }
                SheetAction(Icons.Outlined.Info, "关于青阅") {
                    showOverflow = false
                    showAbout = true
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "取消",
                    modifier = Modifier.fillMaxWidth().clickable { showOverflow = false }.padding(16.dp),
                    textAlign = TextAlign.Center,
                    color = C.Ink3,
                    fontSize = 13.sp
                )
            }
        }
    }

    if (showSearch) {
        LibrarySearchDialog(
            books = books,
            onDismiss = { showSearch = false },
            onOpen = { showSearch = false; openBook(it) }
        )
    }

    if (showImport) {
        Dialog(onDismissRequest = {}) {
            Surface(shape = RoundedCornerShape(16.dp), color = C.Card) {
                Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = C.Brand, strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(importText, fontSize = 14.sp, color = C.Ink)
                }
            }
        }
    }

    detailBook?.let { book ->
        BookDetailSheet(
            book = book,
            group = groups.firstOrNull { it.id == book.groupId },
            onDismiss = { detailBook = null },
            onRead = { detailBook = null; openBook(book) },
            onGroup = { detailBook = null; groupTargets = setOf(book.id) },
            onDelete = { detailBook = null; deleteTargets = setOf(book.id) }
        )
    }

    groupTargets?.let { ids ->
        GroupPickerSheet(
            groups = groups,
            onDismiss = { groupTargets = null },
            onPick = { gid ->
                library.setGroup(ids, gid)
                groupTargets = null
                if (selectionMode) exitSelection()
            },
            onCreate = { name ->
                val g = library.addGroup(name)
                library.setGroup(ids, g.id)
                groupTargets = null
                if (selectionMode) exitSelection()
            }
        )
    }

    deleteTargets?.let { ids ->
        val names = ids.mapNotNull { library.bookById(it)?.title }
        AlertDialog(
            onDismissRequest = { deleteTargets = null },
            containerColor = C.Card,
            title = { Text("删除书籍", color = C.Ink) },
            text = {
                Text(
                    if (ids.size == 1) "确定删除《${names.firstOrNull() ?: ""}》？阅读进度和笔记也会一并删除。"
                    else "确定删除这 ${ids.size} 本书？阅读进度和笔记也会一并删除。",
                    color = C.Ink2
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    library.deleteBooks(ids)
                    deleteTargets = null
                    exitSelection()
                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = C.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTargets = null }) { Text("取消", color = C.Ink2) } }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            containerColor = C.Card,
            title = { Text("青阅", color = C.Ink) },
            text = {
                Text(
                    "一个安静的本地阅读器。\n\n支持 TXT / EPUB 导入、分页阅读、仿真翻页、目录、书签、划线笔记、全文搜索与阅读统计。\n\n所有书籍与笔记只保存在本机，不联网、不上传。功能与交互参考了掌阅 iReader 的阅读模块，代码与视觉均为独立实现，不含原应用素材。",
                    color = C.Ink2,
                    lineHeight = 20.sp
                )
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("知道了", color = C.Brand) } }
        )
    }
}

@Composable
private fun SelectionHeader(count: Int, allSelected: Boolean, onSelectAll: () -> Unit, onDone: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onSelectAll) {
            Text(if (allSelected) "取消全选" else "全选", color = C.Ink, fontSize = 13.sp)
        }
        Spacer(Modifier.weight(1f))
        Text("已选择 $count 本书", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = C.Ink)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onDone) { Text("完成", color = C.Brand, fontSize = 13.sp) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridBook(book: Book, selected: Boolean, selectionMode: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.84f).clip(RoundedCornerShape(6.dp))
                .border(1.dp, C.Line.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
        ) {
            BookCover(book, Modifier.fillMaxSize(), radius = 6.dp)
            if (book.pinned) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).clip(CircleShape)
                        .background(Color(0x99000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.PushPin, null, tint = Color.White, modifier = Modifier.size(11.dp))
                }
            }
            if (selectionMode) {
                Box(Modifier.fillMaxSize().background(if (selected) Color(0x22000000) else Color(0x33000000)))
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(7.dp).size(21.dp).clip(CircleShape)
                        .background(if (selected) C.Brand else Color(0xCC000000)),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            book.title,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            color = C.Ink,
            fontWeight = if (book.isUnread) FontWeight.Normal else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(3.dp))
        Text(
            book.progressLabel,
            fontSize = 11.sp,
            color = if (book.finished) C.Brand else C.Ink3
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListBook(book: Book, selected: Boolean, selectionMode: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(52.dp).height(70.dp).clip(RoundedCornerShape(4.dp))) {
            BookCover(book, Modifier.fillMaxSize(), radius = 4.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, fontSize = 15.sp, color = C.Ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(book.author, fontSize = 12.sp, color = C.Ink3, maxLines = 1)
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(book.progressLabel, fontSize = 11.sp, color = if (book.finished) C.Brand else C.Ink3)
                if (book.lastReadAt > 0) {
                    Spacer(Modifier.width(10.dp))
                    Text(relativeDate(book.lastReadAt), fontSize = 11.sp, color = C.Ink3)
                }
            }
        }
        if (selectionMode) {
            Box(
                Modifier.size(21.dp).clip(CircleShape).background(if (selected) C.Brand else C.Soft),
                contentAlignment = Alignment.Center
            ) {
                if (selected) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        } else {
            ThinProgress(book.percent, Modifier.width(42.dp), if (book.finished) C.Brand else C.Ink3)
        }
    }
}

@Composable
private fun SelectionBar(
    modifier: Modifier = Modifier,
    enabled: Boolean,
    onPin: () -> Unit,
    onGroup: () -> Unit,
    onShare: () -> Unit,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit,
    onMore: () -> Unit
) {
    Surface(modifier = modifier.fillMaxWidth(), color = C.Card, shadowElevation = 10.dp) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth()) {
                BarAction(Icons.Outlined.PushPin, "置顶", onPin, Modifier.weight(1f), enabled = enabled)
                BarAction(Icons.AutoMirrored.Outlined.DriveFileMove, "移动到", onGroup, Modifier.weight(1f), enabled = enabled)
                BarAction(Icons.Outlined.Share, "分享", onShare, Modifier.weight(1f), enabled = enabled)
            }
            Row(Modifier.fillMaxWidth()) {
                BarAction(Icons.Outlined.CheckCircle, "标记已读", onMarkRead, Modifier.weight(1f), enabled = enabled)
                BarAction(Icons.Outlined.Delete, "删除", onDelete, Modifier.weight(1f), danger = true, enabled = enabled)
                BarAction(Icons.Outlined.MoreHoriz, "更多", onMore, Modifier.weight(1f), enabled = enabled)
            }
        }
    }
}

@Composable
private fun BarAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    danger: Boolean = false,
    enabled: Boolean = true
) {
    val iconColor = when {
        !enabled -> C.Ink3.copy(alpha = 0.4f)
        danger -> C.Danger
        else -> C.Ink
    }
    val textColor = when {
        !enabled -> C.Ink3.copy(alpha = 0.4f)
        danger -> C.Danger
        else -> C.Ink2
    }
    Column(
        modifier.clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = iconColor, modifier = Modifier.size(21.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 10.5.sp, color = textColor)
    }
}

@Composable
private fun SheetHandle() {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(C.Line))
    }
}

@Composable
private fun SheetAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = C.Ink2, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, fontSize = 14.sp, color = C.Ink)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun FilterSheet(
    groups: List<ShelfGroup>,
    groupFilter: String?,
    sort: String,
    view: String,
    progressFilter: ProgressFilter,
    onDismiss: () -> Unit,
    onGroup: (String?) -> Unit,
    onSort: (String) -> Unit,
    onView: (String) -> Unit,
    onProgress: (ProgressFilter) -> Unit,
    onCreateGroup: () -> Unit,
    onManageGroup: (ShelfGroup) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.Card, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Text("筛选与排序", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分组", fontSize = 12.sp, color = C.Ink3)
                if (groups.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text("点编辑图标可重命名或删除", fontSize = 10.sp, color = C.Ink3.copy(alpha = 0.7f))
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowChips {
                ChipItem("全部", groupFilter == null) { onGroup(null) }
                ChipItem("未分组", groupFilter == "none") { onGroup("none") }
                groups.forEach { g ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (groupFilter == g.id) C.BrandSoft else C.Soft)
                            .combinedClickable(
                                onClick = { onGroup(g.id) },
                                onLongClick = { onManageGroup(g) }
                            )
                            .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            g.name,
                            fontSize = 12.sp,
                            color = if (groupFilter == g.id) C.Brand else C.Ink2,
                            fontWeight = if (groupFilter == g.id) FontWeight.Medium else FontWeight.Normal
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.Outlined.Edit,
                            "管理分组",
                            tint = (if (groupFilter == g.id) C.Brand else C.Ink3).copy(alpha = 0.7f),
                            modifier = Modifier.size(14.dp).clickable { onManageGroup(g) }
                        )
                    }
                }
                ChipItem("+ 新建", false, onClick = onCreateGroup)
            }
            Spacer(Modifier.height(18.dp))
            Text("阅读状态", fontSize = 12.sp, color = C.Ink3)
            Spacer(Modifier.height(8.dp))
            FlowChips {
                ProgressFilter.values().forEach { p -> ChipItem(p.label, progressFilter == p) { onProgress(p) } }
            }
            Spacer(Modifier.height(18.dp))
            Text("排序", fontSize = 12.sp, color = C.Ink3)
            Spacer(Modifier.height(8.dp))
            FlowChips {
                sortOptions.forEach { s -> ChipItem(s.label, sort == s.key) { onSort(s.key) } }
            }
            Spacer(Modifier.height(18.dp))
            Text("显示方式", fontSize = 12.sp, color = C.Ink3)
            Spacer(Modifier.height(8.dp))
            FlowChips {
                ChipItem("网格", view == "grid") { onView("grid") }
                ChipItem("列表", view == "list") { onView("list") }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowChips(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) { content() }
}

@Composable
private fun ChipItem(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = C.Soft,
            labelColor = C.Ink2,
            selectedContainerColor = C.BrandSoft,
            selectedLabelColor = C.Brand
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color.Transparent,
            selectedBorderColor = Color.Transparent
        )
    )
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(C.Brand).clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp)
    ) {
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.Line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 11.dp)
    ) {
        Text(text, color = C.Ink2, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookDetailSheet(
    book: Book,
    group: ShelfGroup?,
    onDismiss: () -> Unit,
    onRead: () -> Unit,
    onGroup: () -> Unit,
    onDelete: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.Card, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp)) {
            Row {
                Box(Modifier.width(88.dp).height(118.dp).clip(RoundedCornerShape(6.dp))) {
                    BookCover(book, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(book.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                    Spacer(Modifier.height(6.dp))
                    Text(book.author, fontSize = 13.sp, color = C.Ink2)
                    Spacer(Modifier.height(12.dp))
                    Row {
                        LabelPill(book.format)
                        if (group != null) {
                            Spacer(Modifier.width(6.dp))
                            LabelPill(group.name, bg = C.Soft, fg = C.Ink2)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "${book.chapterCount} 章 · ${"%,d".format(book.charCount)} 字 · ${com.qingye.reader.data.formatSize(book.sizeBytes)}",
                        fontSize = 11.sp,
                        color = C.Ink3
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(book.progressLabel, fontSize = 12.sp, color = C.Brand)
                Spacer(Modifier.weight(1f))
                Text(if (book.lastReadAt > 0) "上次阅读 ${relativeDate(book.lastReadAt)}" else "尚未开始", fontSize = 11.sp, color = C.Ink3)
            }
            Spacer(Modifier.height(8.dp))
            ThinProgress(book.percent, Modifier.fillMaxWidth(), C.Brand)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(50)).background(C.Brand)
                        .clickable(onClick = onRead).padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (book.isUnread) "开始阅读" else "继续阅读", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Box(
                    Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.Line, RoundedCornerShape(50))
                        .clickable(onClick = onGroup).padding(horizontal = 16.dp, vertical = 13.dp)
                ) { Text("分组", color = C.Ink2, fontSize = 13.sp) }
                Box(
                    Modifier.clip(RoundedCornerShape(50)).border(1.dp, C.Line, RoundedCornerShape(50))
                        .clickable(onClick = onDelete).padding(horizontal = 16.dp, vertical = 13.dp)
                ) { Text("删除", color = C.Danger, fontSize = 13.sp) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupPickerSheet(
    groups: List<ShelfGroup>,
    onDismiss: () -> Unit,
    onPick: (String?) -> Unit,
    onCreate: (String) -> Unit
) {
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = C.Card, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            Text("移动到分组", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
            Spacer(Modifier.height(14.dp))
            GroupRow("未分组", null, onPick)
            groups.forEach { g -> GroupRow(g.name, g.id, onPick) }
            if (!creating) {
                Row(
                    Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Add, null, tint = C.Brand, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("新建分组", color = C.Brand, fontSize = 14.sp)
                }
            } else {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("分组名称", color = C.Ink3) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = C.Brand,
                        unfocusedBorderColor = C.Line,
                        cursorColor = C.Brand
                    )
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = { creating = false; name = "" }) { Text("取消", color = C.Ink2) }
                    TextButton(
                        onClick = { if (name.isNotBlank()) onCreate(name.trim()) },
                        enabled = name.isNotBlank()
                    ) { Text("创建", color = C.Brand) }
                }
            }
        }
    }
}

@Composable
private fun GroupRow(name: String, id: String?, onPick: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onPick(id) }.padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (id == null) C.Ink3 else C.Brand))
        Spacer(Modifier.width(12.dp))
        Text(name, fontSize = 14.sp, color = C.Ink)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySearchDialog(books: List<Book>, onDismiss: () -> Unit, onOpen: (Book) -> Unit) {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val results = remember(query, books) {
        if (query.isBlank()) emptyList()
        else books.filter {
            it.title.contains(query, true) || it.author.contains(query, true)
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = C.Bg) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭", tint = C.Ink) }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        placeholder = { Text("搜索书架里的书", color = C.Ink3, fontSize = 14.sp) },
                        singleLine = true,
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
                if (query.isBlank()) {
                    Text(
                        "输入书名或作者",
                        Modifier.fillMaxWidth().padding(top = 80.dp),
                        textAlign = TextAlign.Center,
                        color = C.Ink3,
                        fontSize = 13.sp
                    )
                } else if (results.isEmpty()) {
                    Text(
                        "没有找到相关的书",
                        Modifier.fillMaxWidth().padding(top = 80.dp),
                        textAlign = TextAlign.Center,
                        color = C.Ink3,
                        fontSize = 13.sp
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(results, key = { it.id }) { book ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpen(book) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.width(40.dp).height(54.dp).clip(RoundedCornerShape(4.dp))) {
                                    BookCover(book, Modifier.fillMaxSize(), radius = 4.dp)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(book.title, fontSize = 14.sp, color = C.Ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(3.dp))
                                    Text("${book.author} · ${book.progressLabel}", fontSize = 11.sp, color = C.Ink3)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shareBooks(context: android.content.Context, books: List<Book>) {
    if (books.isEmpty()) return
    val text = if (books.size == 1) {
        "我在青阅读《${books[0].title}》，${books[0].progressLabel}。"
    } else {
        "我在青阅读了这几本书：\n" + books.joinToString("\n") { "《${it.title}》 ${it.progressLabel}" }
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "分享"))
}

private fun relativeDate(ts: Long): String {
    if (ts <= 0) return ""
    val now = System.currentTimeMillis()
    val diff = now - ts
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000} 分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000} 小时前"
        diff < 172_800_000 -> "昨天"
        diff < 604_800_000 -> "${diff / 86_400_000} 天前"
        else -> SimpleDateFormat("M月d日", Locale.CHINA).format(Date(ts))
    }
}
