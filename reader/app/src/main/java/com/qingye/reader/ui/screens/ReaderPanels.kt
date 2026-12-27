package com.qingye.reader.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingye.reader.data.ReaderSettings
import com.qingye.reader.data.ReaderTheme
import com.qingye.reader.data.SettingsLogic
import com.qingye.reader.data.Themes
import com.qingye.reader.ui.C
import kotlin.math.roundToInt

enum class ReaderPanel { NONE, BRIGHTNESS, SETTINGS, FONT, SPACING, PAGE_TURN, AUTO, TTS, MORE_BG }

private fun panelBg(theme: ReaderTheme) = Color(theme.text).copy(alpha = 0.065f)
private fun panelInk(theme: ReaderTheme, alpha: Float = 0.82f) = Color(theme.text).copy(alpha = alpha)

@Composable
fun BrightnessPanel(
    theme: ReaderTheme,
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit
) {
    val value = if (settings.systemBrightness) {
        settings.brightness.takeIf { it >= 0f }?.coerceIn(0.03f, 1f) ?: 0.5f
    } else {
        settings.brightness.coerceIn(0.03f, 1f)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("☀", fontSize = 12.sp, color = panelInk(theme, 0.45f))
            Slider(
                value = value,
                onValueChange = {
                    onChange(settings.copy(brightness = it.coerceIn(0.03f, 1f), systemBrightness = false))
                },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color(theme.accent),
                    activeTrackColor = Color(theme.accent),
                    inactiveTrackColor = Color(theme.text).copy(alpha = 0.12f)
                )
            )
            Text("☀", fontSize = 17.sp, color = panelInk(theme, 0.65f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("系统亮度", fontSize = 12.sp, color = panelInk(theme))
            Spacer(Modifier.width(8.dp))
            ThemeSwitch(theme, settings.systemBrightness) {
                onChange(SettingsLogic.toggleSystemBrightness(settings, it))
            }
            Spacer(Modifier.weight(1f))
            Text("护眼模式", fontSize = 12.sp, color = panelInk(theme))
            Spacer(Modifier.width(8.dp))
            ThemeSwitch(theme, settings.eyeProtection) {
                onChange(settings.copy(eyeProtection = it))
            }
        }
    }
}

@Composable
fun ThemeSwitch(theme: ReaderTheme, checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier.height(26.dp),
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = Color(theme.accent),
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = Color(theme.text).copy(alpha = 0.18f)
        )
    )
}

@Composable
fun ReaderSettingsPanel(
    theme: ReaderTheme,
    settings: ReaderSettings,
    onFontMinus: () -> Unit,
    onFontPlus: () -> Unit,
    onFontFamily: () -> Unit,
    onLineSpacing: (Float) -> Unit,
    onSpacingMore: () -> Unit,
    onTheme: (String) -> Unit,
    onMoreBg: () -> Unit,
    onAuto: () -> Unit,
    onPageTurn: () -> Unit,
    onMore: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(theme, "A-", Modifier.width(58.dp)) { onFontMinus() }
            Text(
                "${settings.fontSize.roundToInt()}",
                modifier = Modifier.width(34.dp),
                fontSize = 11.sp,
                color = panelInk(theme, 0.5f),
                fontWeight = FontWeight.Medium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Pill(theme, "A+", Modifier.width(58.dp)) { onFontPlus() }
            Spacer(Modifier.width(10.dp))
            Pill(theme, if (settings.fontFamily == "serif") "系统宋体" else "系统黑体", Modifier.weight(1f)) { onFontFamily() }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val presets = listOf(1.25f, 1.5f, 1.75f, 2.0f)
            presets.forEach { p ->
                LineSpacingButton(theme, p, kotlin.math.abs(settings.lineSpacing - p) < 0.05f) { onLineSpacing(p) }
                Spacer(Modifier.width(7.dp))
            }
            Spacer(Modifier.weight(1f))
            Pill(theme, "更多间距", Modifier.width(78.dp)) { onSpacingMore() }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val swatches = listOf("paper", "wheat", "pink", "green", "night")
            swatches.forEach { id ->
                val t = Themes.byId(id)
                ThemeDot(t, settings.themeId == id) { onTheme(id) }
                Spacer(Modifier.width(12.dp))
            }
            Spacer(Modifier.weight(1f))
            Pill(theme, "更多背景", Modifier.width(78.dp)) { onMoreBg() }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            QuickLink(theme, "自动阅读", Modifier.weight(1f), onAuto)
            QuickLink(theme, pageTurnLabel(settings.pageTurn), Modifier.weight(1f), onPageTurn)
            QuickLink(theme, "更多设置", Modifier.weight(1f), onMore)
        }
    }
}

