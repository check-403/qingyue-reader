package com.qingye.reader.ui.screens

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.qingye.reader.data.BookImporter
import com.qingye.reader.data.DuplicateBookException
import com.qingye.reader.data.LocalBookCandidate
import com.qingye.reader.data.LocalBookScanner
import com.qingye.reader.data.LocalDirEntry
import com.qingye.reader.data.LocalScanResult
import com.qingye.reader.data.StorageRoot
import com.qingye.reader.data.formatSize
import com.qingye.reader.ui.C
import com.qingye.reader.ui.EmptyState
import com.qingye.reader.ui.LabelPill
import com.qingye.reader.ui.LocalLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private enum class ImportTab(val label: String) {
    SMART("智能导入"),
    DIRECTORY("手机目录")
}

private enum class ImportSort(val label: String) {
    TIME("按时间倒序"),
    NAME("按文件名称"),
    SIZE("按文件大小")
}

/**
 * 掌阅式本机导入：
 * - 智能导入：扫描手机存储中的 TXT / EPUB，支持搜索、排序、多选、去重标记；
 * - 手机目录：从存储根目录逐级浏览，边看边选，可跨目录累积选择；
 * - 可选按所在目录创建书架分组；
 * - 无“所有文件访问”权限时仍可回退到系统文件选择器导入。
 */
