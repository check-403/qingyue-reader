package com.qingye.reader.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingye.reader.data.ReaderSettings
import com.qingye.reader.data.Themes
import com.qingye.reader.ui.C
import kotlin.math.roundToInt

@Composable
fun ReaderSettingsContent(
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit,
    onReset: () -> Unit,
    dark: Boolean = false
) {
    val ink = if (dark) Color(0xFFDADADA) else C.Ink2
    val inkSub = if (dark) Color(0xFF9A9A9A) else C.Ink3
    val line = if (dark) Color(0xFF2E2E2E) else C.Line
    val soft = if (dark) Color(0xFF232323) else C.Soft
    val accent = if (dark) Color(0xFF9DBBA8) else C.Brand
    val accentSoft = if (dark) Color(0xFF2A3B32) else C.BrandSoft
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 32.dp)) {
        SettingSection("阅读排版", inkSub)
        SettingSlider(
            label = "字号",
            valueText = "${settings.fontSize.roundToInt()}",
            value = settings.fontSize,
            range = 13f..30f,
            ink = ink, inkSub = inkSub, accent = accent, trackOff = line,
            onChange = { onChange(settings.copy(fontSize = it.roundToInt().toFloat())) }
        )
        SettingSlider(
            label = "行距",
            valueText = String.format("%.1f 倍", settings.lineSpacing),
            value = settings.lineSpacing,
            range = 1.2f..2.4f,
            ink = ink, inkSub = inkSub, accent = accent, trackOff = line,
            onChange = { onChange(settings.copy(lineSpacing = (it * 10).roundToInt() / 10f)) }
        )
        SettingSlider(
            label = "段间距",
            valueText = "${settings.paragraphSpacing.roundToInt()}",
            value = settings.paragraphSpacing,
            range = 0f..24f,
            ink = ink, inkSub = inkSub, accent = accent, trackOff = line,
            onChange = { onChange(settings.copy(paragraphSpacing = it.roundToInt().toFloat())) }
        )
        SettingSlider(
            label = "左右间距",
            valueText = "${settings.marginHorizontal.roundToInt()}",
            value = settings.marginHorizontal,
            range = 12f..36f,
            ink = ink, inkSub = inkSub, accent = accent, trackOff = line,
            onChange = { onChange(settings.copy(marginHorizontal = it.roundToInt().toFloat())) }
        )
        SettingSlider(
            label = "上间距",
            valueText = "${settings.marginTop.roundToInt()}",
            value = settings.marginTop,
            range = 0f..40f,
            ink = ink, inkSub = inkSub, accent = accent, trackOff = line,
            onChange = { onChange(settings.copy(marginTop = it.roundToInt().toFloat())) }
        )
        SettingSlider(
            label = "下间距",
            valueText = "${settings.marginBottom.roundToInt()}",
            value = settings.marginBottom,
            range = 0f..40f,
            ink = ink, inkSub = inkSub, accent = accent, trackOff = line,
            onChange = { onChange(settings.copy(marginBottom = it.roundToInt().toFloat())) }
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("字体", fontSize = 13.sp, color = ink)
            Spacer(Modifier.weight(1f))
            ChoiceChip("系统黑体", settings.fontFamily == "sans", soft, ink, accentSoft, accent) { onChange(settings.copy(fontFamily = "sans")) }
            Spacer(Modifier.width(8.dp))
            ChoiceChip("系统宋体", settings.fontFamily == "serif", soft, ink, accentSoft, accent) { onChange(settings.copy(fontFamily = "serif")) }
        }
        SettingSwitch("首行缩进", settings.indent, ink, accent, line) { onChange(settings.copy(indent = it)) }

        SettingSection("翻页", inkSub)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("阅读方向", fontSize = 13.sp, color = ink)
            Spacer(Modifier.weight(1f))
            ChoiceChip("左右翻页", settings.direction == "horizontal", soft, ink, accentSoft, accent) { onChange(settings.copy(direction = "horizontal")) }
            Spacer(Modifier.width(8.dp))
            ChoiceChip("上下滑动", settings.direction == "vertical", soft, ink, accentSoft, accent) { onChange(settings.copy(direction = "vertical")) }
        }
        Spacer(Modifier.height(10.dp))
        Text("翻页效果", fontSize = 13.sp, color = ink)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("simulate" to "仿真", "cover" to "覆盖", "slide" to "滑动", "none" to "无").forEach { (key, label) ->
                ChoiceChip(label, settings.pageTurn == key, soft, ink, accentSoft, accent) { onChange(settings.copy(pageTurn = key)) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("进度显示", fontSize = 13.sp, color = ink)
            Spacer(Modifier.weight(1f))
            ChoiceChip("全书", settings.progressMode == "book", soft, ink, accentSoft, accent) { onChange(settings.copy(progressMode = "book")) }
            Spacer(Modifier.width(8.dp))
            ChoiceChip("本章", settings.progressMode == "chapter", soft, ink, accentSoft, accent) { onChange(settings.copy(progressMode = "chapter")) }
        }

        SettingSection("显示与提醒", inkSub)
        SettingSwitch("显示顶部信息区", settings.showHeader, ink, accent, line) { onChange(settings.copy(showHeader = it)) }
        SettingSwitch("显示底部信息区", settings.showFooter, ink, accent, line) { onChange(settings.copy(showFooter = it)) }
        SettingSwitch("书边效果", settings.pageEdgeShadow, ink, accent, line) { onChange(settings.copy(pageEdgeShadow = it)) }
        SettingSwitch("点击左侧进入下一页", settings.leftTapNext, ink, accent, line) { onChange(settings.copy(leftTapNext = it)) }
        SettingSwitch("全屏模式", settings.fullscreen, ink, accent, line) { onChange(settings.copy(fullscreen = it)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("熄屏", fontSize = 13.sp, color = ink)
            Spacer(Modifier.weight(1f))
            listOf(0 to "常亮", 5 to "5 分", 15 to "15 分", 30 to "30 分").forEach { (m, label) ->
                ChoiceChip(label, settings.screenOffMinutes == m, soft, ink, accentSoft, accent) { onChange(settings.copy(screenOffMinutes = m)) }
                Spacer(Modifier.width(4.dp))
            }
        }
        SettingSwitch("音量键翻页", settings.volumeKeys, ink, accent, line) { onChange(settings.copy(volumeKeys = it)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("阅读提醒", fontSize = 13.sp, color = ink)
            Spacer(Modifier.weight(1f))
            listOf(0 to "关闭", 20 to "20 分", 45 to "45 分", 60 to "60 分").forEach { (m, label) ->
                ChoiceChip(label, settings.restMinutes == m, soft, ink, accentSoft, accent) { onChange(settings.copy(restMinutes = m)) }
                Spacer(Modifier.width(5.dp))
            }
        }
        SettingSlider(
            label = "自动阅读速度",
            valueText = "${settings.autoSpeed} 秒/页",
            value = settings.autoSpeed.toFloat(),
            range = 5f..60f,
            ink = ink, inkSub = inkSub, accent = accent, trackOff = line,
            onChange = { onChange(settings.copy(autoSpeed = it.roundToInt())) }
        )

        SettingSection("主题", inkSub)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Themes.presets.forEach { t ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(Color(t.bg))
                            .border(if (settings.themeId == t.id) 2.dp else 1.dp, if (settings.themeId == t.id) accent else line, CircleShape)
                            .clickable { onChange(settings.copy(themeId = t.id, lastLightThemeId = if (t.id == "night") settings.lastLightThemeId else t.id)) }
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(t.name, fontSize = 9.sp, color = inkSub)
                }
            }
        }

        Spacer(Modifier.height(26.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).border(1.dp, line, RoundedCornerShape(50))
                .clickable(onClick = onReset).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("恢复默认阅读设置", fontSize = 12.sp, color = ink)
        }
    }
}

@Composable
private fun SettingSection(title: String, color: Color) {
    Spacer(Modifier.height(26.dp))
    Text(title, fontSize = 12.sp, color = color, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    ink: Color,
    inkSub: Color,
    accent: Color,
    trackOff: Color,
    onChange: (Float) -> Unit
) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 13.sp, color = ink)
            Spacer(Modifier.weight(1f))
            Text(valueText, fontSize = 11.sp, color = inkSub)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = trackOff
            )
        )
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, ink: Color, accent: Color, trackOff: Color, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, color = ink)
        Spacer(Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = trackOff
            )
        )
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, bg: Color, fg: Color, selBg: Color, selFg: Color, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 11.sp, maxLines = 1, softWrap = false) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = bg,
            labelColor = fg,
            selectedContainerColor = selBg,
            selectedLabelColor = selFg
        ),
        border = null
    )
}
