package com.qingye.reader.reader

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Layout
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Scroller
import com.qingye.reader.data.Book
import com.qingye.reader.data.Bookmark
import com.qingye.reader.data.Chapter
import com.qingye.reader.data.Highlight
import com.qingye.reader.data.ReaderSettings
import com.qingye.reader.data.ReaderTheme
import com.qingye.reader.data.Themes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class SelectionInfo(
    val text: String,
    val chapterIndex: Int,
    val start: Int,
    val end: Int,
    val anchor: RectF
)

data class SearchHit(
    val chapterIndex: Int,
    val start: Int,
    val end: Int,
    val snippet: String
)

class ReaderView(context: Context) : View(context) {
    interface Callback {
        fun onTapCenter()
        /** 任何触摸按下，用于重置「屏幕关闭时间」的计时 */
        fun onUserInteraction()
        fun onProgress(chapter: Int, charOffset: Int, percent: Float, chapterPercent: Float, page: Int, pages: Int)
        fun onSelection(info: SelectionInfo?)
        fun onHighlightClick(highlight: Highlight)
        fun onMessage(text: String)
    }

    private var callback: Callback? = null
    private var book: Book? = null
    private var fullText: String = ""
    private var chapters: List<Chapter> = emptyList()
    private var chapterIndex = 0
    private var chapterLayout: ChapterLayout? = null
    private var pageIndex = 0
    private var settings = ReaderSettings()
    private var theme = Themes.green
    private var highlights: List<Highlight> = emptyList()
    private var bookmarks: List<Bookmark> = emptyList()
    private var searchHits: List<SearchHit> = emptyList()
    private var activeSearch: SearchHit? = null
    private var menuVisible = false
    private var dataLoaded = false
    private var lastPreservedOffset = 0

    // 朗读高亮：区间是 body 偏移，与 layoutOffset() 对齐
    private var speakChapter = -1
    private var speakStart = -1
    private var speakEnd = -1

    private var chapterPrefixChars = IntArray(0)
    private var totalChars = 1

    private val density = resources.displayMetrics.density
    private val scaledDensity: Float get() = density * resources.configuration.fontScale
    private val handler = Handler(Looper.getMainLooper())
    private val scroller = Scroller(context)
    private val velocityTracker = VelocityTracker.obtain()

    private val contentRect = RectF()
    private var pageHeight = 0

    // selection
    private var selStart = -1
    private var selEnd = -1
    private var selectionActive = false
    private var handleDrag = 0 // 0 none, 1 start, 2 end
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var horizontalDrag = false
    private var downAt = 0L
    private var longPressFired = false
    private val touchSlop = 8f * density
    private val longPress = Runnable {
        if (!dragging && !selectionActive && width > 0) {
            longPressFired = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            selectAt(downX, downY)
        }
    }

    // vertical scrolling
    private var scrollY = 0f
    private var maxScroll = 0
    private var scrollMode = false
    private var lastNotify = 0L
    /**
     * 滚动模式预排版的相邻章。跨章不再是「到边界就换布局」，而是把上一章/下一章
     * 拼在滚动坐标系里连续画出去，视口顶部越过章节边界时才把当前章换成相邻章。
     * 换章只是移动引用（上一章/下一章本来已排好版），不会重建 StaticLayout。
     */
    private var aboveLayout: ChapterLayout? = null
    private var belowLayout: ChapterLayout? = null
    private var flinging = false
    private var flingDir = 1

    // animation
    private var oldBitmap: Bitmap? = null
    private var turning = false
    private var turnFraction = 0f
    private var turnDir = 1
    private var animator: ValueAnimator? = null
    private var clockRunnable: Runnable? = null
    private var batteryLevel = -1
    private var batteryScale = 100

    private val footerPaint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * scaledDensity
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val batteryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val batteryFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /** 书边阴影：靠装订侧（左边）由深到浅的渐变，模拟纸张向书脊弯折的暗部。 */
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var edgeShaderHeight = 0
    private var edgeShaderWidth = 0f

    fun setCallback(cb: Callback?) { callback = cb }

    fun load(
        book: Book,
        text: String,
        chapters: List<Chapter>,
        initialChapter: Int,
        initialChar: Int,
        settings: ReaderSettings,
        theme: ReaderTheme,
        highlights: List<Highlight>,
        bookmarks: List<Bookmark>
    ) {
        this.book = book
        this.fullText = text
        this.chapters = chapters.ifEmpty {
            listOf(Chapter(0, book.title, 0, text.length))
        }
        this.settings = settings
        this.theme = theme
        this.highlights = highlights
        this.bookmarks = bookmarks
        this.scrollMode = settings.direction == "vertical"
        dataLoaded = true
        chapterIndex = initialChapter.coerceIn(0, this.chapters.lastIndex)
        chapterPrefixChars = IntArray(this.chapters.size)
        var sum = 0
        this.chapters.forEachIndexed { i, c ->
            chapterPrefixChars[i] = sum
            sum += c.length
        }
        totalChars = max(1, sum)
        clearSelection(false)
        computeContentRect()
        lastPreservedOffset = initialChar
        buildChapter(preserveOffset = initialChar)
        if (scrollMode) {
            scrollY = lineTopForOffset(initialChar).toFloat().coerceIn(0f, maxScroll.toFloat())
            ensureNeighbors()
        }
        notifyProgress(true)
        updateClock()
    }

    fun applySettings(newSettings: ReaderSettings, newTheme: ReaderTheme) {
        val oldSettings = settings
        val needRebuild = settings.fontSize != newSettings.fontSize ||
            settings.lineSpacing != newSettings.lineSpacing ||
            settings.paragraphSpacing != newSettings.paragraphSpacing ||
            settings.fontFamily != newSettings.fontFamily ||
            settings.marginHorizontal != newSettings.marginHorizontal ||
            settings.marginTop != newSettings.marginTop ||
            settings.marginBottom != newSettings.marginBottom ||
            settings.indent != newSettings.indent ||
            settings.showHeader != newSettings.showHeader ||
            settings.showFooter != newSettings.showFooter ||
            theme.text != newTheme.text ||
            theme.bg != newTheme.bg ||
            (settings.direction == "vertical") != (newSettings.direction == "vertical")
        settings = newSettings
        theme = newTheme
        scrollMode = newSettings.direction == "vertical"
        if (needRebuild || oldSettings.direction != newSettings.direction) {
            val offset = currentCharOffset()
            // 边距与信息区开关会改变内容区尺寸，必须重算，否则改完边距版面不动
            computeContentRect()
            buildChapter(preserveOffset = offset)
            if (scrollMode) {
                scrollY = lineTopForOffset(offset).toFloat().coerceIn(0f, maxScroll.toFloat())
                ensureNeighbors()
            }
        }
        updateClock()
        invalidate()
    }