@Composable
fun LocalImportScreen(nav: NavController) {
    val context = LocalContext.current
    val library = LocalLibrary.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(ImportTab.SMART) }
    var hasAccess by remember { mutableStateOf(LocalBookScanner.hasStorageAccess(context)) }
    var showSearch by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(ImportSort.TIME) }
    var showSortMenu by remember { mutableStateOf(false) }

    var smartSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dirSelected by remember { mutableStateOf<Map<String, LocalBookCandidate>>(emptyMap()) }

    var scanning by remember { mutableStateOf(false) }
    var scanResult by remember { mutableStateOf(LocalScanResult(emptyList())) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanVersion by remember { mutableIntStateOf(0) }

    var roots by remember { mutableStateOf<List<StorageRoot>>(emptyList()) }
    var rootIndex by remember { mutableIntStateOf(0) }
    var currentDir by remember { mutableStateOf<File?>(null) }
    var dirEntries by remember { mutableStateOf<List<LocalDirEntry>>(emptyList()) }
    var dirLoading by remember { mutableStateOf(false) }
    var dirError by remember { mutableStateOf<String?>(null) }
    var dirVersion by remember { mutableIntStateOf(0) }

    var importing by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var pendingGroupImport by remember { mutableStateOf<List<LocalBookCandidate>?>(null) }

    val collator = remember { Collator.getInstance(Locale.CHINA) }
    val inLibraryPaths = remember(library.data.books) {
        library.data.books.mapNotNull { it.sourcePath }.toSet()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAccess = LocalBookScanner.hasStorageAccess(context)
        if (!granted) {
            Toast.makeText(context, "未授予存储读取权限，可改用系统文件选择器", Toast.LENGTH_SHORT).show()
        }
    }

    val systemPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            importing = true
            var ok = 0
            val failures = ArrayList<String>()
            uris.forEachIndexed { index, uri ->
                importText = "正在导入 ${index + 1} / ${uris.size}"
                try {
                    BookImporter.import(context, library, uri)
                    ok++
                } catch (e: DuplicateBookException) {
                    failures.add("《${e.existingTitle}》已在书架")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures.add(e.message ?: "导入失败")
                }
            }
            importing = false
            Toast.makeText(context, importSummary(ok, failures), Toast.LENGTH_LONG).show()
            scanVersion++
            dirVersion++
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAccess = LocalBookScanner.hasStorageAccess(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasAccess) {
        if (!hasAccess) {
            roots = emptyList()
            currentDir = null
            dirEntries = emptyList()
            smartSelected = emptySet()
            dirSelected = emptyMap()
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) { LocalBookScanner.storageRoots(context) }
        roots = loaded
        if (currentDir == null || loaded.none { it.dir.absolutePath == currentDir?.absolutePath }) {
            rootIndex = 0
            currentDir = loaded.firstOrNull()?.dir
        }
    }

    LaunchedEffect(inLibraryPaths) {
        smartSelected = smartSelected.filterNot { it in inLibraryPaths }.toSet()
        dirSelected = dirSelected.filterKeys { it !in inLibraryPaths }
    }

    LaunchedEffect(hasAccess, scanVersion) {
        if (!hasAccess) return@LaunchedEffect
        scanning = true
        scanError = null
        try {
            scanResult = LocalBookScanner.scan(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            scanError = e.message ?: "扫描本机存储失败"
        } finally {
            scanning = false
        }
    }

    val activeRoot = roots.getOrNull(rootIndex) ?: roots.firstOrNull()

    LaunchedEffect(hasAccess, currentDir, rootIndex, dirVersion) {
        val dir = currentDir
        if (!hasAccess || dir == null) {
            dirEntries = emptyList()
            return@LaunchedEffect
        }
        val root = roots.getOrNull(rootIndex) ?: roots.firstOrNull()
        if (root == null) {
            dirEntries = emptyList()
            return@LaunchedEffect
        }
        dirLoading = true
        dirError = null
        try {
            dirEntries = LocalBookScanner.listDirectory(root, dir)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dirError = e.message ?: "无法读取该目录"
            dirEntries = emptyList()
        } finally {
            dirLoading = false
        }
    }

    val sortedSmart = remember(scanResult.books, query, sort, collator) {
        val q = query.trim()
        scanResult.books
            .asSequence()
            .filter { candidate ->
                q.isEmpty() ||
                    candidate.title.contains(q, true) ||
                    candidate.location.contains(q, true) ||
                    candidate.format.contains(q, true)
            }
            .sortedWith(candidateComparator(sort, collator))
            .toList()
    }

    val sortedDir = remember(dirEntries, query, sort, collator) {
        val q = query.trim()
        val filtered = dirEntries.filter { entry ->
            q.isEmpty() ||
                entry.file.name.contains(q, true) ||
                entry.candidate?.title?.contains(q, true) == true
        }
        val nameComparator = Comparator<LocalDirEntry> { a, b -> collator.compare(a.file.name, b.file.name) }
        filtered.sortedWith(Comparator { a, b ->
            when {
                a.isDirectory != b.isDirectory -> if (a.isDirectory) -1 else 1
                a.isDirectory -> nameComparator.compare(a, b)
                else -> when (sort) {
                    ImportSort.TIME -> (b.candidate?.modifiedAt ?: 0L).compareTo(a.candidate?.modifiedAt ?: 0L)
                    ImportSort.NAME -> nameComparator.compare(a, b)
                    ImportSort.SIZE -> (b.candidate?.sizeBytes ?: 0L).compareTo(a.candidate?.sizeBytes ?: 0L)
                }
            }
        })
    }

    val selectableSmart = sortedSmart.filter { it.path !in inLibraryPaths }
    val allSmartSelected = selectableSmart.isNotEmpty() && selectableSmart.all { it.path in smartSelected }
    val selectableDir = sortedDir.mapNotNull { entry ->
        entry.candidate?.takeIf { !entry.isDirectory && it.path !in inLibraryPaths }
    }
    val allDirSelected = selectableDir.isNotEmpty() && selectableDir.all { it.path in dirSelected }

    fun requestStorageAccess() {
        if (LocalBookScanner.needsRuntimePermission()) {
            permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        } else {
            LocalBookScanner.openStorageAccessSettings(context)
        }
    }

    fun toggleSmart(candidate: LocalBookCandidate) {
        if (candidate.path in inLibraryPaths) return
        smartSelected = if (candidate.path in smartSelected) {
            smartSelected - candidate.path
        } else {
            smartSelected + candidate.path
        }
    }

    fun toggleDir(candidate: LocalBookCandidate) {
        if (candidate.path in inLibraryPaths) return
        dirSelected = if (candidate.path in dirSelected) {
            dirSelected - candidate.path
        } else {
            dirSelected + (candidate.path to candidate)
        }
    }

    fun selectedCandidates(): List<LocalBookCandidate> = when (tab) {
        ImportTab.SMART -> scanResult.books.filter { it.path in smartSelected }
        ImportTab.DIRECTORY -> dirSelected.values.toList()
    }

    fun beginImport(items: List<LocalBookCandidate>, groupByFolder: Boolean) {
        pendingGroupImport = null
        if (items.isEmpty()) return
        scope.launch {
            importing = true
            var ok = 0
            var grouped = 0
            val failures = ArrayList<String>()
            val groupIds = HashMap<String, String>()
            items.forEachIndexed { index, item ->
                importText = "正在加入书架 ${index + 1} / ${items.size}：${item.title.take(18)}"
                try {
                    val book = BookImporter.importLocal(context, library, item.file)
                    ok++
                    if (groupByFolder && item.folderName.isNotBlank()) {
                        val groupId = groupIds[item.folderName] ?: run {
                            val existing = library.data.groups.firstOrNull { it.name == item.folderName }
                            val id = existing?.id ?: library.addGroup(item.folderName).id
                            groupIds[item.folderName] = id
                            id
                        }
                        library.setGroup(setOf(book.id), groupId)
                        grouped++
                    }
                } catch (e: DuplicateBookException) {
                    failures.add("《${e.existingTitle}》已在书架")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures.add("《${item.title}》${e.message ?: "导入失败"}")
                }
            }
            importing = false
            smartSelected = emptySet()
            dirSelected = emptyMap()
            val base = importSummary(ok, failures)
            val message = if (grouped > 0) "$base，并归入目录分组" else base
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    fun requestImportSelected() {
        val items = selectedCandidates()
        if (items.isEmpty()) return
        if (items.any { it.folderName.isNotBlank() }) {
            pendingGroupImport = items
        } else {
            beginImport(items, groupByFolder = false)
        }
    }

    fun switchDirectory(dir: File) {
        val root = activeRoot ?: return
        if (!LocalBookScanner.isInsideRoot(root, dir)) return
        currentDir = dir
        query = ""
        showSearch = false
    }

    fun goUpDirectory() {
        val root = activeRoot ?: return
        val dir = currentDir ?: return
        val parent = dir.parentFile
        currentDir = if (parent != null && LocalBookScanner.isInsideRoot(root, parent)) parent else root.dir
        query = ""
        showSearch = false
    }

    val selectedCount = if (tab == ImportTab.SMART) smartSelected.size else dirSelected.size

    BackHandler(
        enabled = hasAccess && tab == ImportTab.DIRECTORY && activeRoot != null &&
            currentDir != null && currentDir?.absolutePath != activeRoot.dir.absolutePath
    ) {
        goUpDirectory()
    }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        Column(Modifier.fillMaxSize()) {
            // ---- top bar ----
            Row(
                Modifier.fillMaxWidth().padding(start = 6.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { nav.popBackStack() }, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = C.Ink, modifier = Modifier.size(23.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("本机导入", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                    Text(
                        "TXT / EPUB · 只复制到本机书架",
                        fontSize = 10.5.sp,
                        color = C.Ink3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) query = ""
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        if (showSearch) Icons.Outlined.Close else Icons.Outlined.Search,
                        if (showSearch) "关闭搜索" else "搜索",
                        tint = C.Ink,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Sort, "排序", tint = C.Ink, modifier = Modifier.size(22.dp))
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        ImportSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.label,
                                        fontSize = 13.sp,
                                        color = if (sort == option) C.Brand else C.Ink,
                                        fontWeight = if (sort == option) FontWeight.Medium else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    sort = option
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // ---- tabs ----
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(12.dp)).background(C.Soft).padding(3.dp)
            ) {
                ImportTab.entries.forEach { item ->
                    val selected = tab == item
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                            .background(if (selected) C.Card else Color.Transparent)
                            .clickable {
                                tab = item
                                query = ""
                                showSearch = false
                            }.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            item.label,
                            fontSize = 13.sp,
                            color = if (selected) C.Brand else C.Ink2,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            if (showSearch) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    placeholder = { Text("搜索书名或目录", color = C.Ink3, fontSize = 13.sp) },
                    singleLine = true,
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, null, tint = C.Ink3, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Outlined.Close, "清空", tint = C.Ink3, modifier = Modifier.size(17.dp))
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = C.Brand,
                        unfocusedBorderColor = C.Line,
                        cursorColor = C.Brand,
                        focusedContainerColor = C.Card,
                        unfocusedContainerColor = C.Card
                    )
                )
            }

            // ---- body ----
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (!hasAccess) {
                    PermissionGate(
                        modifier = Modifier.fillMaxSize(),
                        needsRuntimePermission = LocalBookScanner.needsRuntimePermission(),
                        onGrant = { requestStorageAccess() },
                        onSystemPicker = { systemPicker.launch(arrayOf("*/*")) }
                    )
                } else if (tab == ImportTab.SMART) {
                    Column(Modifier.fillMaxSize()) {
                        ImportListHeader(
                            status = when {
                                scanning && scanResult.books.isEmpty() -> "正在扫描本机存储…"
                                scanError != null && scanResult.books.isEmpty() -> "扫描失败"
                                query.isNotBlank() -> "找到 ${sortedSmart.size} 本（共 ${scanResult.books.size} 本）"
                                scanResult.truncated -> "找到 ${scanResult.books.size} 本（结果较多，已截断）"
                                else -> "找到 ${scanResult.books.size} 本可导入图书"
                            },
                            allSelected = allSmartSelected,
                            canSelectAll = selectableSmart.isNotEmpty(),
                            onSelectAll = {
                                val paths = selectableSmart.map { it.path }.toSet()
                                smartSelected = if (allSmartSelected) smartSelected - paths else smartSelected + paths
                            },
                            refreshing = scanning,
                            onRefresh = { scanVersion++ }
                        )
                        when {
                            scanning && scanResult.books.isEmpty() -> {
                                ScanningState(Modifier.fillMaxSize(), "扫描中，请稍候…")
                            }
                            scanError != null && scanResult.books.isEmpty() -> {
                                ImportErrorState(
                                    modifier = Modifier.fillMaxSize(),
                                    message = scanError ?: "扫描失败",
                                    onRetry = { scanVersion++ },
                                    onSystemPicker = { systemPicker.launch(arrayOf("*/*")) }
                                )
                            }
                            sortedSmart.isEmpty() -> {
                                EmptyState(
                                    icon = {
                                        Icon(Icons.Outlined.FolderOpen, null, tint = C.Brand, modifier = Modifier.size(32.dp))
                                    },
                                    title = if (query.isBlank()) "没有找到可导入的书" else "没有匹配的书籍",
                                    subtitle = if (query.isBlank()) {
                                        "把 TXT / EPUB 放进手机存储后点刷新，或改用系统文件选择器"
                                    } else {
                                        "换个关键词试试"
                                    },
                                    action = {
                                        if (query.isNotBlank()) {
                                            PillButton("清除搜索", primary = true) { query = "" }
                                        } else {
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                PillButton("刷新", primary = true) { scanVersion++ }
                                                PillButton("系统文件选择", primary = false) {
                                                    systemPicker.launch(arrayOf("*/*"))
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                            else -> {
                                LazyColumn(
                                    Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp)
                                ) {
                                    if (scanning) {
                                        item {
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                                                color = C.Brand
                                            )
                                        }
                                    }
                                    items(sortedSmart, key = { it.path }) { candidate ->
                                        val inLibrary = candidate.path in inLibraryPaths
                                        BookCandidateRow(
                                            candidate = candidate,
                                            checked = candidate.path in smartSelected,
                                            inLibrary = inLibrary,
                                            showLocation = true,
                                            onToggle = { toggleSmart(candidate) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        if (roots.size > 1) {
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 20.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                roots.forEachIndexed { index, root ->
                                    val selected = index == rootIndex
                                    Box(
                                        Modifier.clip(RoundedCornerShape(50))
                                            .background(if (selected) C.BrandSoft else C.Soft)
                                            .clickable {
                                                rootIndex = index
                                                currentDir = root.dir
                                                query = ""
                                                showSearch = false
                                            }.padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            root.label,
                                            fontSize = 11.5.sp,
                                            color = if (selected) C.Brand else C.Ink2,
                                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 10.dp, end = 18.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val canGoUp = activeRoot != null && currentDir != null &&
                                currentDir?.absolutePath != activeRoot.dir.absolutePath
                            Row(
                                Modifier.clip(RoundedCornerShape(50))
                                    .clickable(enabled = canGoUp) { goUpDirectory() }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.ArrowUpward,
                                    null,
                                    tint = if (canGoUp) C.Brand else C.Ink3.copy(alpha = 0.45f),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    "上一级",
                                    fontSize = 12.sp,
                                    color = if (canGoUp) C.Brand else C.Ink3.copy(alpha = 0.65f)
                                )
                            }
                            Text(
                                text = if (activeRoot != null && currentDir != null) {
                                    LocalBookScanner.relativeLabel(activeRoot, currentDir!!)
                                } else {
                                    "手机存储"
                                },
                                fontSize = 12.sp,
                                color = C.Ink2,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        ImportListHeader(
                            status = when {
                                dirLoading && dirEntries.isEmpty() -> "正在读取目录…"
                                dirError != null -> "目录读取失败"
                                query.isNotBlank() -> "当前目录找到 ${sortedDir.count { !it.isDirectory }} 本书"
                                else -> "当前目录 ${sortedDir.count { !it.isDirectory }} 本书"
                            },
                            allSelected = allDirSelected,
                            canSelectAll = selectableDir.isNotEmpty(),
                            onSelectAll = {
                                val pathKeys = selectableDir.map { it.path }.toSet()
                                dirSelected = if (allDirSelected) {
                                    dirSelected.filterKeys { it !in pathKeys }
                                } else {
                                    dirSelected + selectableDir.associateBy { it.path }
                                }
                            },
                            refreshing = dirLoading,
                            onRefresh = { dirVersion++ }
                        )
                        when {
                            currentDir == null || activeRoot == null -> {
                                ScanningState(Modifier.fillMaxSize(), "正在准备手机目录…")
                            }
                            dirLoading && dirEntries.isEmpty() -> {
                                ScanningState(Modifier.fillMaxSize(), "读取目录中…")
                            }
                            dirError != null -> {
                                ImportErrorState(
                                    modifier = Modifier.fillMaxSize(),
                                    message = dirError ?: "目录不可读取",
                                    onRetry = { dirVersion++ },
                                    onSystemPicker = { systemPicker.launch(arrayOf("*/*")) }
                                )
                            }
                            sortedDir.isEmpty() -> {
                                EmptyState(
                                    icon = {
                                        Icon(Icons.Outlined.FolderOpen, null, tint = C.Brand, modifier = Modifier.size(32.dp))
                                    },
                                    title = if (query.isBlank()) "这个目录里没有书" else "没有匹配的书籍",
                                    subtitle = if (query.isBlank()) {
                                        "进入子目录看看，或切换到「智能导入」自动扫描"
                                    } else {
                                        "换个关键词试试"
                                    },
                                    action = {
                                        if (query.isNotBlank()) {
                                            PillButton("清除搜索", primary = true) { query = "" }
                                        } else {
                                            PillButton("智能导入", primary = true) {
                                                tab = ImportTab.SMART
                                                query = ""
                                            }
                                        }
                                    }
                                )
                            }
                            else -> {
                                LazyColumn(
                                    Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp)
                                ) {
                                    if (dirLoading) {
                                        item {
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                                                color = C.Brand
                                            )
                                        }
                                    }
                                    items(sortedDir, key = { it.file.absolutePath }) { entry ->
                                        if (entry.isDirectory) {
                                            DirectoryFolderRow(
                                                entry = entry,
                                                onOpen = { switchDirectory(entry.file) }
                                            )
                                        } else {
                                            val candidate = entry.candidate
                                            if (candidate != null) {
                                                BookCandidateRow(
                                                    candidate = candidate,
                                                    checked = candidate.path in dirSelected,
                                                    inLibrary = candidate.path in inLibraryPaths,
                                                    showLocation = false,
                                                    onToggle = { toggleDir(candidate) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---- bottom action bar ----
            if (hasAccess && selectedCount > 0) {
                ImportBottomBar(
                    selectedCount = selectedCount,
                    onClear = {
                        if (tab == ImportTab.SMART) smartSelected = emptySet() else dirSelected = emptyMap()
                    },
                    onImport = { requestImportSelected() }
                )
            }
        }

        if (importing) {
            Dialog(onDismissRequest = {}) {
                Surface(shape = RoundedCornerShape(16.dp), color = C.Card) {
                    Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), color = C.Brand, strokeWidth = 2.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(importText, fontSize = 13.5.sp, color = C.Ink)
                    }
                }
            }
        }
    }

    pendingGroupImport?.let { items ->
        AlertDialog(
            onDismissRequest = { pendingGroupImport = null },
            containerColor = C.Card,
            title = { Text("加入书架", color = C.Ink) },
            text = {
                Text(
                    "已选择 ${items.size} 本图书。是否同时按所在目录创建书架分组？",
                    color = C.Ink2,
                    fontSize = 14.sp,
                    lineHeight = 21.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { beginImport(items, groupByFolder = true) }) {
                    Text("同时分组", color = C.Brand, fontWeight = FontWeight.Medium)
                }
            },
            dismissButton = {
                TextButton(onClick = { beginImport(items, groupByFolder = false) }) {
                    Text("仅导入", color = C.Ink2)
                }
            }
        )
    }
}

@Composable
private fun PermissionGate(
    modifier: Modifier = Modifier,
    needsRuntimePermission: Boolean,
    onGrant: () -> Unit,
    onSystemPicker: () -> Unit
) {
    Column(
        modifier.padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(C.BrandSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.FolderOpen, null, tint = C.Brand, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text("需要读取本机文件", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
        Spacer(Modifier.height(8.dp))
        Text(
            "用于扫描手机里的 TXT / EPUB 并加入书架。书籍只复制到本机私有目录，青阅不联网，不会上传文件。",
            fontSize = 13.sp,
            color = C.Ink2,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))
        PillButton(
            text = if (needsRuntimePermission) "允许读取文件" else "前往授予文件访问权限",
            primary = true,
            onClick = onGrant
        )
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onSystemPicker) {
            Text("改用系统文件选择器", color = C.Brand, fontSize = 13.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (needsRuntimePermission) {
                "仅申请读取本机文件权限，用于导入书籍。"
            } else {
                "Android 11 及以上需在系统设置中允许「所有文件访问」，青阅仅用它来扫描本机书籍。"
            },
            fontSize = 11.sp,
            color = C.Ink3,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ImportListHeader(
    status: String,
    allSelected: Boolean,
    canSelectAll: Boolean,
    onSelectAll: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            status,
            fontSize = 12.sp,
            color = C.Ink2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (canSelectAll) {
            Text(
                if (allSelected) "取消全选" else "全选",
                fontSize = 12.sp,
                color = C.Brand,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onSelectAll)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        IconButton(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Outlined.Refresh,
                "刷新",
                tint = if (refreshing) C.Ink3 else C.Ink2,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ScanningState(modifier: Modifier = Modifier, text: String) {
    Column(
        modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(Modifier.size(26.dp), color = C.Brand, strokeWidth = 2.5.dp)
        Spacer(Modifier.height(12.dp))
        Text(text, fontSize = 13.sp, color = C.Ink2)
    }
}

@Composable
private fun ImportErrorState(
    modifier: Modifier = Modifier,
    message: String,
    onRetry: () -> Unit,
    onSystemPicker: () -> Unit
) {
    Column(
        modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("无法读取本机书籍", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
        Spacer(Modifier.height(8.dp))
        Text(message, fontSize = 12.5.sp, color = C.Ink2, textAlign = TextAlign.Center, lineHeight = 19.sp)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("重试", primary = true, onClick = onRetry)
            PillButton("系统文件选择", primary = false, onClick = onSystemPicker)
        }
    }
}

@Composable
private fun BookCandidateRow(
    candidate: LocalBookCandidate,
    checked: Boolean,
    inLibrary: Boolean,
    showLocation: Boolean,
    onToggle: () -> Unit
) {
    val selectable = !inLibrary
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = selectable, onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = if (selectable) ({ onToggle() }) else null,
            enabled = selectable,
            modifier = Modifier.size(38.dp),
            colors = CheckboxDefaults.colors(
                checkedColor = C.Brand,
                uncheckedColor = C.Ink3,
                checkmarkColor = Color.White,
                disabledCheckedColor = C.Brand.copy(alpha = 0.35f),
                disabledUncheckedColor = C.Line
            )
        )
        Spacer(Modifier.width(5.dp))
        FormatBadge(candidate.format)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                candidate.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (inLibrary) C.Ink2 else C.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            val date = formatLocalDate(candidate.modifiedAt)
            Text(
                buildString {
                    append(candidate.format)
                    append(" · ")
                    append(formatSize(candidate.sizeBytes))
                    if (date.isNotEmpty()) {
                        append(" · ")
                        append(date)
                    }
                },
                fontSize = 11.sp,
                color = C.Ink3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showLocation && candidate.location.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    candidate.location,
                    fontSize = 10.5.sp,
                    color = C.Ink3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (inLibrary) {
            Spacer(Modifier.width(8.dp))
            LabelPill("已在书架", bg = C.Soft, fg = C.Ink3)
        }
    }
}

@Composable
private fun DirectoryFolderRow(entry: LocalDirEntry, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).background(C.BrandSoft),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Folder, null, tint = C.Brand, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.file.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = C.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.bookCount > 0) {
                Spacer(Modifier.height(2.dp))
                Text("${entry.bookCount} 本可导入", fontSize = 11.sp, color = C.Ink3)
            }
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = C.Ink3, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun FormatBadge(format: String) {
    val isEpub = format.equals("EPUB", ignoreCase = true)
    val bg = if (isEpub) Color(0xFFE3F0E8) else Color(0xFFFFEEDD)
    val fg = if (isEpub) Color(0xFF2E6B4F) else Color(0xFFA76328)
    Box(
        Modifier.width(38.dp).height(25.dp).clip(RoundedCornerShape(6.dp)).background(bg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            format,
            color = fg,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun ImportBottomBar(
    selectedCount: Int,
    onClear: () -> Unit,
    onImport: () -> Unit
) {
    Surface(color = C.Card, shadowElevation = 10.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("已选 $selectedCount 本", fontSize = 13.sp, color = C.Ink2)
            Spacer(Modifier.width(4.dp))
            TextButton(onClick = onClear) {
                Text("清空", color = C.Ink2, fontSize = 12.5.sp)
            }
            Spacer(Modifier.weight(1f))
            PillButton("加入书架 ($selectedCount)", primary = true, onClick = onImport)
        }
    }
}

@Composable
private fun PillButton(text: String, primary: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.clip(shape)
            .then(if (primary) Modifier.background(C.Brand) else Modifier.border(1.dp, C.Line, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Text(
            text,
            color = if (primary) Color.White else C.Ink2,
            fontSize = 13.sp,
            fontWeight = if (primary) FontWeight.Medium else FontWeight.Normal
        )
    }
}

private fun candidateComparator(sort: ImportSort, collator: Collator): Comparator<LocalBookCandidate> {
    return Comparator { a, b ->
        when (sort) {
            ImportSort.TIME -> {
                val byTime = b.modifiedAt.compareTo(a.modifiedAt)
                if (byTime != 0) byTime else collator.compare(a.title, b.title)
            }
            ImportSort.NAME -> collator.compare(a.title, b.title)
            ImportSort.SIZE -> {
                val bySize = b.sizeBytes.compareTo(a.sizeBytes)
                if (bySize != 0) bySize else collator.compare(a.title, b.title)
            }
        }
    }
}

private fun importSummary(ok: Int, failures: List<String>): String {
    return buildString {
        if (ok > 0) append("已添加 $ok 本图书")
        if (failures.isNotEmpty()) {
            if (ok > 0) append("；")
            append(failures.first())
            if (failures.size > 1) append(" 等 ${failures.size} 个问题")
        }
        if (isEmpty()) append("没有导入书籍")
    }
}

private fun formatLocalDate(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return runCatching {
        val date = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        val today = LocalDate.now()
        when {
            date == today -> "今天"
            date == today.minusDays(1) -> "昨天"
            date.year == today.year -> "${date.monthValue}月${date.dayOfMonth}日"
            else -> "${date.year}/${date.monthValue}/${date.dayOfMonth}"
        }
    }.getOrDefault("")
}