@Composable
private fun Pill(theme: ReaderTheme, text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(32.dp).clip(RoundedCornerShape(50)).background(panelBg(theme)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 11.sp, color = panelInk(theme), fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun LineSpacingButton(theme: ReaderTheme, spacing: Float, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp, 32.dp).clip(RoundedCornerShape(50))
            .background(if (selected) Color(theme.text).copy(alpha = 0.13f) else panelBg(theme))
            .border(if (selected) 1.dp else 0.dp, Color(theme.accent).copy(alpha = 0.55f), RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(22.dp, 15.dp)) {
            val gap = when {
                spacing < 1.35f -> size.height / 5f
                spacing < 1.6f -> size.height / 4.2f
                spacing < 1.85f -> size.height / 3.4f
                else -> size.height / 2.6f
            }
            val count = if (spacing < 1.6f) 4 else 3
            val startY = size.height / 2f - gap * (count - 1) / 2f
            repeat(count) { i ->
                drawLine(
                    Color(theme.text).copy(alpha = 0.65f),
                    Offset(0f, startY + i * gap),
                    Offset(size.width, startY + i * gap),
                    strokeWidth = 1.4.dp.toPx()
                )
            }
        }
    }
}

@Composable
private fun ThemeDot(theme: ReaderTheme, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(27.dp).clip(CircleShape).background(Color(theme.bg))
            .border(if (selected) 2.dp else 1.dp, if (selected) Color(theme.accent) else Color(theme.text).copy(alpha = 0.15f), CircleShape)
            .clickable(onClick = onClick)
    )
}

@Composable
private fun QuickLink(theme: ReaderTheme, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 11.sp, color = panelInk(theme, 0.62f))
        Text(" ›", fontSize = 13.sp, color = panelInk(theme, 0.4f))
    }
}

@Composable
fun FontPanel(theme: ReaderTheme, settings: ReaderSettings, onChange: (ReaderSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
        Text("字体", fontSize = 12.sp, color = panelInk(theme, 0.5f))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FontCard(theme, "系统黑体", "永", "清晰耐读", settings.fontFamily == "sans", Modifier.weight(1f)) {
                onChange(settings.copy(fontFamily = "sans"))
            }
            FontCard(theme, "系统宋体", "永", "书卷气", settings.fontFamily == "serif", Modifier.weight(1f)) {
                onChange(settings.copy(fontFamily = "serif"))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("使用系统内置字体，不额外下载。", fontSize = 10.sp, color = panelInk(theme, 0.38f))
    }
}

@Composable
private fun FontCard(theme: ReaderTheme, name: String, sample: String, desc: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(theme.text).copy(alpha = 0.10f) else panelBg(theme))
            .border(if (selected) 1.dp else 0.dp, Color(theme.accent).copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(sample, fontSize = 30.sp, color = panelInk(theme, 0.9f), fontFamily = if (name.contains("宋")) androidx.compose.ui.text.font.FontFamily.Serif else androidx.compose.ui.text.font.FontFamily.SansSerif)
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = 11.sp, color = panelInk(theme, 0.8f), fontWeight = FontWeight.Medium)
        Text(desc, fontSize = 9.sp, color = panelInk(theme, 0.4f))
    }
}

@Composable
fun SpacingPanel(theme: ReaderTheme, settings: ReaderSettings, onChange: (ReaderSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("行距", fontSize = 12.sp, color = panelInk(theme, 0.7f))
            Spacer(Modifier.weight(1f))
            Text(String.format("%.1f 倍", settings.lineSpacing), fontSize = 10.sp, color = panelInk(theme, 0.45f))
        }
        Slider(
            value = settings.lineSpacing,
            onValueChange = { onChange(settings.copy(lineSpacing = (it * 10).roundToInt() / 10f)) },
            valueRange = 1.2f..2.4f,
            colors = SliderDefaults.colors(thumbColor = Color(theme.accent), activeTrackColor = Color(theme.accent), inactiveTrackColor = Color(theme.text).copy(alpha = 0.12f))
        )
    }
}