    fun setHighlights(list: List<Highlight>) {
        highlights = list
        invalidate()
    }

    fun setBookmarks(list: List<Bookmark>) {
        bookmarks = list
    }

    fun setSearchHits(hits: List<SearchHit>, active: SearchHit? = null) {
        searchHits = hits
        activeSearch = active
        invalidate()
    }

    fun clearSearchHits() {
        searchHits = emptyList()
        activeSearch = null
        invalidate()
    }

    fun setMenuVisible(visible: Boolean) {
        if (menuVisible != visible) {
            menuVisible = visible
            invalidate()
        }
    }

    fun currentChapterIndex(): Int = chapterIndex
    fun currentPageIndex(): Int = pageIndex
    fun currentPageCount(): Int = chapterLayout?.pages?.size ?: 0

    fun currentCharOffset(): Int {
        if (scrollMode) {
            val (_, layout, top) = viewportAnchor() ?: return 0
            return offsetIn(layout, top.toFloat())
        }
        val layout = chapterLayout ?: return 0
        return layout.pages.getOrNull(pageIndex)?.startOffset ?: 0
    }

    fun currentPercent(): Float {
        val offset = currentCharOffset()
        val ch = if (scrollMode) viewportAnchor()?.first ?: chapterIndex else chapterIndex
        return ((chapterPrefixChars.getOrElse(ch) { 0 } + offset).toFloat() / totalChars).coerceIn(0f, 1f)
    }

    fun chapterPercent(): Float {
        if (scrollMode) {
            val (_, layout, top) = viewportAnchor() ?: return 0f
            val offset = offsetIn(layout, top.toFloat())
            return if (layout.body.isEmpty()) 0f else (offset.toFloat() / layout.body.length).coerceIn(0f, 1f)
        }
        val layout = chapterLayout ?: return 0f
        val offset = currentCharOffset()
        return if (layout.body.isEmpty()) 0f else (offset.toFloat() / layout.body.length).coerceIn(0f, 1f)
    }

    fun currentChapterTitle(): String {
        if (scrollMode) viewportAnchor()?.let { (idx, layout, _) ->
            return layout.chapter.title.ifBlank { chapters.getOrNull(idx)?.title ?: "" }
        }
        return chapters.getOrNull(chapterIndex)?.title ?: ""
    }

    fun currentSnippet(): String {
        if (scrollMode) {
            val (_, layout, top) = viewportAnchor() ?: return ""
            val o = offsetIn(layout, top.toFloat()).coerceIn(0, layout.body.length)
            return layout.body.substring(o, min(layout.body.length, o + 120))
                .replace('\n', ' ').trim()
        }
        val layout = chapterLayout ?: return ""
        val o = currentCharOffset().coerceIn(0, layout.body.length)
        return layout.body.substring(o, min(layout.body.length, o + 120))
            .replace('\n', ' ').trim()
    }

    fun nextPage() {
        if (scrollMode) {
            // 还有下一章的预排版就继续往下滚；否则说明到底了
            if (belowLayout == null && scrollY >= maxScroll - 2f) {
                goChapter(chapterIndex + 1, 0, animate = false)
            } else {
                smoothScrollBy((pageHeight * 0.88f).toInt())
            }
            return
        }
        turn(+1, animate = true)
    }

    fun prevPage() {
        if (scrollMode) {
            if (aboveLayout == null && scrollY <= 2f) {
                goChapter(chapterIndex - 1, Int.MAX_VALUE, animate = false)
            } else {
                smoothScrollBy((-pageHeight * 0.88f).toInt())
            }
            return
        }
        turn(-1, animate = true)
    }

    fun nextChapter() {
        goChapter(chapterIndex + 1, 0, animate = false)
    }

    fun prevChapter() {
        // 显式「上一章」落到该章开头；滚动到上一章末尾是 prevPage 的语义
        goChapter(chapterIndex - 1, 0, animate = false)
    }

    fun goToChapter(index: Int, charOffset: Int = 0) {
        goChapter(index, charOffset, animate = false)
    }

    fun goToPercent(percent: Float) {
        val target = (percent.coerceIn(0f, 1f) * totalChars).toInt()
        var ch = 0
        for (i in chapters.indices) {
            val start = chapterPrefixChars[i]
            val end = start + chapters[i].length
            if (target >= start && target <= end) { ch = i; break }
            if (target > end) ch = i
        }
        val local = (target - chapterPrefixChars.getOrElse(ch) { 0 }).coerceAtLeast(0)
        goChapter(ch, local, animate = true)
    }

    fun goToChar(chapter: Int, offset: Int) {
        if (chapter !in chapters.indices) return
        val wasScroll = scrollMode
        chapterIndex = chapter
        buildChapter(preserveOffset = offset)
        if (wasScroll) {
            scrollY = lineTopForOffset(offset).toFloat().coerceIn(0f, maxScroll.toFloat())
            ensureNeighbors()
        }
        notifyProgress(true)
        invalidate()
    }

    fun selection(): SelectionInfo? = if (selectionActive) buildSelectionInfo() else null

    fun selectedText(): String {
        val layout = chapterLayout ?: return ""
        if (!selectionActive) return ""
        return layout.body.substring(selStart.coerceIn(0, layout.body.length), selEnd.coerceIn(0, layout.body.length))
    }

    fun clearSelection(notify: Boolean = true) {
        val had = selectionActive
        selectionActive = false
        selStart = -1
        selEnd = -1
        handleDrag = 0
        if (notify && had) callback?.onSelection(null)
        invalidate()
    }

