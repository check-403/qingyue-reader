package com.qingye.reader.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavController
import com.qingye.reader.BuildConfig
import com.qingye.reader.data.BackupManager
import com.qingye.reader.data.SampleBooks
import com.qingye.reader.data.formatDuration
import com.qingye.reader.ui.C
import com.qingye.reader.ui.Divider
import com.qingye.reader.ui.LicensesDialog
import com.qingye.reader.ui.LocalLibrary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProfileScreen(nav: NavController) {
    val library = LocalLibrary.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = library.data
    val totalSeconds = data.stats.sumOf { it.seconds }
    val finished = data.books.count { it.finished }
    val notes = data.highlights.size
    var busy by remember { mutableStateOf(false) }
    var busyText by remember { mutableStateOf("") }
    var showClear by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            busyText = "正在备份书架…"
            val result = runCatching { BackupManager.export(context, library, uri) }
            busy = false
            message = result.fold({ "已备份 $it 本书" }, { "备份失败：${it.message}" })
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingRestore = uri
    }

    LazyColumn(
        Modifier.fillMaxSize().background(C.Bg),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 24.dp)
    ) {
        item {
            Text("我的", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.Ink)
            Spacer(Modifier.height(4.dp))
            Text("本地阅读 · 数据只存在本机", fontSize = 12.sp, color = C.Ink3)
            Spacer(Modifier.height(18.dp))
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(C.BrandSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Text("青", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = C.Brand)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("本地读者", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "书架 ${data.books.size} 本 · 读完 $finished 本 · 笔记 $notes 条",
                        fontSize = 11.sp,
                        color = C.Ink3
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Surface(color = C.Card, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(vertical = 18.dp)) {
                    StatCell("累计阅读", formatDuration(totalSeconds), Modifier.weight(1f))
                    Box(Modifier.width(1.dp).height(34.dp).background(C.Line).align(Alignment.CenterVertically))
                    StatCell("读完", "$finished 本", Modifier.weight(1f))
                    Box(Modifier.width(1.dp).height(34.dp).background(C.Line).align(Alignment.CenterVertically))
                    StatCell("笔记", "$notes 条", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(22.dp))
        }

        item { SectionTitle("阅读") }
        item {
            Surface(color = C.Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column {
                    ProfileRow(Icons.Outlined.Settings, "阅读设置", "字号、行距、翻页与主题", false) { nav.navigate("settings") }
                    Divider(Modifier.padding(start = 52.dp))
                    ProfileRow(Icons.Outlined.BarChart, "阅读统计", "看看时间都去了哪里", false) { nav.navigate("stats") }
                    Divider(Modifier.padding(start = 52.dp))
                    ProfileRow(Icons.Outlined.FolderOpen, "本机导入", "扫描手机里的 TXT / EPUB", false) { nav.navigate("localImport") }
                    Divider(Modifier.padding(start = 52.dp))
                    ProfileRow(Icons.AutoMirrored.Outlined.MenuBook, "导入示例书", "三本山野与夜读的小书", false) {
                        scope.launch {
                            busy = true
                            busyText = "正在放入示例书…"
                            SampleBooks.seedIfNeeded(context, library, force = true)
                            busy = false
                            Toast.makeText(context, "示例书已放入书架", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        item { SectionTitle("数据") }
        item {
            Surface(color = C.Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column {
                    ProfileRow(Icons.Outlined.Upload, "备份书架", "书籍、进度、笔记与统计打包为 ZIP", false) {
                        val date = SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date())
                        exporter.launch("青阅备份-$date.zip")
                    }
                    Divider(Modifier.padding(start = 52.dp))
                    ProfileRow(Icons.Outlined.Download, "恢复备份", "从 ZIP 恢复，覆盖当前数据", false) {
                        importer.launch(arrayOf("application/zip", "application/octet-stream"))
                    }
                    Divider(Modifier.padding(start = 52.dp))
                    ProfileRow(Icons.Outlined.DeleteOutline, "清空阅读数据", "删除所有书、进度与笔记", true) { showClear = true }
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        item { SectionTitle("关于") }
        item {
            Surface(color = C.Card, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column {
                    ProfileRow(Icons.Outlined.Info, "版本", BuildConfig.VERSION_NAME, false) {}
                    Divider(Modifier.padding(start = 52.dp))
                    ProfileRow(Icons.AutoMirrored.Outlined.MenuBook, "关于青阅", "一个安静的本地阅读器", false) { showAbout = true }
                    Divider(Modifier.padding(start = 52.dp))
                    ProfileRow(Icons.Outlined.Description, "开源许可", "朗读引擎与语音模型的授权条款", false) { showLicenses = true }
                }
            }
            Spacer(Modifier.height(26.dp))
            Text(
                "青阅 · 本地优先\n功能与交互参考掌阅 iReader，代码与视觉均为独立实现",
                fontSize = 10.sp,
                color = C.Ink3.copy(alpha = 0.8f),
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(10.dp))
        }
    }

    if (busy) {
        Dialog(onDismissRequest = {}) {
            Surface(shape = RoundedCornerShape(16.dp), color = C.Card) {
                Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), color = C.Brand, strokeWidth = 2.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(busyText, fontSize = 13.sp, color = C.Ink)
                }
            }
        }
    }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            containerColor = C.Card,
            title = { Text("清空阅读数据", color = C.Ink) },
            text = { Text("所有书籍、阅读进度、书签和笔记都会被删除，且无法恢复。确定继续？", color = C.Ink2) },
            confirmButton = {
                TextButton(onClick = {
                    library.clearAll()
                    showClear = false
                    Toast.makeText(context, "已清空", Toast.LENGTH_SHORT).show()
                }) { Text("清空", color = C.Danger) }
            },
            dismissButton = { TextButton(onClick = { showClear = false }) { Text("取消", color = C.Ink2) } }
        )
    }

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            containerColor = C.Card,
            title = { Text("恢复备份", color = C.Ink) },
            text = { Text("恢复会覆盖当前书架、阅读进度和笔记。确定继续？", color = C.Ink2) },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    scope.launch {
                        busy = true
                        busyText = "正在恢复备份…"
                        val result = runCatching { BackupManager.restore(context, library, uri) }
                        busy = false
                        message = result.fold({ "已恢复 $it 本书" }, { "恢复失败：${it.message}" })
                    }
                }) { Text("恢复", color = C.Brand) }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("取消", color = C.Ink2) } }
        )
    }

    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            containerColor = C.Card,
            title = { Text("提示", color = C.Ink) },
            text = { Text(text, color = C.Ink2) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("知道了", color = C.Brand) } }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            containerColor = C.Card,
            title = { Text("青阅", color = C.Ink) },
            text = {
                Text(
                    "青阅是一个本地优先的阅读器：TXT / EPUB 导入、分页与连续滚动、仿真翻页、目录、书签、划线笔记、全文搜索、朗读和阅读统计。\n\n书籍与笔记只保存在本机，应用不申请网络权限。功能参考掌阅 iReader 的阅读模块，代码、图标与视觉均为独立实现。",
                    color = C.Ink2,
                    lineHeight = 20.sp
                )
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("知道了", color = C.Brand) } }
        )
    }

    if (showLicenses) {
        LicensesDialog { showLicenses = false }
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 10.sp, color = C.Ink3)
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        fontSize = 12.sp,
        color = C.Ink3,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 3.dp, bottom = 8.dp)
    )
}

@Composable
private fun ProfileRow(icon: ImageVector, title: String, subtitle: String, danger: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(26.dp).clip(RoundedCornerShape(7.dp))
                .background(if (danger) C.Danger.copy(alpha = 0.08f) else C.Soft),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = if (danger) C.Danger else C.Ink2, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, color = if (danger) C.Danger else C.Ink)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(subtitle, fontSize = 10.5.sp, color = C.Ink3, maxLines = 1)
            }
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = C.Ink3, modifier = Modifier.size(17.dp))
    }
}