fun pageTurnLabel(mode: String): String = when (mode) {
    "simulate" -> "仿真翻页"
    "cover" -> "覆盖翻页"
    "slide" -> "滑动翻页"
    "none" -> "无动画"
    else -> "仿真翻页"
}

@Composable
fun PageTurnPanel(theme: ReaderTheme, settings: ReaderSettings, onChange: (ReaderSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("阅读方向", fontSize = 12.sp, color = panelInk(theme, 0.7f))
            Spacer(Modifier.weight(1f))
            SmallChip(theme, "左右翻页", settings.direction == "horizontal") { onChange(settings.copy(direction = "horizontal")) }
            Spacer(Modifier.width(7.dp))
            SmallChip(theme, "上下滑动", settings.direction == "vertical") { onChange(settings.copy(direction = "vertical")) }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PageTurnCard(theme, "仿真", settings.pageTurn == "simulate", Modifier.weight(1f), { onChange(settings.copy(pageTurn = "simulate")) }) {
                val p = Path()
                p.moveTo(size.width * 0.25f, size.height * 0.1f)
                p.lineTo(size.width * 0.75f, size.height * 0.1f)
                p.quadraticBezierTo(size.width * 0.55f, size.height * 0.5f, size.width * 0.8f, size.height * 0.9f)
                p.lineTo(size.width * 0.25f, size.height * 0.9f)
                p.close()
                drawPath(p, Color(theme.text).copy(alpha = 0.55f), style = Stroke(1.4.dp.toPx()))
            }
            PageTurnCard(theme, "覆盖", settings.pageTurn == "cover", Modifier.weight(1f), { onChange(settings.copy(pageTurn = "cover")) }) {
                drawRect(Color(theme.text).copy(alpha = 0.45f), topLeft = Offset(size.width * 0.18f, size.height * 0.15f), size = Size(size.width * 0.5f, size.height * 0.7f), style = Stroke(1.3.dp.toPx()))
                drawRect(Color(theme.text).copy(alpha = 0.8f), topLeft = Offset(size.width * 0.35f, size.height * 0.25f), size = Size(size.width * 0.5f, size.height * 0.7f), style = Stroke(1.3.dp.toPx()))
            }
            PageTurnCard(theme, "滑动", settings.pageTurn == "slide", Modifier.weight(1f), { onChange(settings.copy(pageTurn = "slide")) }) {
                drawLine(Color(theme.text).copy(alpha = 0.5f), Offset(size.width * 0.2f, size.height * 0.5f), Offset(size.width * 0.8f, size.height * 0.5f), 1.4.dp.toPx())
                drawLine(Color(theme.text).copy(alpha = 0.8f), Offset(size.width * 0.55f, size.height * 0.3f), Offset(size.width * 0.82f, size.height * 0.5f), 1.4.dp.toPx())
                drawLine(Color(theme.text).copy(alpha = 0.8f), Offset(size.width * 0.55f, size.height * 0.7f), Offset(size.width * 0.82f, size.height * 0.5f), 1.4.dp.toPx())
            }
            PageTurnCard(theme, "无", settings.pageTurn == "none", Modifier.weight(1f), { onChange(settings.copy(pageTurn = "none")) }) {
                drawRect(Color(theme.text).copy(alpha = 0.5f), topLeft = Offset(size.width * 0.22f, size.height * 0.22f), size = Size(size.width * 0.56f, size.height * 0.56f), style = Stroke(1.3.dp.toPx()))
                drawLine(Color(theme.text).copy(alpha = 0.8f), Offset(size.width * 0.25f, size.height * 0.75f), Offset(size.width * 0.75f, size.height * 0.25f), 1.4.dp.toPx())
            }
        }
        if (settings.direction == "vertical") {
            Spacer(Modifier.height(8.dp))
            Text("上下滑动为连续滚动，翻页效果不生效。", fontSize = 10.sp, color = panelInk(theme, 0.4f))
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("进度显示", fontSize = 12.sp, color = panelInk(theme, 0.7f))
            Spacer(Modifier.weight(1f))
            SmallChip(theme, "全书", settings.progressMode == "book") { onChange(settings.copy(progressMode = "book")) }
            Spacer(Modifier.width(7.dp))
            SmallChip(theme, "本章", settings.progressMode == "chapter") { onChange(settings.copy(progressMode = "chapter")) }
        }
    }
}