    fun copySelection(): Boolean {
        val text = selectedText()
        if (text.isBlank()) return false
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("青阅", text))
        return true
    }

    fun setSearchHighlight(hit: SearchHit?) {
        activeSearch = hit
        invalidate()
    }

    /** 当前章的正文（与排版、偏移共用同一份字符串）；朗读必须用它作为文本源 */
    fun chapterBody(): String? = chapterLayout?.body

    /** 当前正在排版/显示的章节下标 */
    fun currentChapter(): Int = chapterIndex

    /**
     * 朗读跟随：把 [chapter] 的 [offset] 处带到可见位置并高亮 [start]..[end]。
     *
     * 分页模式只在「朗读位置不在当前页」时翻页，避免每句都重建位图；
     * 滚动模式在该行离开视口（或贴到上边缘）时把行滚到视口上三分之一处。
     */
    fun followSpeaking(chapter: Int, start: Int, end: Int) {
        if (chapter !in chapters.indices) return
        if (chapter != chapterIndex) {
            goToChar(chapter, start)
        } else if (scrollMode) {
            val layout = chapterLayout ?: return
            val line = layout.layout.getLineForOffset(layout.layoutOffset(start))
            val lineTop = layout.layout.getLineTop(line)
            val lineBottom = layout.layout.getLineBottom(line)
            val margin = pageHeight * 0.28f
            if (lineTop < scrollY + margin || lineBottom > scrollY + pageHeight - margin) {
                val target = (lineTop - margin).coerceIn(0f, maxScroll.toFloat())
                scroller.forceFinished(true)
                scroller.startScroll(0, scrollY.toInt(), 0, (target - scrollY).toInt(), 260)
                postInvalidateOnAnimation()
            }
        } else {
            val layout = chapterLayout ?: return
            val page = layout.pageIndexForOffset(start)
            if (page != pageIndex) {
                pageIndex = page
                invalidate()
            }
        }
        speakChapter = chapter
        speakStart = start
        speakEnd = end
        postInvalidateOnAnimation()
        notifyProgress(true)
    }

    fun clearSpeaking() {
        if (speakChapter == -1) return
        speakChapter = -1
        speakStart = -1
        speakEnd = -1
        invalidate()
    }

    private fun buildChapter(preserveOffset: Int) {
        lastPreservedOffset = preserveOffset.coerceAtLeast(0)
        val built = layoutFor(chapterIndex) ?: return
        chapterLayout = built
        pageIndex = built.pageIndexForOffset(preserveOffset)
        maxScroll = (built.layout.height - pageHeight).coerceAtLeast(0)
        // 版式或章节变了，相邻章缓存全部失效
        aboveLayout = null
        belowLayout = null
        ensureNeighbors()
    }

    /** 单独排版某一章，不改变当前状态；用于滚动模式的相邻章预排版 */
    private fun layoutFor(index: Int): ChapterLayout? {
        val chapter = chapters.getOrNull(index) ?: return null
        val start = chapter.start.coerceIn(0, fullText.length)
        val end = chapter.end.coerceIn(start, fullText.length)
        val w = contentRect.width().toInt()
        val h = pageHeight
        if (w <= 0 || h <= 0) return null
        return ChapterLayout.build(
            chapter, fullText.substring(start, end), w, h, settings, theme, density, scaledDensity
        )
    }

    private fun ensureNeighbors() {
        if (!scrollMode || chapterLayout == null) return
        val curH = chapterLayout!!.layout.height
        if (aboveLayout == null && chapterIndex > 0 && scrollY < pageHeight * 1.5f) {
            aboveLayout = layoutFor(chapterIndex - 1)
        }
        if (belowLayout == null && chapterIndex < chapters.lastIndex &&
            scrollY > curH - pageHeight * 2.5f
        ) {
            belowLayout = layoutFor(chapterIndex + 1)
        }
    }

    /**
     * 视口顶部越过章节边界时，把相邻章提升为当前章。
     * 只旋转引用，不重建排版；坐标同步平移，屏幕上的像素完全不变，所以看起来是「划过去」。
     * 阈值放宽一行：上一章最后一行已经贴到屏幕顶端时就算换章，否则页眉会滞后一章。
     */
    private fun normalizeScroll(dir: Int) {
        val cur = chapterLayout ?: return
        if (dir > 0) {
            val below = belowLayout ?: return
            if (scrollY < cur.layout.height - lineHeightOf(cur)) return
            scrollY -= cur.layout.height
            aboveLayout = cur
            chapterLayout = below
            belowLayout = null
            chapterIndex++
            pageIndex = 0
            maxScroll = (below.layout.height - pageHeight).coerceAtLeast(0)
            ensureNeighbors()
            notifyProgress(true)
        } else if (dir < 0) {
            val above = aboveLayout ?: return
            if (scrollY > -lineHeightOf(above)) return
            val aboveH = above.layout.height
            scrollY += aboveH
            belowLayout = cur
            chapterLayout = above
            aboveLayout = null
            chapterIndex--
            pageIndex = above.pageIndexForOffset(offsetIn(above, scrollY))
            maxScroll = (above.layout.height - pageHeight).coerceAtLeast(0)
            ensureNeighbors()
            notifyProgress(true)
        }
    }

    private fun lineHeightOf(layout: ChapterLayout): Float {
        val l = layout.layout
        return if (l.lineCount > 1) (l.getLineTop(1) - l.getLineTop(0)).toFloat()
        else pageHeight * 0.05f
    }

    private fun offsetIn(layout: ChapterLayout, localTop: Float): Int {
        val line = layout.layout.getLineForVertical(localTop.toInt().coerceAtLeast(0))
        return layout.bodyOffset(layout.layout.getLineStart(line))
    }

    /** 视口顶部所在的章：滚动时可能刚好落在相邻章上（换章前的一瞬） */
    private fun viewportAnchor(): Triple<Int, ChapterLayout, Int>? {
        val cur = chapterLayout ?: return null
        aboveLayout?.let { above ->
            // 换章阈值放宽过一行，换章后 scrollY 会是小的负数，这种情况仍算当前章
            if (scrollY < -pageHeight * 0.5f) {
                return Triple(chapterIndex - 1, above, (above.layout.height + scrollY).toInt())
            }
        }
        belowLayout?.let { below ->
            if (scrollY >= cur.layout.height) {
                return Triple(chapterIndex + 1, below, (scrollY - cur.layout.height).toInt())
            }
        }
        return Triple(chapterIndex, cur, scrollY.toInt())
    }

    /** 组合内容可滚动的上下界（手势阶段，含橡皮筋） */
    private fun scrollLo(): Float =
        if (aboveLayout != null) contentLo() else -40f * density

    private fun scrollHi(): Float =
        if (belowLayout != null) forwardLimit() else maxScroll + 40f * density

    /**
     * 向前滚动允许到达的位置。
     * 下一章比一屏短（例如只有标题的空章）时，contentHi() 会小于换章阈值
     * cur.height - lineHeight，scrollY 被卡在阈值前，用户怎么滑都进不了下一章。
     * 存在下一章时至少放到换章阈值，normalizeScroll 会立刻接管并切换章节。
     */
    private fun forwardLimit(): Float {
        if (belowLayout == null) return contentHi()
        val cur = chapterLayout ?: return contentHi()
        val cross = (cur.layout.height - lineHeightOf(cur)).coerceAtLeast(0f) + 1f
        return maxOf(contentHi(), cross)
    }

    /** 组合内容真正的边界，不含橡皮筋 */
    private fun contentLo(): Float =
        if (aboveLayout != null) -aboveLayout!!.layout.height.toFloat() else 0f

    private fun contentHi(): Float =
        if (belowLayout != null) (maxScroll + belowLayout!!.layout.height).toFloat() else maxScroll.toFloat()

    private fun lineTopForOffset(offset: Int): Int {
        val layout = chapterLayout ?: return 0
        // 正文偏移 0 在版面上位于章节标题之后；滚动模式进入章首时应从版面
        // 顶部开始，让章节标题完整露出，不能直接滚到正文第一行。
        if (offset <= 0) return 0
        val line = layout.layout.getLineForOffset(layout.layoutOffset(offset))
        return layout.layout.getLineTop(line)
    }

    private fun goChapter(index: Int, charOffset: Int, animate: Boolean) {
        scroller.forceFinished(true)
        if (index !in chapters.indices) {
            callback?.onMessage(if (index < 0) "已经是第一页" else "已经是最后一页")
            return
        }
        if (scrollMode) {
            chapterIndex = index
            buildChapter(preserveOffset = 0)
            scrollY = if (charOffset == Int.MAX_VALUE) maxScroll.toFloat()
            else lineTopForOffset(charOffset).toFloat().coerceIn(0f, maxScroll.toFloat())
            ensureNeighbors()
            notifyProgress(true)
            invalidate()
            return
        }
        val dir = if (index > chapterIndex || (index == chapterIndex)) 1 else -1
        val old = if (animate) renderBitmap() else null
        chapterIndex = index
        val targetOffset = if (charOffset == Int.MAX_VALUE) {
            buildChapter(preserveOffset = Int.MAX_VALUE)
            val l = chapterLayout
            if (l != null) (l.pages.lastOrNull()?.startOffset ?: 0) else 0
        } else charOffset
        buildChapter(preserveOffset = targetOffset.coerceAtLeast(0))
        if (charOffset == Int.MAX_VALUE) pageIndex = (chapterLayout?.pages?.lastIndex ?: 0)
        notifyProgress(true)
        if (old != null && settings.pageTurn != "none") {
            startTurnAnimation(old, dir)
        } else {
            old?.recycle()
            invalidate()
        }
    }

    private fun turn(dir: Int, animate: Boolean) {
        if (turning) return
        val layout = chapterLayout ?: return
        if (dir > 0) {
            if (pageIndex + 1 < layout.pages.size) {
                startSimpleTurn(pageIndex + 1, dir, animate)
            } else if (chapterIndex + 1 < chapters.size) {
                goChapter(chapterIndex + 1, 0, animate)
            } else {
                callback?.onMessage("已经是最后一页")
            }
        } else {
            if (pageIndex > 0) {
                startSimpleTurn(pageIndex - 1, dir, animate)
            } else if (chapterIndex - 1 >= 0) {
                goChapter(chapterIndex - 1, Int.MAX_VALUE, animate)
            } else {
                callback?.onMessage("已经是第一页")
            }
        }
    }

    private fun startSimpleTurn(newPage: Int, dir: Int, animate: Boolean) {
        val old = if (animate && settings.pageTurn != "none") renderBitmap() else null
        pageIndex = newPage
        notifyProgress(true)
        if (old != null) startTurnAnimation(old, dir) else {
            old?.recycle()
            invalidate()
        }
    }

    private fun renderBitmap(): Bitmap? {
        if (width <= 0 || height <= 0) return null
        return runCatching {
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(theme.bg)
            drawContent(c, 0f, 0f)
            bmp
        }.getOrNull()
    }

    private fun startTurnAnimation(old: Bitmap, dir: Int) {
        animator?.cancel()
        oldBitmap?.recycle()
        oldBitmap = old
        turning = true
        turnFraction = 0f
        turnDir = dir
        val a = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                turnFraction = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    turning = false
                    turnFraction = 0f
                    oldBitmap?.recycle()
                    oldBitmap = null
                    invalidate()
                }
            })
        }
        animator = a
        a.start()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val firstLayout = chapterLayout == null
        val oldOffset = if (chapterLayout != null) currentCharOffset() else 0
        computeContentRect()
        val offsetToRestore = if (chapterLayout != null) oldOffset else lastPreservedOffset
        if (dataLoaded) {
            buildChapter(preserveOffset = offsetToRestore)
            // 首次拿到尺寸时 load() 里的 buildChapter 因宽高为 0 会跳过；
            // 这里重建完页码/滚动位置后要重新上报一次真实进度。
            if (scrollMode) {
                scrollY = lineTopForOffset(offsetToRestore).toFloat().coerceIn(0f, maxScroll.toFloat())
                ensureNeighbors()
            }
            if (firstLayout) notifyProgress(true)
            invalidate()
        }
    }

    private fun computeContentRect() {
        val margin = settings.marginHorizontal * density
        val topReserve = if (settings.showHeader) 64f * density + settings.marginTop * density else settings.marginTop * density
        val bottomReserve = if (settings.showFooter) 24f * density + settings.marginBottom * density else settings.marginBottom * density
        contentRect.set(
            margin,
            topReserve,
            width - margin,
            height - bottomReserve
        )
        pageHeight = contentRect.height().toInt().coerceAtLeast(1)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(theme.bg)
        if (turning && oldBitmap != null) {
            drawTurn(canvas)
            return
        }
        drawContent(canvas, 0f, 0f)
        if (settings.pageEdgeShadow) drawEdgeShade(canvas)
        if (!menuVisible && (settings.showHeader || settings.showFooter)) drawFooter(canvas)
        if (selectionActive) drawSelection(canvas)
    }

    private fun drawEdgeShade(canvas: Canvas) {
        // 宽度对齐左边距：超过内容区左边界会压暗正文开头的字。
        // 铺满全高，否则上下留出生硬的截断边，看起来像色块而非纸张弯折。
        val shadeWidth = contentRect.left.coerceIn(0f, 28f * density)
        if (shadeWidth < 1f) return
        if (edgePaint.shader == null || edgeShaderHeight != height || edgeShaderWidth != shadeWidth) {
            val dark = if (theme.isDark) 0x50000000 else 0x2A000000
            edgePaint.shader = LinearGradient(
                0f, 0f, shadeWidth, 0f,
                intArrayOf(dark, 0x00000000),
                null,
                Shader.TileMode.CLAMP
            )
            edgeShaderHeight = height
            edgeShaderWidth = shadeWidth
        }
        canvas.drawRect(0f, 0f, shadeWidth, height.toFloat(), edgePaint)
    }

    private fun drawContent(canvas: Canvas, dx: Float, dy: Float) {
        val layout = chapterLayout ?: return
        canvas.save()
        canvas.translate(dx, dy)
        canvas.clipRect(contentRect)
        if (scrollMode) {
            // 上一章、当前章、下一章拼成一条连续的滚动带：坐标原点取当前章顶部，
            // 上一章占 [-aboveH, 0)，下一章从 curH 开始，所以跨章时内容自然划过而不是跳。
            val curH = layout.layout.height
            val aboveH = aboveLayout?.layout?.height ?: 0
            canvas.translate(contentRect.left, contentRect.top)
            drawSegment(canvas, aboveLayout, chapterIndex - 1, -scrollY - aboveH)
            drawSegment(canvas, layout, chapterIndex, -scrollY)
            drawSegment(canvas, belowLayout, chapterIndex + 1, curH - scrollY)
            canvas.restore()
            return
        }
        val page = layout.pages.getOrNull(pageIndex) ?: return canvas.restore()
        val pageBottomInView = contentRect.top + (page.bottom - page.top)
        canvas.clipRect(
            contentRect.left,
            contentRect.top,
            contentRect.right,
            min(pageBottomInView, contentRect.bottom)
        )
        canvas.translate(contentRect.left, contentRect.top - page.top)
        drawMarks(canvas, layout, chapterIndex)
        layout.layout.draw(canvas)
        canvas.restore()
    }

    /** 画一章：dy 是该章顶部相对内容区顶部的偏移（负数=在上方） */
    private fun drawSegment(canvas: Canvas, seg: ChapterLayout?, idx: Int, dy: Float) {
        if (seg == null) return
        if (dy >= contentRect.height() || dy + seg.layout.height <= 0f) return
        canvas.save()
        canvas.translate(0f, dy)
        drawMarks(canvas, seg, idx)
        seg.layout.draw(canvas)
        canvas.restore()
    }

    /**
     * 朗读底色按「行」画，不用 getSelectionPath：
     * 段末插入的间距空行会让 layoutOffset(end) 越过段界，把下一段的开头一起染上。
     * 按行取 lineLeft..lineRight 则天然止于目标行。
     */
    private fun drawSpeakingBand(canvas: Canvas, layout: ChapterLayout) {
        val text = layout.layout
        if (text.lineCount == 0) return
        val s = layout.layoutOffset(speakStart)
        val e = layout.layoutOffset((speakEnd - 1).coerceAtLeast(speakStart))
        if (e < s) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (theme.isDark) 0x4482B1FF else 0x332F6FEB
        }
        val first = text.getLineForOffset(s)
        val last = text.getLineForOffset(e)
        for (line in first..last) {
            canvas.drawRect(
                text.getLineLeft(line),
                text.getLineTop(line).toFloat(),
                text.getLineRight(line),
                text.getLineBottom(line).toFloat(),
                paint
            )
        }
    }

    private fun drawMarks(canvas: Canvas, layout: ChapterLayout, chapterIdx: Int) {
        val path = Path()
        // 朗读中的句子：底色带。先画，让划线/搜索命中仍压在上面
        if (chapterIdx == speakChapter && speakEnd > speakStart) {
            drawSpeakingBand(canvas, layout)
        }
        for (h in highlights) {
            if (h.chapterIndex != chapterIdx) continue
            val s = layout.layoutOffset(h.start)
            val e = layout.layoutOffset(h.end)
            if (e <= s) continue
            path.reset()
            layout.layout.getSelectionPath(s, e, path)
            val base = Themes.highlightColors.getOrElse(h.color) { Themes.highlightColors[0] }
            val color = if (theme.isDark) (base and 0x00FFFFFF) or 0x40000000 else base
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            canvas.drawPath(path, p)
        }
        for (hit in searchHits) {
            if (hit.chapterIndex != chapterIdx) continue
            val s = layout.layoutOffset(hit.start)
            val e = layout.layoutOffset(hit.end)
            if (e <= s) continue
            path.reset()
            layout.layout.getSelectionPath(s, e, path)
            val isActive = activeSearch != null && activeSearch!!.chapterIndex == hit.chapterIndex &&
                activeSearch!!.start == hit.start && activeSearch!!.end == hit.end
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isActive) 0x99FFB74D.toInt() else 0x55FFE082
            }
            canvas.drawPath(path, p)
        }
    }

    private fun drawTurn(canvas: Canvas) {
        val old = oldBitmap ?: return
        val f = turnFraction
        val w = width.toFloat()
        when (settings.pageTurn) {
            "slide" -> {
                if (turnDir > 0) {
                    canvas.save(); canvas.translate((1f - f) * w, 0f); drawContent(canvas, 0f, 0f); canvas.restore()
                    canvas.save(); canvas.translate(-f * w, 0f); canvas.drawBitmap(old, 0f, 0f, null); canvas.restore()
                } else {
                    canvas.save(); canvas.translate(f * w, 0f); canvas.drawBitmap(old, 0f, 0f, null); canvas.restore()
                    canvas.save(); canvas.translate(-(1f - f) * w, 0f); drawContent(canvas, 0f, 0f); canvas.restore()
                }
            }
            "cover" -> {
                if (turnDir > 0) {
                    drawContent(canvas, 0f, 0f)
                    canvas.save(); canvas.translate(-f * w, 0f); canvas.drawBitmap(old, 0f, 0f, null); canvas.restore()
                    drawEdgeShadow(canvas, w - f * w, f)
                } else {
                    canvas.drawBitmap(old, 0f, 0f, null)
                    canvas.save(); canvas.translate(-(1f - f) * w, 0f); drawContent(canvas, 0f, 0f); canvas.restore()
                    drawEdgeShadow(canvas, (1f - f) * w, 1f - f)
                }
            }
            else -> {
                // 仿真：3D 翻页
                if (turnDir > 0) {
                    drawContent(canvas, 0f, 0f)
                    drawRotatedPage(canvas, old, -f * 82f, pivotAtRight = true)
                    drawEdgeShadow(canvas, w * (1f - f * 0.15f), f * 0.7f)
                } else {
                    drawContent(canvas, 0f, 0f)
                    drawRotatedPage(canvas, old, f * 82f, pivotAtRight = false)
                    drawEdgeShadow(canvas, w * f * 0.9f, (1f - f) * 0.7f)
                }
            }
        }
    }

    private fun drawRotatedPage(canvas: Canvas, bmp: Bitmap, angle: Float, pivotAtRight: Boolean) {
        val camera = Camera()
        val matrix = Matrix()
        val pivotX = if (pivotAtRight) width.toFloat() else 0f
        val pivotY = height / 2f
        camera.save()
        camera.translate(0f, 0f, -6f * density)
        camera.rotateY(angle)
        camera.getMatrix(matrix)
        camera.restore()
        matrix.preTranslate(-pivotX, -pivotY)
        matrix.postTranslate(pivotX, pivotY)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        canvas.clipRect(contentRect)
        canvas.drawBitmap(bmp, matrix, p)
        canvas.restore()
    }


    private fun drawEdgeShadow(canvas: Canvas, x: Float, alpha: Float) {
        if (alpha <= 0f) return
        val widthPx = 26f * density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            x, 0f, x + widthPx, 0f,
            intArrayOf(0x44000000, 0x00000000),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        canvas.drawRect(x, contentRect.top, x + widthPx, contentRect.bottom, paint)
    }

    private fun drawFooter(canvas: Canvas) {
        footerPaint.alpha = 150
        if (settings.showHeader) {
            // 页眉跟着「视口顶部所在章」走：滚动跨章换布局的瞬间两者可能差一帧，
            // currentChapterTitle() 已按滚动坐标判断，不会再滞后一章。
            val title = currentChapterTitle()
            val topBaseline = contentRect.top - 6f * density
            val ellipsized = TextUtils.ellipsize(title, footerPaint, width - 2 * contentRect.left, TextUtils.TruncateAt.END)
            canvas.drawText(ellipsized, 0, ellipsized.length, contentRect.left, topBaseline, footerPaint)
        }
        if (!settings.showFooter) return

        val bottomBaseline = height - 10f * density
        val pct = if (settings.progressMode == "chapter") chapterPercent() else currentPercent()
        canvas.drawText(String.format(Locale.CHINA, "%.2f%%", pct * 100f), contentRect.left, bottomBaseline, footerPaint)

        val time = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date())
        val timeWidth = footerPaint.measureText(time)
        val timeX = width - contentRect.left - timeWidth
        canvas.drawText(time, timeX, bottomBaseline, footerPaint)
        drawBattery(canvas, timeX - 28f * density, bottomBaseline - 8f * density)
    }

    private fun drawBattery(canvas: Canvas, x: Float, y: Float) {
        val w = 17f * density
        val h = 8f * density
        batteryPaint.color = theme.text
        batteryPaint.alpha = 150
        batteryFill.color = theme.text
        batteryFill.alpha = 150
        val r = RectF(x, y, x + w, y + h)
        canvas.drawRoundRect(r, 2f * density, 2f * density, batteryPaint)
        canvas.drawRect(x + w, y + h * 0.3f, x + w + 2f * density, y + h * 0.7f, batteryFill)
        val level = if (batteryLevel >= 0 && batteryScale > 0) batteryLevel.toFloat() / batteryScale else 1f
        val inset = 1.6f * density
        val fw = (w - inset * 2) * level.coerceIn(0f, 1f)
        if (fw > 0f) {
            canvas.drawRect(x + inset, y + inset, x + inset + fw, y + h - inset, batteryFill)
        }
    }

    private fun drawSelection(canvas: Canvas) {
        val layout = chapterLayout ?: return
        if (selStart < 0 || selEnd <= selStart) return
        val s = layout.layoutOffset(selStart)
        val e = layout.layoutOffset(selEnd)
        val path = Path()
        layout.layout.getSelectionPath(s, e, path)
        canvas.save()
        canvas.clipRect(contentRect)
        canvas.translate(contentRect.left, contentRect.top - currentPageTop())
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x553F6B58
        })
        canvas.restore()

        val accent = 0xFF3F6B58.toInt()
        val startLine = layout.layout.getLineForOffset(s)
        val endLine = layout.layout.getLineForOffset(e)
        android.util.Log.d("QY-SEL", "draw s=$s e=$e lines=$startLine/$endLine x=${layout.layout.getPrimaryHorizontal(s)}/${layout.layout.getPrimaryHorizontal(e)} sel=$selStart/$selEnd")
        val sx = contentRect.left + layout.layout.getPrimaryHorizontal(s)
        val sy = contentRect.top - currentPageTop() + layout.layout.getLineBottom(startLine)
        val ex = contentRect.left + layout.layout.getPrimaryHorizontal(e)
        val ey = contentRect.top - currentPageTop() + layout.layout.getLineBottom(endLine)
        drawHandle(canvas, sx, sy, accent)
        drawHandle(canvas, ex, ey, accent)
    }

    private fun drawHandle(canvas: Canvas, x: Float, y: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawCircle(x, y, 7f * density, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x, y, 2.6f * density, paint)
    }

    private fun currentPageTop(): Int {
        val layout = chapterLayout ?: return 0
        return if (scrollMode) scrollY.toInt() else layout.pages.getOrNull(pageIndex)?.top ?: 0
    }

    private fun buildSelectionInfo(): SelectionInfo? {
        val layout = chapterLayout ?: return null
        if (selStart < 0 || selEnd <= selStart) return null
        val text = layout.body.substring(selStart, selEnd).trim()
        if (text.isBlank()) return null
        val s = layout.layoutOffset(selStart)
        val line = layout.layout.getLineForOffset(s)
        val x = contentRect.left + layout.layout.getPrimaryHorizontal(s)
        val top = contentRect.top - currentPageTop() + layout.layout.getLineTop(line)
        val bottom = contentRect.top - currentPageTop() + layout.layout.getLineBottom(line)
        return SelectionInfo(text, chapterIndex, selStart, selEnd, RectF(x, top, x + 1f, bottom))
    }

    private fun notifySelection() {
        callback?.onSelection(buildSelectionInfo())
    }

    private fun selectAt(x: Float, y: Float) {
        val layout = chapterLayout ?: return
        val ly = y - contentRect.top + currentPageTop()
        val line = layout.layout.getLineForVertical(ly.toInt().coerceAtLeast(0))
        val lx = (x - contentRect.left).coerceAtLeast(0f)
        val lo = layout.layout.getOffsetForHorizontal(line, lx)
        if (lo < layout.titlePrefixLength) return
        var offset = layout.bodyOffset(lo)
        if (offset >= layout.body.length) offset = (layout.body.length - 1).coerceAtLeast(0)
        // clamp to visible page
        val page = if (scrollMode) {
            val topLine = layout.layout.getLineForVertical(scrollY.toInt().coerceAtLeast(0))
            val bottomLine = layout.layout.getLineForVertical((scrollY + pageHeight).toInt())
            val s = layout.bodyOffset(layout.layout.getLineStart(topLine))
            val e = layout.bodyOffset(layout.layout.getLineEnd(bottomLine))
            s to e
        } else {
            val p = layout.pages.getOrNull(pageIndex) ?: return
            p.startOffset to p.endOffset
        }
        if (page.second <= page.first) return
        val a = snapStart(layout.body, offset.coerceIn(page.first, page.second - 1), page.first)
        val b = snapEnd(layout.body, offset.coerceIn(page.first, page.second - 1), page.second)
        selStart = a
        selEnd = max(a + 1, b)
        android.util.Log.d("QY-SEL", "select offset=$offset a=$a b=$b text=${layout.body.substring(a, max(a + 1, b))}")
        selectionActive = true
        handleDrag = 0
        notifySelection()
        invalidate()
    }

    private fun snapStart(body: String, offset: Int, limit: Int): Int {
        var i = offset.coerceIn(limit, body.length - 1)
        while (i > limit) {
            val c = body[i - 1]
            if (c == '\n' || c == '。' || c == '！' || c == '？' || c == '；' || c == '!' || c == '?' || c == ';') break
            i--
        }
        while (i < body.length && body[i].isWhitespace()) i++
        return i.coerceAtMost(body.length - 1).coerceAtLeast(limit)
    }

    private fun snapEnd(body: String, offset: Int, limit: Int): Int {
        var i = offset.coerceIn(0, body.length - 1)
        while (i < limit && i < body.length) {
            val c = body[i]
            if (c == '\n' || c == '。' || c == '！' || c == '？' || c == '；' || c == '!' || c == '?' || c == ';') {
                i++
                if (i < body.length && (body[i] == '”' || body[i] == '」' || body[i] == '’' || body[i] == '"')) i++
                break
            }
            i++
        }
        return i.coerceAtMost(limit).coerceAtLeast(offset + 1)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (turning) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scroller.forceFinished(true)
                flinging = false
                callback?.onUserInteraction()
                downX = event.x; downY = event.y
                lastX = event.x; lastY = event.y
                downAt = SystemClock.uptimeMillis()
                dragging = false; horizontalDrag = false; longPressFired = false
                velocityTracker.clear()
                velocityTracker.addMovement(event)
                if (selectionActive) {
                    val h = hitHandle(event.x, event.y)
                    if (h != 0) {
                        handleDrag = h
                        handler.removeCallbacks(longPress)
                        return true
                    }
                }
                handler.postDelayed(longPress, 430)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker.addMovement(event)
                val dx = event.x - downX
                val dy = event.y - downY
                if (handleDrag != 0) {
                    updateSelectionHandle(event.x, event.y)
                    return true
                }
                if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    dragging = true
                    handler.removeCallbacks(longPress)
                    if (abs(dx) > abs(dy)) horizontalDrag = true
                }
                if (dragging && scrollMode && !horizontalDrag) {
                    val delta = lastY - event.y
                    scrollY = (scrollY + delta).coerceIn(scrollLo(), scrollHi())
                    lastY = event.y
                    lastX = event.x
                    // 越过章节边界就地换章：只移动引用，画面连续，不会跳
                    if (delta > 0.5f) normalizeScroll(1) else if (delta < -0.5f) normalizeScroll(-1)
                    ensureNeighbors()
                    invalidate()
                    notifyProgress(false)
                    return true
                }
                lastX = event.x
                lastY = event.y
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                velocityTracker.addMovement(event)
                val dx = event.x - downX
                val dt = SystemClock.uptimeMillis() - downAt
                val wasDragging = dragging
                dragging = false
                if (handleDrag != 0) {
                    handleDrag = 0
                    notifySelection()
                    return true
                }
                if (longPressFired) {
                    return true
                }
                if (selectionActive) {
                    val offset = offsetAt(event.x, event.y)
                    if (offset == null || offset < selStart || offset >= selEnd) {
                        clearSelection()
                    }
                    return true
                }
                if (scrollMode) {
                    if (wasDragging) {
                        // 必须先 compute，否则 yVelocity 恒为 0，惯性永远不触发
                        velocityTracker.computeCurrentVelocity(1000)
                        val vy = velocityTracker.yVelocity
                        if (abs(vy) > 600f) {
                            flinging = true
                            flingDir = if (vy < 0f) 1 else -1
                            scroller.fling(
                                0, scrollY.toInt(), 0, (-vy).toInt(), 0, 0,
                                contentLo().toInt(), forwardLimit().toInt()
                            )
                            postInvalidateOnAnimation()
                        } else {
                            snapBackOverscroll()
                            notifyProgress(true)
                        }
                    } else if (dt < 400) {
                        val hit = hitHighlight(event.x, event.y)
                        if (hit != null) { callback?.onHighlightClick(hit); return true }
                        // 滚动模式下点击只开菜单，左右热区不翻页。开启「点击左侧进入下一页」后
                        // 让左侧热区直接翻到下一章，避免拇指够不到右侧时无法前进。
                        val zone = event.x / width
                        if (settings.leftTapNext && zone < 0.32f) {
                            if (chapterIndex + 1 < chapters.size) {
                                goChapter(chapterIndex + 1, 0, animate = false)
                            } else {
                                callback?.onMessage("已经是最后一章")
                            }
                            return true
                        }
                        callback?.onTapCenter()
                    }
                    return true
                }
                if (wasDragging && horizontalDrag) {
                    if (dx < -52f * density) turn(+1, animate = true)
                    else if (dx > 52f * density) turn(-1, animate = true)
                    return true
                }
                if (dt > 600) return true
                val hit = hitHighlight(event.x, event.y)
                if (hit != null) {
                    callback?.onHighlightClick(hit)
                    return true
                }
                if (menuVisible) {
                    callback?.onTapCenter()
                    return true
                }
                val zone = event.x / width
                // 「点击屏幕左侧进入下一页」：开启后左侧热区也翻下一页，
                // 适合单手拇指操作——iReader 同名设置只翻页模式支持
                when {
                    zone < 0.32f -> turn(if (settings.leftTapNext) 1 else -1, animate = true)
                    zone > 0.68f -> turn(+1, animate = true)
                    else -> callback?.onTapCenter()
                }
                return true
            }
        }
        return true
    }

    private fun offsetAt(x: Float, y: Float): Int? {
        val layout = chapterLayout ?: return null
        val ly = y - contentRect.top + currentPageTop()
        val line = layout.layout.getLineForVertical(ly.toInt().coerceAtLeast(0))
        val lx = (x - contentRect.left).coerceAtLeast(0f)
        val lo = layout.layout.getOffsetForHorizontal(line, lx)
        if (lo < layout.titlePrefixLength) return 0
        return layout.bodyOffset(lo)
    }

    private fun hitHighlight(x: Float, y: Float): Highlight? {
        val offset = offsetAt(x, y) ?: return null
        return highlights.firstOrNull { it.chapterIndex == chapterIndex && offset >= it.start && offset < it.end }
    }

    private fun hitHandle(x: Float, y: Float): Int {
        val layout = chapterLayout ?: return 0
        if (selStart < 0 || selEnd <= selStart) return 0
        val s = layout.layoutOffset(selStart)
        val e = layout.layoutOffset(selEnd)
        val sl = layout.layout.getLineForOffset(s)
        val el = layout.layout.getLineForOffset(e)
        val sx = contentRect.left + layout.layout.getPrimaryHorizontal(s)
        val sy = contentRect.top - currentPageTop() + layout.layout.getLineBottom(sl)
        val ex = contentRect.left + layout.layout.getPrimaryHorizontal(e)
        val ey = contentRect.top - currentPageTop() + layout.layout.getLineBottom(el)
        val r = 30f * density
        return when {
            abs(x - sx) < r && abs(y - sy) < r -> 1
            abs(x - ex) < r && abs(y - ey) < r -> 2
            else -> 0
        }
    }

    private fun updateSelectionHandle(x: Float, y: Float) {
        val layout = chapterLayout ?: return
        val ly = y - contentRect.top + currentPageTop()
        val line = layout.layout.getLineForVertical(ly.toInt().coerceAtLeast(0))
        val lx = (x - contentRect.left).coerceAtLeast(0f)
        val lo = layout.layout.getOffsetForHorizontal(line, lx)
        val offset = layout.bodyOffset(lo)
        val pageStart = if (scrollMode) {
            val topLine = layout.layout.getLineForVertical(scrollY.toInt().coerceAtLeast(0))
            layout.bodyOffset(layout.layout.getLineStart(topLine))
        } else {
            layout.pages.getOrNull(pageIndex)?.startOffset ?: 0
        }
        val pageEnd = if (scrollMode) {
            val bottomLine = layout.layout.getLineForVertical((scrollY + pageHeight).toInt())
            layout.bodyOffset(layout.layout.getLineEnd(bottomLine))
        } else {
            layout.pages.getOrNull(pageIndex)?.endOffset ?: layout.body.length
        }
        if (handleDrag == 1) {
            selStart = offset.coerceIn(pageStart, (selEnd - 1).coerceAtLeast(pageStart))
        } else if (handleDrag == 2) {
            selEnd = offset.coerceIn((selStart + 1).coerceAtLeast(pageStart + 1), pageEnd)
        }
        notifySelection()
        invalidate()
    }

    private fun smoothScrollBy(dy: Int) {
        val target = (scrollY.toInt() + dy).coerceIn(contentLo().toInt(), forwardLimit().toInt())
        if (target == scrollY.toInt()) return
        flinging = true
        flingDir = if (dy >= 0) 1 else -1
        scroller.startScroll(0, scrollY.toInt(), 0, target - scrollY.toInt(), 240)
        postInvalidateOnAnimation()
    }

    /** 首/末章拖出边界的橡皮筋回弹 */
    private fun snapBackOverscroll() {
        val target = scrollY.coerceIn(contentLo(), contentHi())
        if (abs(target - scrollY) < 0.5f) return
        flinging = true
        flingDir = 0
        scroller.startScroll(0, scrollY.toInt(), 0, (target - scrollY).toInt(), 200)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollY = scroller.currY.toFloat().coerceIn(scrollLo(), scrollHi())
            invalidate()
            notifyProgress(false)
            return
        }
        if (!flinging) return
        // 惯性/动画结束后再归位：动画过程中换章会打乱 Scroller 的坐标系
        flinging = false
        normalizeScroll(flingDir)
        ensureNeighbors()
        invalidate()
    }

    private fun notifyProgress(force: Boolean) {
        // 首帧测量完成前 chapterLayout 为空，此时的 currentCharOffset() 恒为 0。
        // 绝不能把这个假 0 报给 Compose，否则恢复阅读时保存的精确位置会被覆盖回章首。
        if (chapterLayout == null) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastNotify < 180) return
        lastNotify = now
        val p = currentPercent()
        val ch = if (scrollMode) viewportAnchor()?.first ?: chapterIndex else chapterIndex
        callback?.onProgress(
            ch,
            currentCharOffset(),
            p,
            chapterPercent(),
            if (scrollMode) 0 else pageIndex + 1,
            if (scrollMode) 1 else currentPageCount()
        )
    }

    private fun updateClock() {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        bm?.let {
            val level = it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (level in 0..100) { batteryLevel = level; batteryScale = 100 }
        }
        if (batteryLevel < 0) {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                batteryLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                batteryScale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            }
        }
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clockRunnable = object : Runnable {
            override fun run() {
                updateClock()
                handler.postDelayed(this, 60_000)
            }
        }.also { handler.post(it) }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(longPress)
        clockRunnable?.let { handler.removeCallbacks(it) }
        animator?.cancel()
        oldBitmap?.recycle()
        oldBitmap = null
        velocityTracker.recycle()
        super.onDetachedFromWindow()
    }

    fun pause() {
        animator?.cancel()
        oldBitmap?.recycle()
        oldBitmap = null
        turning = false
    }
}
