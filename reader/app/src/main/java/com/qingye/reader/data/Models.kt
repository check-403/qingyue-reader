package com.qingye.reader.data

import androidx.compose.runtime.Immutable

@Immutable
data class Book(
    val id: String,
    val title: String,
    val author: String,
    val format: String,
    val textFile: String,
    val coverFile: String?,
    val hash: String,
    val sizeBytes: Long,
    val addedAt: Long,
    val lastReadAt: Long,
    val chapterCount: Int,
    val charCount: Int,
    val progressChapter: Int = 0,
    val progressChar: Int = 0,
    val percent: Float = 0f,
    val finished: Boolean = false,
    val groupId: String? = null,
    val pinned: Boolean = false,
    val readingSeconds: Long = 0L,
    /** 从手机目录直接导入时记录原文件路径，用于列表标记“已在书架”；SAF 导入为空 */
    val sourcePath: String? = null
) {
    val isUnread: Boolean get() = percent <= 0.0001f
    val progressLabel: String
        get() = when {
            finished -> "已读完"
            isUnread -> "未读"
            else -> "已读 ${"%.1f".format(percent * 100)}%"
        }
}

@Immutable
data class Chapter(
    val index: Int,
    val title: String,
    val start: Int,
    val end: Int
) {
    val length: Int get() = (end - start).coerceAtLeast(0)
}

@Immutable
data class ShelfGroup(
    val id: String,
    val name: String,
    val createdAt: Long
)

@Immutable
data class Highlight(
    val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val start: Int,
    val end: Int,
    val color: Int,
    val note: String,
    val chapterTitle: String,
    val snippet: String,
    val createdAt: Long
) {
    val hasNote: Boolean get() = note.isNotBlank()
}

@Immutable
data class Bookmark(
    val id: String,
    val bookId: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val percent: Float,
    val chapterTitle: String,
    val snippet: String,
    val createdAt: Long
)

@Immutable
data class ReadingStat(
    val date: String,
    val bookId: String,
    val seconds: Long
)

@Immutable
data class LibraryData(
    val books: List<Book> = emptyList(),
    val groups: List<ShelfGroup> = emptyList(),
    val highlights: List<Highlight> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    val stats: List<ReadingStat> = emptyList()
)

@Immutable
data class ReaderSettings(
    val fontSize: Float = 21f,
    val lineSpacing: Float = 1.55f,
    val paragraphSpacing: Float = 6f,
    val fontFamily: String = "sans",
    val themeId: String = "green",
    val lastLightThemeId: String = "green",
    val customBg: Int? = null,
    val customText: Int? = null,
    val pageTurn: String = "simulate",
    val direction: String = "horizontal",
    val marginHorizontal: Float = 22f,
    val marginTop: Float = 10f,
    val marginBottom: Float = 6f,
    val indent: Boolean = true,
    val showHeader: Boolean = true,
    val showFooter: Boolean = true,
    val pageEdgeShadow: Boolean = false,
    val leftTapNext: Boolean = false,
    val fullscreen: Boolean = true,
    val progressMode: String = "book",
    /** 0 = 阅读时一直常亮；n > 0 = 无操作 n 分钟后取消常亮，交由系统按自身超时熄屏 */
    val screenOffMinutes: Int = 0,
    val volumeKeys: Boolean = true,
    val autoSpeed: Int = 30,
    val restMinutes: Int = 0,
    val brightness: Float = -1f,
    val systemBrightness: Boolean = true,
    val eyeProtection: Boolean = false,
    val ttsSpeed: Float = 1f,
    /** 朗读引擎：builtin = 内置离线模型，system = 手机自带 TTS */
    val ttsEngine: String = "builtin",
    val autoRead: Boolean = false
)

@Immutable
data class ReaderTheme(
    val id: String,
    val name: String,
    val bg: Int,
    val text: Int,
    val isDark: Boolean
) {
    val accent: Int get() = if (isDark) 0xFF9DBBA8.toInt() else 0xFF3F6B58.toInt()
}

object Themes {
    val green = ReaderTheme("green", "青绿", 0xFFD6E4C4.toInt(), 0xFF33402B.toInt(), false)
    val paper = ReaderTheme("paper", "纸白", 0xFFF6F2E7.toInt(), 0xFF2C2A26.toInt(), false)
    val wheat = ReaderTheme("wheat", "米黄", 0xFFF3E7D0.toInt(), 0xFF3B3226.toInt(), false)
    val pink = ReaderTheme("pink", "浅粉", 0xFFF7E8E9.toInt(), 0xFF3D2F31.toInt(), false)
    val mist = ReaderTheme("mist", "雾蓝", 0xFFDEE7EA.toInt(), 0xFF2B3438.toInt(), false)
    val night = ReaderTheme("night", "夜间", 0xFF0E0E0E.toInt(), 0xFF9A9A9A.toInt(), true)

    val presets = listOf(green, paper, wheat, pink, mist, night)

    fun byId(id: String): ReaderTheme = presets.firstOrNull { it.id == id } ?: green

    fun resolve(settings: ReaderSettings): ReaderTheme {
        if (settings.themeId == "custom") {
            val bg = settings.customBg ?: green.bg
            val text = settings.customText ?: green.text
            return ReaderTheme("custom", "自定义", bg, text, isColorDark(bg))
        }
        return byId(settings.themeId)
    }

    fun isColorDark(color: Int): Boolean {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return (0.299 * r + 0.587 * g + 0.114 * b) < 140
    }

    val fontColors = listOf(
        0xFF33402B.toInt(), 0xFF2A2A2A.toInt(), 0xFF4A3B2E.toInt(), 0xFF4A4A4A.toInt(),
        0xFF26323F.toInt(), 0xFF3D2A2A.toInt(), 0xFF111111.toInt(),
        0xFFE8E4D8.toInt(), 0xFFDDE8DC.toInt(), 0xFFD6E6E8.toInt(), 0xFFD8D8D8.toInt(),
        0xFFB8B8B8.toInt(), 0xFF8C8C8C.toInt(), 0xFF6F655C.toInt()
    )

    val bgColors = listOf(
        0xFFC9B8B4.toInt(), 0xFFB8A98B.toInt(), 0xFF8E9296.toInt(), 0xFF26351F.toInt(),
        0xFF2A2D2E.toInt(), 0xFF3A1E1E.toInt(), 0xFF0B0B0B.toInt(),
        0xFFE6D6C8.toInt(), 0xFFEFE8D6.toInt(), 0xFFD9E4DD.toInt(), 0xFFD6E4C4.toInt(),
        0xFFE7D2D2.toInt(), 0xFFC9D9D6.toInt(), 0xFFAFC0A5.toInt()
    )

    val highlightColors = listOf(
        0x66F2B84B, 0x668FCB8F, 0x667FA8D6, 0x66C39BC9, 0x66E8A07A
    )
}

fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "0 分钟"
    val minutes = seconds / 60
    return when {
        minutes < 1 -> "不足 1 分钟"
        minutes < 60 -> "$minutes 分钟"
        else -> {
            val h = minutes / 60
            val m = minutes % 60
            if (m == 0L) "${h} 小时" else "${h} 小时 ${m} 分钟"
        }
    }
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / 1024f / 1024f)
    bytes >= 1024 -> String.format("%.0f KB", bytes / 1024f)
    else -> "$bytes B"
}
