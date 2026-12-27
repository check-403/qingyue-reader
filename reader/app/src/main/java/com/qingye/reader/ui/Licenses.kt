package com.qingye.reader.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 从 assets/licenses 读取许可文本；读不到时返回可见的提示而不是崩溃 */
private fun readLicense(context: Context, name: String): String = runCatching {
    context.assets.open("licenses/$name").bufferedReader().use { it.readText() }
}.getOrElse { "无法读取 $name：${it.message}" }

/**
 * 许可证原文是按 80 列硬换行的，手机屏宽度不够，直接显示会二次折行、错落得很碎。
 * 这里按空行分段、段内合并换行，只改排版不改文字。
 */
private fun reflow(text: String): String = text
    .split(Regex("\n[ \t]*\n"))
    .joinToString("\n\n") { block ->
        block.lines().joinToString(" ") { it.trim() }.replace(Regex("[ \t]+"), " ").trim()
    }
    .trim()

/**
 * 第三方组件与许可证。
 *
 * Apache-2.0 第 4 条要求分发时附带许可证副本，所以全文随 APK 打包（assets/licenses/），
 * 而不是给一个链接 —— 本应用不申请网络权限，链接在这里等于没有。
 */
@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var full by remember { mutableStateOf<Pair<String, String>?>(null) }

    val shown = full
    if (shown == null) {
        val notices by produceState(initialValue = "正在加载…", key1 = context) {
            value = withContext(Dispatchers.IO) { readLicense(context, "THIRD_PARTY_NOTICES.txt") }
        }
        Dialog(onDismissRequest = onDismiss) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = C.Card,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
                    Text("开源许可", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            notices,
                            fontSize = 11.5.sp,
                            color = C.Ink2,
                            lineHeight = 18.sp
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({
                            full = "Apache License 2.0" to "Apache-2.0.txt"
                        }) { Text("Apache-2.0 全文", fontSize = 11.sp, color = C.Brand) }
                        TextButton({
                            full = "MIT License" to "MIT.txt"
                        }) { Text("MIT 全文", fontSize = 11.sp, color = C.Brand) }
                        Spacer(Modifier.weight(1f))
                        TextButton(onDismiss) { Text("关闭", fontSize = 13.sp, color = C.Brand) }
                    }
                }
            }
        }
    } else {
        val bodyText by produceState(initialValue = "正在加载…", key1 = shown.second) {
            value = withContext(Dispatchers.IO) { reflow(readLicense(context, shown.second)) }
        }
        Dialog(onDismissRequest = { full = null }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = C.Card,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
                    Text(shown.first, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = C.Ink)
                    Spacer(Modifier.height(10.dp))
                    Column(
                        Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            bodyText,
                            fontSize = 11.sp,
                            lineHeight = 17.sp,
                            color = C.Ink2
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton({ full = null }) { Text("返回", fontSize = 13.sp, color = C.Brand) }
                    }
                }
            }
        }
    }
}
