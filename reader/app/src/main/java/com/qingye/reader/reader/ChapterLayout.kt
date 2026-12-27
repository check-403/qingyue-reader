package com.qingye.reader.reader

import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import com.qingye.reader.data.Chapter
import com.qingye.reader.data.ReaderSettings
import com.qingye.reader.data.ReaderTheme
import kotlin.math.max
import kotlin.math.roundToInt

data class ReaderPage(
    val index: Int,
    val top: Int,
    val bottom: Int,
    val startOffset: Int,
    val endOffset: Int
) {
    val height: Int get() = bottom - top
}

class ChapterLayout(
    val chapter: Chapter,
    val body: String,
    val layout: StaticLayout,
    val titlePrefixLength: Int,
    /** 插入的空行在 layout 中的相对位置（- titlePrefixLength 之后），升序 */
    private val spacerLayoutOffsets: IntArray,
    /** 每个空行插入点对应的正文偏移，与 spacerLayoutOffsets 一一对应 */
    private val spacerBodyOffsets: IntArray,
    val pages: List<ReaderPage>
) {
    /**
     * 段间距不是靠 LineHeightSpan 实现的：该接口继承自 ParagraphStyle，
     * StaticLayout 会把它作用到整段的每一行（实测行距整段被抬高）。
     * 这里改为在段末插入一个只承载高度的空行（AbsoluteSizeSpan 控制其行高），
     * 字符偏移因此发生位移，所有映射都必须走下面两个函数。
     */
    fun layoutOffset(bodyOffset: Int): Int {
        val b = bodyOffset.coerceIn(0, body.length)
        return (titlePrefixLength + b + upperBound(spacerBodyOffsets, b))
            .coerceIn(0, layout.text.length)
    }

    fun bodyOffset(layoutOffset: Int): Int {
        val rel = layoutOffset - titlePrefixLength
        if (rel <= 0) return 0
        return (rel - lowerBound(spacerLayoutOffsets, rel)).coerceIn(0, body.length)
    }

    fun pageIndexForOffset(bodyOffset: Int): Int {
        val o = bodyOffset.coerceIn(0, body.length)
        // 正文开头在分页模式下固定落在含章节标题的第 0 页；
        // 避免标题前缀占满整页时被后续 startOffset 同为 0 的页抢走。
        if (o <= 0) return 0
        val idx = pages.indexOfLast { it.startOffset <= o }
        return if (idx < 0) 0 else idx
    }

    fun pageForLayoutY(y: Int): Int {
        val idx = pages.indexOfLast { it.top <= y }
        return if (idx < 0) 0 else idx
    }

    companion object {
        /** 第一个 > v 的下标 */
        private fun upperBound(arr: IntArray, v: Int): Int {
            var lo = 0
            var hi = arr.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (arr[mid] <= v) lo = mid + 1 else hi = mid
            }
            return lo
        }

        /** 第一个 >= v 的下标 */
        private fun lowerBound(arr: IntArray, v: Int): Int {
            var lo = 0
            var hi = arr.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (arr[mid] < v) lo = mid + 1 else hi = mid
            }
            return lo
        }

        fun build(
            chapter: Chapter,
            body: String,
            width: Int,
            pageHeight: Int,
            settings: ReaderSettings,
            theme: ReaderTheme,
            density: Float,
            scaledDensity: Float
        ): ChapterLayout {
            val bodySize = settings.fontSize * scaledDensity
            // iReader 的章节首页是居中加粗大字（标题墨迹约为正文 1.25 倍），
            // 后续页改由页眉显示同一章节名，见 ReaderView.drawFooter。
            val titleSize = bodySize * 1.25f
            val indent = if (settings.indent) bodySize * 2f else 0f

            val bodyPaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                this.density = density
                textSize = bodySize
                color = theme.text
                typeface = if (settings.fontFamily == "serif") {
                    Typeface.create("serif", Typeface.NORMAL)
                } else {
                    Typeface.create("sans-serif", Typeface.NORMAL)
                }
                letterSpacing = 0f
            }
            val fm = bodyPaint.fontMetricsInt
            // 空行的行高 ≈ 字号 × (ascent..descent 比例) × lineSpacing 倍数，
            // 反解出能产生目标间隙的字号。ratio 由正文 paint 实测，避免写死字体常数。
            val ratio = (fm.descent - fm.ascent).toFloat() / bodySize.coerceAtLeast(1f)
            val gapPx = (settings.paragraphSpacing * density).roundToInt()
            val lineMultiplier = settings.lineSpacing.coerceAtLeast(0.1f)
            val spacerSize = if (gapPx > 0) {
                (gapPx / (ratio * lineMultiplier)).roundToInt().coerceAtLeast(1)
            } else 0

            val sb = SpannableStringBuilder()
            if (chapter.title.isNotBlank()) {
                val titleText = chapter.title.trim()
                // 用首行缩进模拟居中：StaticLayout 对 AlignmentSpan 的处理在本工程里
                // 会让标题行完全不可见（实测），LeadingMarginSpan 稳定可靠。
                val titlePaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                    textSize = titleSize
                    typeface = if (settings.fontFamily == "serif") {
                        Typeface.create("serif", Typeface.BOLD)
                    } else {
                        Typeface.create("sans-serif", Typeface.BOLD)
                    }
                }
                val titleIndent = ((width - titlePaint.measureText(titleText)) / 2f).coerceAtLeast(0f)
                // 章节首页顶部留白：否则标题会紧贴页眉，与 iReader 的版面差很多
                val leadStart = sb.length
                sb.append("\n")
                sb.setSpan(AbsoluteSizeSpan(bodySize.toInt(), false), leadStart, leadStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val titleStart = sb.length
                sb.append(titleText)
                val titleEnd = sb.length
                sb.setSpan(AbsoluteSizeSpan(titleSize.toInt(), false), titleStart, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(StyleSpan(Typeface.BOLD), titleStart, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(LeadingMarginSpan.Standard(titleIndent.toInt(), 0), titleStart, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append("\n")
            }
            val prefix = sb.length

            // 逐字符写入正文，遇到真正的段落断点（前后都不是换行、且不是末尾）时补一个空行
            val spacerLayout = ArrayList<Int>()
            val spacerBody = ArrayList<Int>()
            val paraStarts = ArrayList<Int>()   // 各段首字符在 layout 中的位置
            val paraEnds = ArrayList<Int>()     // 各段末字符（换行前）在 layout 中的位置
            var paraStartLayout = prefix
            var i = 0
            while (i < body.length) {
                val ch = body[i]
                sb.append(ch)
                if (ch == '\n') {
                    if (paraStartLayout < sb.length - 1) {
                        paraStarts.add(paraStartLayout)
                        paraEnds.add(sb.length - 1)
                    }
                    val prevIsNl = i > 0 && body[i - 1] == '\n'
                    val nextIsNl = i + 1 < body.length && body[i + 1] == '\n'
                    if (spacerSize > 0 && !prevIsNl && !nextIsNl && i < body.length - 1) {
                        val at = sb.length
                        sb.append("\n")
                        sb.setSpan(
                            AbsoluteSizeSpan(spacerSize, false), at, at + 1,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        spacerLayout.add(at - prefix)
                        spacerBody.add(i + 1)
                    }
                    paraStartLayout = sb.length
                }
                i++
            }
            if (paraStartLayout < sb.length) {
                paraStarts.add(paraStartLayout)
                paraEnds.add(sb.length - 1)
            }

            // 首行缩进：直接用记录好的 layout 位置，避免再算一次偏移映射
            if (indent > 0f) {
                for (k in paraStarts.indices) {
                    val s = paraStarts[k]
                    val e = paraEnds[k] + 1
                    if (e <= s || s < prefix) continue
                    sb.setSpan(
                        LeadingMarginSpan.Standard(indent.toInt(), 0),
                        s, e,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }

            val builder = StaticLayout.Builder.obtain(sb, 0, sb.length, bodyPaint, max(1, width))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, lineMultiplier)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            val layout = builder.build()

            // 先构造好映射，再用它把 layout 行范围换算回正文偏移
            val spacerLayoutArr = spacerLayout.toIntArray()
            val spacerBodyArr = spacerBody.toIntArray()
            fun bodyOffsetOf(layoutOffset: Int): Int {
                val rel = layoutOffset - prefix
                if (rel <= 0) return 0
                return (rel - lowerBound(spacerLayoutArr, rel)).coerceIn(0, body.length)
            }

            val pages = ArrayList<ReaderPage>()
            val lineCount = layout.lineCount
            var startLine = 0
            while (startLine < lineCount) {
                val top = layout.getLineTop(startLine)
                var endLine = startLine
                while (endLine < lineCount) {
                    val bottom = layout.getLineBottom(endLine)
                    if (bottom - top > pageHeight && endLine > startLine) break
                    endLine++
                }
                if (endLine <= startLine) endLine = startLine + 1
                pages.add(
                    ReaderPage(
                        index = pages.size,
                        top = top,
                        bottom = layout.getLineBottom(endLine - 1),
                        startOffset = bodyOffsetOf(layout.getLineStart(startLine)),
                        endOffset = bodyOffsetOf(layout.getLineEnd(endLine - 1))
                    )
                )
                startLine = endLine
            }
            if (pages.isEmpty()) pages.add(ReaderPage(0, 0, 0, 0, 0))
            return ChapterLayout(chapter, body, layout, prefix, spacerLayoutArr, spacerBodyArr, pages)
        }
    }
}