@Composable
private fun PageTurnCard(theme: ReaderTheme, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, draw: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(theme.text).copy(alpha = 0.10f) else panelBg(theme))
            .border(if (selected) 1.dp else 0.dp, Color(theme.accent).copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(Modifier.size(34.dp, 28.dp)) { draw() }
        Spacer(Modifier.height(5.dp))
        Text(label, fontSize = 10.sp, color = panelInk(theme, 0.75f))
    }
}

@Composable
fun SmallChip(theme: ReaderTheme, text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Color(theme.text).copy(alpha = 0.13f) else panelBg(theme))
            .border(if (selected) 1.dp else 0.dp, Color(theme.accent).copy(alpha = 0.5f), RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(text, fontSize = 10.5.sp, color = panelInk(theme, if (selected) 0.9f else 0.6f))
    }
}

@Composable
fun AutoPanel(
    theme: ReaderTheme,
    settings: ReaderSettings,
    autoReading: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onChange: (ReaderSettings) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("自动阅读", fontSize = 13.sp, color = panelInk(theme, 0.8f), fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            ThemeSwitch(theme, autoReading) { if (it) onStart() else onStop() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("翻页间隔", fontSize = 11.sp, color = panelInk(theme, 0.55f))
            Slider(
                value = settings.autoSpeed.toFloat(),
                onValueChange = { onChange(settings.copy(autoSpeed = it.roundToInt())) },
                valueRange = 5f..60f,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                colors = SliderDefaults.colors(thumbColor = Color(theme.accent), activeTrackColor = Color(theme.accent), inactiveTrackColor = Color(theme.text).copy(alpha = 0.12f))
            )
            Text("${settings.autoSpeed} 秒", fontSize = 10.sp, color = panelInk(theme, 0.5f))
        }
        Text(
            if (autoReading) "正在自动阅读，轻点屏幕可退出。" else "适合慢慢读，自动翻页时会隐藏菜单。",
            fontSize = 10.sp,
            color = panelInk(theme, 0.4f)
        )
    }
}

