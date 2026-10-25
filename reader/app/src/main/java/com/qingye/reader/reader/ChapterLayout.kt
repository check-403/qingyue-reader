package com.qingye.reader.reader

import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import com.qingye.reader.data.Chapter
import com.qingye.reader.data.ReaderSettings
import com.qingye.reader.data.ReaderTheme
import kotlin.math.max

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
    val pages: List<ReaderPage>
) {
    fun layoutOffset(bodyOffset: Int): Int =
        (bodyOffset + titlePrefixLength).coerceIn(0, layout.text.length)

    fun bodyOffset(layoutOffset: Int): Int =
        (layoutOffset - titlePrefixLength).coerceIn(0, body.length)

    fun pageIndexForOffset(bodyOffset: Int): Int {
        val o = bodyOffset.coerceIn(0, body.length)
        val idx = pages.indexOfLast { it.startOffset <= o }
        return if (idx < 0) 0 else idx
    }

    fun pageForLayoutY(y: Int): Int {
        val idx = pages.indexOfLast { it.top <= y }
        return if (idx < 0) 0 else idx
    }

    companion object {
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
            val titleSize = bodySize * 1.22f
            val indent = if (settings.indent) bodySize * 2f else 0f
            val titleGap = bodySize * 0.55f

            val sb = SpannableStringBuilder()
            if (chapter.title.isNotBlank()) {
                val titleStart = sb.length
                sb.append(chapter.title.trim())
                val titleEnd = sb.length
                sb.setSpan(AbsoluteSizeSpan(titleSize.toInt(), true), titleStart, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(StyleSpan(Typeface.BOLD), titleStart, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), titleStart, titleEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append("\n")
                val gapStart = sb.length
                sb.append("\n")
                sb.setSpan(AbsoluteSizeSpan(titleGap.toInt().coerceAtLeast(1), true), gapStart, gapStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(0x00000000), gapStart, gapStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val prefix = sb.length
            sb.append(body)

            // First-line indentation, without changing any character offsets.
            var pStart = 0
            while (pStart <= body.length) {
                val nl = body.indexOf('\n', pStart)
                val pEnd = if (nl < 0) body.length else nl
                if (pEnd > pStart) {
                    val firstChar = body[pStart]
                    if (indent > 0f && !firstChar.isWhitespace()) {
                        sb.setSpan(
                            LeadingMarginSpan.Standard(indent.toInt(), 0),
                            prefix + pStart, prefix + pEnd,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                }
                if (nl < 0) break
                pStart = nl + 1
            }

            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                textSize = bodySize
                color = theme.text
                typeface = if (settings.fontFamily == "serif") {
                    Typeface.create("serif", Typeface.NORMAL)
                } else {
                    Typeface.create("sans-serif", Typeface.NORMAL)
                }
                letterSpacing = 0f
            }
            val builder = StaticLayout.Builder.obtain(sb, 0, sb.length, paint, max(1, width))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, settings.lineSpacing)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            val layout = builder.build()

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
                val startOffset = (layout.getLineStart(startLine) - prefix).coerceIn(0, body.length)
                val endOffset = (layout.getLineEnd(endLine - 1) - prefix).coerceIn(0, body.length)
                pages.add(
                    ReaderPage(
                        index = pages.size,
                        top = top,
                        bottom = layout.getLineBottom(endLine - 1),
                        startOffset = startOffset,
                        endOffset = endOffset
                    )
                )
                startLine = endLine
            }
            if (pages.isEmpty()) pages.add(ReaderPage(0, 0, 0, 0, 0))
            return ChapterLayout(chapter, body, layout, prefix, pages)
        }
    }
}