@Composable
fun TtsPanel(
    theme: ReaderTheme,
    chapterTitle: String,
    playing: Boolean,
    ready: Boolean,
    error: String?,
    speed: Float,
    engine: String,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onChangeEngine: (String) -> Unit,
    /** 朗读中收成一行：面板会盖住正在读的正文，三行设置只在暂停时可调 */
    compact: Boolean = false,
    /** 定时关闭分钟数，0 表示关闭 */
    sleepMinutes: Int = 0,
    onSetSleep: (Int) -> Unit = {}
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Color(theme.accent).copy(alpha = 0.16f)).clickable { onPlayPause() },
                contentAlignment = Alignment.Center
            ) {
                Text(if (playing) "❚❚" else "▶", fontSize = 14.sp, color = Color(theme.accent))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (playing) "朗读中" else "朗读", fontSize = 12.sp, color = panelInk(theme, 0.85f), fontWeight = FontWeight.Medium)
                Text(chapterTitle, fontSize = 10.sp, color = panelInk(theme, 0.45f), maxLines = 1)
            }
            Text(
                sleepLabel(sleepMinutes),
                fontSize = 11.sp,
                color = panelInk(theme, if (sleepMinutes > 0) 0.8f else 0.5f),
                modifier = Modifier.clickable { onSetSleep(nextSleep(sleepMinutes)) }
            )
            Spacer(Modifier.width(16.dp))
            Text("停止", fontSize = 11.sp, color = panelInk(theme, 0.6f), modifier = Modifier.clickable { onStop() })
        }
        if (compact) return@Column
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("定时", fontSize = 10.sp, color = panelInk(theme, 0.45f))
            Spacer(Modifier.width(8.dp))
            listOf(0, 15, 30, 60).forEach { m ->
                SmallChip(theme, if (m == 0) "关闭" else "${m}分", sleepMinutes == m) { onSetSleep(m) }
                Spacer(Modifier.width(6.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("语速", fontSize = 10.sp, color = panelInk(theme, 0.45f))
            Spacer(Modifier.width(8.dp))
            listOf(0.8f, 1.0f, 1.2f, 1.5f).forEach { s ->
                SmallChip(theme, "${s}x", kotlin.math.abs(speed - s) < 0.01f) { onChangeSpeed(s) }
                Spacer(Modifier.width(6.dp))
            }
            if (!ready) {
                Spacer(Modifier.width(4.dp))
                Text(if (error != null) error else "正在准备语音…", fontSize = 9.sp, color = panelInk(theme, 0.45f), maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("引擎", fontSize = 10.sp, color = panelInk(theme, 0.45f))
            Spacer(Modifier.width(8.dp))
            listOf("builtin" to "内置（离线）", "system" to "系统语音").forEach { (id, label) ->
                SmallChip(theme, label, engine == id) { onChangeEngine(id) }
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}

@Composable
fun MoreBgPanel(
    theme: ReaderTheme,
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit,
    onClose: () -> Unit,
    onRestore: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("⌄", fontSize = 20.sp, color = panelInk(theme, 0.55f), modifier = Modifier.clickable { onClose() })
            Spacer(Modifier.width(10.dp))
            Text("更多背景", fontSize = 13.sp, color = panelInk(theme, 0.8f), fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("还原上次设置", fontSize = 10.sp, color = Color(theme.accent).copy(alpha = 0.75f), modifier = Modifier.clickable { onRestore() })
        }
        Spacer(Modifier.height(10.dp))
        Text("字体颜色", fontSize = 10.sp, color = panelInk(theme, 0.4f))
        Spacer(Modifier.height(7.dp))
        ColorGrid(
            colors = Themes.fontColors,
            selected = settings.customText ?: theme.text,
            theme = theme,
            onPick = { c ->
                onChange(SettingsLogic.applyCustomTheme(settings, settings.customBg ?: theme.bg, c))
            }
        )
        Spacer(Modifier.height(10.dp))
        Text("背景颜色", fontSize = 10.sp, color = panelInk(theme, 0.4f))
        Spacer(Modifier.height(7.dp))
        ColorGrid(
            colors = Themes.bgColors,
            selected = settings.customBg ?: theme.bg,
            theme = theme,
            onPick = { c ->
                val text = settings.customText ?: theme.text
                val fixedText = if (Themes.isColorDark(c) && Themes.isColorDark(text)) 0xFFD8D8D8.toInt()
                else if (!Themes.isColorDark(c) && !Themes.isColorDark(text)) 0xFF2A2A2A.toInt()
                else text
                onChange(SettingsLogic.applyCustomTheme(settings, c, fixedText))
            }
        )
    }
}

@Composable
private fun ColorGrid(colors: List<Int>, selected: Int, theme: ReaderTheme, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.chunked(7).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                row.forEach { c ->
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                            .border(
                                if (selected == c) 2.dp else 1.dp,
                                if (selected == c) Color(theme.accent) else Color(theme.text).copy(alpha = 0.16f),
                                CircleShape
                            )
                            .clickable { onPick(c) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreSettingsSheet(
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
    theme: ReaderTheme = Themes.paper
) {
    val isDark = theme.isDark
    val cardBg = if (isDark) Color(0xFF181818) else C.Card
    val ink = if (isDark) Color(0xFFE0E0E0) else C.Ink
    val accent = if (isDark) Color(0xFF9DBBA8) else C.Brand
    val handle = if (isDark) Color(0xFF3A3A3A) else C.Line
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = cardBg,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(34.dp).height(4.dp).clip(CircleShape).background(handle))
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("更多设置", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink)
                Spacer(Modifier.weight(1f))
                Text("完成", fontSize = 13.sp, color = accent, modifier = Modifier.clickable { onDismiss() })
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                ReaderSettingsContent(
                    settings = settings,
                    onChange = onChange,
                    onReset = { onChange(ReaderSettings()) },
                    dark = isDark
                )
            }
        }
    }
}

/** 定时档位循环：关闭 → 15 → 30 → 60 → 关闭 */
private fun nextSleep(current: Int): Int = when (current) {
    0 -> 15
    15 -> 30
    30 -> 60
    else -> 0
}

private fun sleepLabel(minutes: Int): String = if (minutes <= 0) "定时" else "定时 ${minutes}′"
