package com.qingye.reader.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import com.qingye.reader.MainActivity
import com.qingye.reader.data.Book
import com.qingye.reader.data.BookTextSource
import com.qingye.reader.data.Bookmark
import com.qingye.reader.data.Chapter
import com.qingye.reader.data.ChapterSplitter
import com.qingye.reader.data.Highlight
import com.qingye.reader.data.ReaderSettings
import com.qingye.reader.data.ReaderTheme
import com.qingye.reader.data.Themes
import com.qingye.reader.reader.ReadAloudBus
import com.qingye.reader.reader.ReadAloudService
import com.qingye.reader.reader.SherpaTtsEngine
import com.qingye.reader.reader.SystemTtsEngine
import com.qingye.reader.reader.TtsEngine
import com.qingye.reader.reader.ReaderView
import com.qingye.reader.reader.SearchHit
import com.qingye.reader.reader.SelectionInfo
import com.qingye.reader.ui.C
import com.qingye.reader.ui.ImmersiveMode
import com.qingye.reader.ui.LocalLibrary
import com.qingye.reader.ui.LocalPrefs
import com.qingye.reader.ui.LocalSettings
import com.qingye.reader.ui.SystemBars
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

private data class ReaderContent(
    val source: BookTextSource,
    val chapters: List<Chapter>,
    val initialChapter: Int,
    val initialOffset: Int,
    val migrated: Boolean = false,
    val cleaned: ChapterSplitter.CleanedChapters? = null
)

private data class ReaderProgress(
    val chapter: Int = 0,
    val offset: Int = 0,
    val percent: Float = 0f,
    val chapterPercent: Float = 0f,
    val page: Int = 1,
    val pages: Int = 1
)

@Composable
fun ReaderScreen(nav: NavController, bookId: String) {
    val library = LocalLibrary.current
    val book = library.bookById(bookId)
    if (book == null) {
        MissingBook(nav)
        return
    }
    ReaderLoader(nav, book)
}

@Composable
private fun MissingBook(nav: NavController) {
    SystemBars(lightStatus = true, statusColor = C.Bg)
    Column(
        Modifier.fillMaxSize().background(C.Bg),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("这本书已经不在书架里了", fontSize = 15.sp, color = C.Ink2)
        Spacer(Modifier.height(16.dp))
        Text("返回书架", fontSize = 13.sp, color = C.Brand, modifier = Modifier.clickable { nav.popBackStack() })
    }
}

@Composable
private fun ReaderLoader(nav: NavController, book: Book) {
    val library = LocalLibrary.current
    val theme = Themes.resolve(LocalSettings.current.settings)
    var content by remember(book.id) { mutableStateOf<ReaderContent?>(null) }
    LaunchedEffect(book.id) {
        val loaded = withContext(Dispatchers.IO) {
            val cached = library.loadChapters(book.id)
            if (cached.isEmpty()) {
                val text = library.readText(book)
                val split = ChapterSplitter.split(text, book.title)
                library.saveChapters(book.id, split)
                ReaderContent(
                    source = BookTextSource.fromMemory(text, split),
                    chapters = split,
                    initialChapter = book.progressChapter,
                    initialOffset = book.progressChar
                )
            } else {
                val cleaned = ChapterSplitter.cleanCached(cached, book.progressChapter, book.progressChar)
                if (cleaned.changed) library.saveChapters(book.id, cleaned.chapters)
                ReaderContent(
                    source = BookTextSource.open(library.textFile(book), cleaned.chapters),
                    chapters = cleaned.chapters,
                    initialChapter = cleaned.progressChapter,
                    initialOffset = cleaned.progressChar,
                    migrated = cleaned.changed,
                    cleaned = if (cleaned.changed) cleaned else null
                )
            }
        }
        if (loaded.migrated && loaded.cleaned != null) {
            library.applyCleanedChapters(book.id, loaded.cleaned)
        }
        content = loaded
    }
    val c = content
    if (c == null) {
        SystemBars(lightStatus = !theme.isDark, statusColor = Color(theme.bg), lightNav = !theme.isDark, navColor = Color(theme.bg))
        Box(Modifier.fillMaxSize().background(Color(theme.bg)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.size(26.dp), color = Color(theme.accent), strokeWidth = 2.dp)
                Spacer(Modifier.height(14.dp))
                Text("正在展开这本书…", fontSize = 12.sp, color = Color(theme.text).copy(alpha = 0.55f))
            }
        }
        return
    }
    if (c.source.isEmpty) {
        SystemBars(lightStatus = !theme.isDark, statusColor = Color(theme.bg), lightNav = !theme.isDark, navColor = Color(theme.bg))
        Box(Modifier.fillMaxSize().background(Color(theme.bg)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("没有读到正文", fontSize = 15.sp, color = Color(theme.text))
                Spacer(Modifier.height(12.dp))
                Text("返回", fontSize = 13.sp, color = Color(theme.accent), modifier = Modifier.clickable { nav.popBackStack() })
            }
        }
        return
    }
    ReaderBody(nav, book, c, c.initialChapter, c.initialOffset)
}

@Composable
private fun ReaderBody(
    nav: NavController,
    book: Book,
    content: ReaderContent,
    initialChapter: Int,
    initialOffset: Int
) {
    val context = LocalContext.current
    val library = LocalLibrary.current
    val settingsStore = LocalSettings.current
    val prefs = LocalPrefs.current
    val settings = settingsStore.settings
    val theme = Themes.resolve(settings)
    ImmersiveMode(enabled = settings.fullscreen)
    val chapterPrefixes = remember(content.chapters) {
        val arr = IntArray(content.chapters.size)
        var sum = 0
        content.chapters.forEachIndexed { i, c -> arr[i] = sum; sum += c.length }
        arr
    }
    val totalBookChars = remember(content.chapters) {
        if (content.chapters.isEmpty()) 1 else chapterPrefixes.last() + content.chapters.last().length
    }

    fun percentOf(chapter: Int, offset: Int): Float {
        if (content.chapters.isEmpty() || totalBookChars <= 0) return 0f
        val c = chapter.coerceIn(0, content.chapters.lastIndex)
        val position = chapterPrefixes.getOrElse(c) { 0 } + offset.coerceAtLeast(0)
        return (position.toFloat() / totalBookChars).coerceIn(0f, 1f)
    }

    var reader by remember { mutableStateOf<ReaderView?>(null) }
    var progress by remember {
        mutableStateOf(
            ReaderProgress(
                chapter = initialChapter.coerceIn(0, content.chapters.lastIndex.coerceAtLeast(0)),
                offset = initialOffset,
                percent = percentOf(initialChapter, initialOffset),
                page = 1,
                pages = 1
            )
        )
    }
    var menuVisible by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(ReaderPanel.NONE) }
    var selection by remember { mutableStateOf<SelectionInfo?>(null) }
    var showColorPicker by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var tocTab by remember { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var searchHits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var activeSearchIndex by remember { mutableIntStateOf(0) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showMoreSettings by remember { mutableStateOf(false) }
    var showBookInfo by remember { mutableStateOf(false) }
    var activeHighlight by remember { mutableStateOf<Highlight?>(null) }
    var showHighlightSheet by remember { mutableStateOf(false) }
    var noteOpen by remember { mutableStateOf(false) }
    var noteEditing by remember { mutableStateOf<Highlight?>(null) }
    var noteQuote by remember { mutableStateOf("") }
    var noteValue by remember { mutableStateOf("") }
    var noteColor by remember { mutableIntStateOf(0) }
    var noteChapter by remember { mutableIntStateOf(0) }
    var noteStart by remember { mutableIntStateOf(0) }
    var noteEnd by remember { mutableIntStateOf(0) }
    var autoReading by remember { mutableStateOf(false) }
    var showRest by remember { mutableStateOf(false) }
    var restStart by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var restKey by remember { mutableIntStateOf(0) }
    var sliderValue by remember { mutableFloatStateOf(progress.percent) }
    var sliderDragging by remember { mutableStateOf(false) }
    var prevThemeSnapshot by remember { mutableStateOf<ReaderSettings?>(null) }

    val highlights = library.highlightsFor(book.id)
    val bookmarks = library.bookmarksFor(book.id)
    val currentHighlight = library.bookById(book.id) ?: book
    val latestProgress by rememberUpdatedState(progress)

    val tts: TtsEngine = remember(settings.ttsEngine) {
        if (settings.ttsEngine == "system") SystemTtsEngine(context.applicationContext)
        else SherpaTtsEngine(context.applicationContext)
    }
    // Android 13+ 通知栏要用户授权；没有通知也能播，只是看不到控制条
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    var ttsChapter by remember { mutableIntStateOf(progress.chapter) }
    var ttsOffset by remember { mutableIntStateOf(progress.offset) }
    // 句子 → body 偏移靠游标：引擎是顺序念的，indexOf 从上句结束处开始找，均摊 O(n)
    var speakBody by remember { mutableStateOf("") }
    var speakCursor by remember { mutableIntStateOf(0) }
    var sleepMinutes by remember { mutableIntStateOf(0) }

    /** 暂停：停合成但保留高亮，恢复时从当前句接着念；通知栏留着，能从锁屏继续 */
    fun pauseTts() {
        tts.stop()
        ReadAloudBus.playing = false
        ReadAloudService.update(context)
    }

    /** 停止：高亮、定时、前台服务一起清掉 */
    fun stopTts() {
        tts.stop()
        reader?.clearSpeaking()
        sleepMinutes = 0
        ReadAloudBus.playing = false
        ReadAloudService.stop(context)
    }

    fun speakFrom(chapter: Int, offset: Int) {
        if (chapter !in content.chapters.indices) return
        // 文本源必须是排版用的那份 body：字符偏移、段间距空行、高亮才对得上
        reader?.goToChapter(chapter, offset)
        val body = reader?.chapterBody() ?: return
        val start = offset.coerceIn(0, body.length)
        if (body.substring(start).isBlank()) {
            if (chapter + 1 < content.chapters.size) speakFrom(chapter + 1, 0)
            return
        }
        ttsChapter = chapter
        ttsOffset = start
        speakBody = body
        speakCursor = start
        tts.setSpeed(settingsStore.settings.ttsSpeed)
        // 服务靠这份状态画通知；跨章续读也会走到这里，标题跟着换
        ReadAloudBus.playing = true
        ReadAloudBus.title = book.title
        ReadAloudBus.subtitle = content.chapters.getOrNull(chapter)?.title ?: ""
        ReadAloudService.start(context)
        tts.speak(body.substring(start))
    }

    /** 从暂停处继续：通知栏 / 锁屏 / 耳机键都走这里 */
    fun resumeTts() {
        if (tts.playing) return
        tts.init()
        speakFrom(ttsChapter, ttsOffset)
    }

    fun startTtsFromHere() {
        if (tts.error != null) {
            Toast.makeText(context, tts.error ?: "语音不可用", Toast.LENGTH_LONG).show()
            tts.init()
            return
        }
        panel = ReaderPanel.TTS
        ensureNotificationPermission()
        tts.init()
        if (tts.playing) return          // 已在读：只把面板调出来，不打断
        // 从「现在看的这页」开始听。只有暂停在同一章时才接着刚才那句——
        // 否则用户已经翻到别的章节了，再跳回去会莫名其妙。
        val resumeHere = ttsChapter == progress.chapter
        speakFrom(progress.chapter, if (resumeHere) ttsOffset else progress.offset)
    }

    // 通知栏 / 锁屏 / 耳机键的遥控：动作回到本页执行，播放仍由本页驱动。
    // 之所以不在服务里合成：引擎持有 AudioTrack 与协程，搬到 Service 要重写整条链路，
    // 而前台服务已经足够让进程活过锁屏。
    DisposableEffect(tts) {
        tts.onSentence = { sentence ->
            val body = speakBody
            if (sentence.isNotBlank() && body.isNotEmpty()) {
                val from = speakCursor.coerceIn(0, body.length)
                var idx = body.indexOf(sentence, from)
                if (idx < 0) idx = body.indexOf(sentence)   // 兜底：引擎归一化过标点时从头找
                if (idx >= 0) {
                    val end = idx + sentence.length
                    speakCursor = end
                    ttsOffset = idx
                    // 高亮 + 跟随都在 ReaderView 内完成，进度经 onProgress 回写
                    reader?.followSpeaking(ttsChapter, idx, end)
                }
            }
        }
        tts.onFinished = {
            reader?.clearSpeaking()
            val next = ttsChapter + 1
            if (next < content.chapters.size) {
                speakFrom(next, 0)
            } else {
                stopTts()
                Toast.makeText(context, "已经读到最后一章了", Toast.LENGTH_SHORT).show()
            }
        }
        ReadAloudBus.onPlay = { resumeTts() }
        ReadAloudBus.onPause = { pauseTts() }
        ReadAloudBus.onStop = { stopTts() }
        ReadAloudBus.onNext = { if (ttsChapter + 1 < content.chapters.size) speakFrom(ttsChapter + 1, 0) }
        ReadAloudBus.onPrev = { if (ttsChapter > 0) speakFrom(ttsChapter - 1, 0) }
        onDispose {
            tts.onSentence = null
            tts.onFinished = null
            ReadAloudBus.clearActions()
            ReadAloudService.stop(context)
            tts.release()
        }
    }

    // 兜底同步：换引擎、出错、读完最后一章等不经过 speakFrom 的状态变化
    val ttsPlaying = tts.playing
    LaunchedEffect(ttsPlaying) {
        ReadAloudBus.playing = ttsPlaying
        if (ttsPlaying) ReadAloudService.start(context) else ReadAloudService.update(context)
    }

    val highlightsState by rememberUpdatedState(highlights)
    val bookmarksState by rememberUpdatedState(bookmarks)
    val searchHitsState by rememberUpdatedState(searchHits)

    val config = LocalConfiguration.current
    val screenWidthPx = with(LocalDensity.current) { config.screenWidthDp.dp.toPx() }
    val screenHeightPx = with(LocalDensity.current) { config.screenHeightDp.dp.toPx() }
    val activity = remember(context) { context.findActivity() }
    val screenOffMinutesState by rememberUpdatedState(settings.screenOffMinutes)
    val screenOffHandler = remember { Handler(Looper.getMainLooper()) }
    val releaseScreenOn = remember(activity) {
        Runnable { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val resetScreenOffTimer = remember(activity, screenOffHandler, releaseScreenOn) {
        {
            screenOffHandler.removeCallbacks(releaseScreenOn)
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val minutes = screenOffMinutesState
            if (minutes > 0) {
                screenOffHandler.postDelayed(releaseScreenOn, minutes * 60_000L)
            }
        }
    }
    val volumeInterceptEnabled by rememberUpdatedState(
        settings.volumeKeys && !menuVisible && !showSearch && !showToc &&
            !showMoreSettings && !showOverflow && !showHighlightSheet && !noteOpen && !showRest
    )
    val readerState by rememberUpdatedState(reader)
    DisposableEffect(activity) {
        val mainActivity = activity as? MainActivity
        mainActivity?.volumeKeyHandler = { keyCode ->
            if (!volumeInterceptEnabled) {
                false
            } else {
                when (keyCode) {
                    KeyEvent.KEYCODE_VOLUME_UP -> {
                        readerState?.prevPage()
                        true
                    }
                    KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        readerState?.nextPage()
                        true
                    }
                    else -> false
                }
            }
        }
        onDispose {
            mainActivity?.volumeKeyHandler = null
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color(theme.bg))
    ) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            ReaderView(ctx).also { view ->
                view.setCallback(object : ReaderView.Callback {
                    override fun onTapCenter() {
                        if (autoReading) {
                            autoReading = false
                            return
                        }
                        if (menuVisible) {
                            menuVisible = false
                            panel = ReaderPanel.NONE
                        } else {
                            menuVisible = true
                        }
                    }

                    override fun onUserInteraction() {
                        resetScreenOffTimer()
                    }

                    override fun onProgress(chapter: Int, charOffset: Int, percent: Float, chapterPercent: Float, page: Int, pages: Int) {
                        val pct = percentOf(chapter, charOffset)
                        progress = ReaderProgress(chapter, charOffset, pct, chapterPercent, page, pages)
                        if (!sliderDragging) sliderValue = pct
                    }

                    override fun onSelection(info: SelectionInfo?) {
                        selection = info
                        showColorPicker = false
                        if (info != null) {
                            menuVisible = false
                            panel = ReaderPanel.NONE
                        }
                    }

                    override fun onHighlightClick(highlight: Highlight) {
                        activeHighlight = highlight
                        showHighlightSheet = true
                        menuVisible = false
                        panel = ReaderPanel.NONE
                    }

                    override fun onMessage(text: String) {
                        Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
                    }
                })
                view.load(
                    book = book,
                    textSource = content.source,
                    chapters = content.chapters,
                    initialChapter = initialChapter,
                    initialChar = initialOffset,
                    settings = settingsStore.settings,
                    theme = theme,
                    highlights = highlightsState,
                    bookmarks = bookmarksState
                )
                reader = view
            }
        },
        update = { view ->
            view.applySettings(settings, theme)
            view.setHighlights(highlightsState)
            view.setBookmarks(bookmarksState)
            view.setSearchHits(searchHitsState, searchHitsState.getOrNull(activeSearchIndex))
            view.setMenuVisible(menuVisible)
        }
    )

    if (settings.eyeProtection) {
        Box(Modifier.fillMaxSize().background(Color(0x1EFFB74D)))
    }

    // ---- chrome ----
    AnimatedVisibility(
        visible = menuVisible,
        enter = fadeIn() + slideInVertically { -it / 3 },
        exit = fadeOut() + slideOutVertically { -it / 3 },
        modifier = Modifier.align(Alignment.TopCenter)
    ) {
        TopBar(theme, fullscreen = settings.fullscreen, onBack = {
            saveProgress(library, book.id, latestProgress, percentOf(latestProgress.chapter, latestProgress.offset))
            library.flush()
            nav.popBackStack()
        }, onMore = { showOverflow = true })
    }

    AnimatedVisibility(
        visible = menuVisible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = Modifier.align(Alignment.BottomCenter)
    ) {
        BottomChrome(
            theme = theme,
            settings = settings,
            panel = panel,
            sliderValue = sliderValue,
            autoReading = autoReading,
            tts = tts,
            onChange = { new -> settingsStore.update { new } },
            chapterTitle = content.chapters.getOrNull(progress.chapter)?.title ?: "",
            onThemeId = { settingsStore.applyTheme(it) },
            onPanel = { next ->
                if (next == ReaderPanel.MORE_BG && panel != ReaderPanel.MORE_BG) {
                    prevThemeSnapshot = settings
                }
                panel = next
            },
            onNight = { settingsStore.toggleNight() },
            onToc = {
                showToc = true
                panel = ReaderPanel.NONE
                menuVisible = true
            },
            onSlider = { v, finished ->
                sliderDragging = !finished
                sliderValue = v
                if (finished) {
                    reader?.goToPercent(v)
                    sliderDragging = false
                }
            },
            onPrevChapter = { reader?.prevChapter() },
            onNextChapter = { reader?.nextChapter() },
            onAutoStart = {
                autoReading = true
                menuVisible = false
                panel = ReaderPanel.NONE
            },
            onAutoStop = { autoReading = false },
            onMoreSettings = {
                showMoreSettings = true
                panel = ReaderPanel.NONE
            },
            onTtsPlayPause = {
                when {
                    tts.error != null -> {
                        Toast.makeText(context, tts.error ?: "语音不可用", Toast.LENGTH_LONG).show()
                        tts.init()
                    }
                    tts.playing -> pauseTts()
                    else -> speakFrom(ttsChapter, ttsOffset)
                }
            },
            onTtsStop = { stopTts() },
            onBeforeEngineChange = { reader?.clearSpeaking() },
            onRestoreTheme = {
                val snap = prevThemeSnapshot
                if (snap != null) {
                    settingsStore.update {
                        it.copy(
                            themeId = snap.themeId,
                            lastLightThemeId = snap.lastLightThemeId,
                            customBg = snap.customBg,
                            customText = snap.customText
                        )
                    }
                } else {
                    settingsStore.update { it.copy(themeId = "green", customBg = null, customText = null) }
                }
            },
            sleepMinutes = sleepMinutes,
            onSetSleep = { sleepMinutes = it }
        )
    }

    // 听 button
    if (menuVisible && panel == ReaderPanel.NONE) {
        Box(
            Modifier.align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 152.dp)
                .size(48.dp).clip(CircleShape)
                .background(Color(theme.text).copy(alpha = 0.18f))
                .clickable {
                    menuVisible = true
                    startTtsFromHere()
                },
            contentAlignment = Alignment.Center
        ) {
            Text("听", fontSize = 17.sp, color = Color(theme.text).copy(alpha = 0.85f), fontWeight = FontWeight.Medium)
        }
    }

    if (autoReading) {
        AutoReadingChip(onStop = { autoReading = false }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp))
    }

    selection?.let { sel ->
        SelectionToolbar(
            anchor = sel.anchor,
            containerWidthPx = screenWidthPx,
            containerHeightPx = screenHeightPx,
            showColors = showColorPicker,
            onHighlight = { showColorPicker = !showColorPicker },
            onNote = {
                noteEditing = null
                noteQuote = sel.text
                noteValue = ""
                noteColor = 0
                noteChapter = sel.chapterIndex
                noteStart = sel.start
                noteEnd = sel.end
                noteOpen = true
            },
            onCopy = {
                reader?.copySelection()
                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
            },
            onShare = { shareText(context, sel.text, book.title) },
            onFix = {
                reader?.copySelection()
                Toast.makeText(context, "原文已复制，可反馈给书源", Toast.LENGTH_SHORT).show()
            },
            onPickColor = { color ->
                addHighlight(library, book.id, sel, color, content.chapters)
                reader?.clearSelection()
                selection = null
                showColorPicker = false
                Toast.makeText(context, "已添加划线", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showSearchBar && searchHits.isNotEmpty()) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = 12.dp)) {
            SearchNavBar(
                index = activeSearchIndex,
                total = searchHits.size,
                onPrev = {
                    activeSearchIndex = (activeSearchIndex - 1 + searchHits.size) % searchHits.size
                    searchHits.getOrNull(activeSearchIndex)?.let { h ->
                        reader?.goToChar(h.chapterIndex, h.start)
                        reader?.setSearchHits(searchHits, h)
                    }
                },
                onNext = {
                    activeSearchIndex = (activeSearchIndex + 1) % searchHits.size
                    searchHits.getOrNull(activeSearchIndex)?.let { h ->
                        reader?.goToChar(h.chapterIndex, h.start)
                        reader?.setSearchHits(searchHits, h)
                    }
                },
                onClose = {
                    showSearchBar = false
                    searchHits = emptyList()
                    activeSearchIndex = 0
                    reader?.clearSearchHits()
                }
            )
        }
    }

    }

    // ---- effects ----
    LaunchedEffect(book.id) { prefs.saveLastBook(book.id) }
    LaunchedEffect(progress.chapter, progress.offset) {
        delay(700)
        saveProgress(library, book.id, progress, percentOf(progress.chapter, progress.offset))
    }
    LaunchedEffect(settings.autoSpeed, autoReading) {
        while (autoReading) {
            delay(settings.autoSpeed * 1000L)
            if (autoReading) reader?.nextPage()
        }
    }
    LaunchedEffect(progress.percent) {
        if (autoReading && progress.percent >= 0.999f) autoReading = false
    }
    LaunchedEffect(menuVisible) {
        if (menuVisible && autoReading) autoReading = false
        if (!menuVisible) panel = ReaderPanel.NONE
    }
    LaunchedEffect(panel, tts) {
        // 面板收起不等于停止朗读：只有「停止」按钮和退出阅读页才停
        if (panel == ReaderPanel.TTS) tts.init()
    }
    LaunchedEffect(settings.ttsSpeed) { tts.setSpeed(settings.ttsSpeed) }

    // 定时关闭：选好就开始计时，到点只暂停（用户可能还想继续听）
    LaunchedEffect(sleepMinutes) {
        if (sleepMinutes <= 0) return@LaunchedEffect
        delay(sleepMinutes * 60_000L)
        if (tts.playing) pauseTts()
        sleepMinutes = 0
        Toast.makeText(context, "定时到，已暂停朗读", Toast.LENGTH_SHORT).show()
    }

    // reading time
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, book.id) {
        var startedAt = SystemClock.elapsedRealtime()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (startedAt > 0) {
                    val secs = (SystemClock.elapsedRealtime() - startedAt) / 1000
                    if (secs > 0) library.addReadingSeconds(book.id, secs)
                    startedAt = 0
                }
                library.setProgress(book.id, latestProgress.chapter, latestProgress.offset, latestProgress.percent)
                library.flush()
                // 以前这里 stopTts()，所以一锁屏朗读就断。现在交给前台服务保活：
                // 只有「停止」按钮、退出阅读页、从最近任务划掉应用才停。
            } else if (event == Lifecycle.Event.ON_START) {
                startedAt = SystemClock.elapsedRealtime()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            if (startedAt > 0) {
                val secs = (SystemClock.elapsedRealtime() - startedAt) / 1000
                if (secs > 0) library.addReadingSeconds(book.id, secs)
            }
            library.setProgress(book.id, latestProgress.chapter, latestProgress.offset, latestProgress.percent)
            library.flush()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 屏幕关闭时间：直接操作 Handler，避免每次触摸触发 Compose 整树重组
    LaunchedEffect(settings.screenOffMinutes, activity) {
        resetScreenOffTimer()
    }
    DisposableEffect(screenOffHandler, releaseScreenOn) {
        onDispose { screenOffHandler.removeCallbacks(releaseScreenOn) }
    }
    // 退出阅读页时务必解除常亮与亮度覆盖
    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { w ->
                w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val attrs = w.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                w.attributes = attrs
            }
        }
    }

    // brightness：仅在 LaunchedEffect 中更新，避免拖动滑块时先恢复系统亮度导致闪烁
    LaunchedEffect(settings.systemBrightness, settings.brightness) {
        val window = activity?.window ?: return@LaunchedEffect
        val attrs = window.attributes
        attrs.screenBrightness = if (settings.systemBrightness) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            val raw = settings.brightness.takeIf { it >= 0f } ?: 0.5f
            raw.coerceIn(0.02f, 1f)
        }
        window.attributes = attrs
    }

    // rest reminder
    LaunchedEffect(settings.restMinutes, restKey) {
        if (settings.restMinutes <= 0) return@LaunchedEffect
        while (true) {
            delay(30_000)
            if (SystemClock.elapsedRealtime() - restStart >= settings.restMinutes * 60_000L) {
                showRest = true
                break
            }
        }
    }

    BackHandler {
        when {
            showSearch -> showSearch = false
            showToc -> showToc = false
            showOverflow -> showOverflow = false
            showMoreSettings -> showMoreSettings = false
            showHighlightSheet -> showHighlightSheet = false
            noteOpen -> noteOpen = false
            showRest -> showRest = false
            panel == ReaderPanel.FONT || panel == ReaderPanel.SPACING || panel == ReaderPanel.PAGE_TURN ||
                panel == ReaderPanel.AUTO || panel == ReaderPanel.MORE_BG -> panel = ReaderPanel.SETTINGS
            panel != ReaderPanel.NONE -> panel = ReaderPanel.NONE
            menuVisible -> menuVisible = false
            else -> {
                saveProgress(library, book.id, latestProgress, percentOf(latestProgress.chapter, latestProgress.offset))
                library.flush()
                nav.popBackStack()
            }
        }
    }



    // ---- sheets and dialogs ----
    if (showToc) {
        TocSheet(
            theme = theme,
            bookTitle = book.title,
            chapters = content.chapters,
            currentChapter = progress.chapter,
            percent = progress.percent,
            highlights = highlights,
            bookmarks = bookmarks,
            initialTab = tocTab,
            onDismiss = { showToc = false },
            onJumpChapter = { idx ->
                showToc = false
                reader?.goToChapter(idx, 0)
                menuVisible = false
            },
            onJumpHighlight = { h ->
                showToc = false
                reader?.goToChar(h.chapterIndex, h.start)
                menuVisible = false
            },
            onJumpBookmark = { b ->
                showToc = false
                reader?.goToChar(b.chapterIndex, b.charOffset)
                menuVisible = false
            },
            onDeleteHighlight = { library.deleteHighlight(it.id) },
            onDeleteBookmark = { library.deleteBookmark(it.id) }
        )
    }

    if (showSearch) {
        ReaderSearchDialog(
            source = content.source,
            chapters = content.chapters,
            theme = theme,
            onDismiss = { showSearch = false },
            onPick = { hit, all ->
                showSearch = false
                searchHits = all
                activeSearchIndex = all.indexOfFirst { it.chapterIndex == hit.chapterIndex && it.start == hit.start }.coerceAtLeast(0)
                showSearchBar = true
                menuVisible = false
                reader?.goToChar(hit.chapterIndex, hit.start)
                reader?.setSearchHits(all, hit)
            }
        )
    }

    if (showOverflow) {
        val isBookmarked = bookmarks.any { it.chapterIndex == progress.chapter && abs(it.charOffset - progress.offset) < 60 }
        fun addBookmark() {
            val exists = bookmarks.any { it.chapterIndex == progress.chapter && abs(it.charOffset - progress.offset) < 60 }
            if (exists) {
                Toast.makeText(context, "书签已存在", Toast.LENGTH_SHORT).show()
                return
            }
            val snippet = reader?.currentSnippet() ?: ""
            library.addBookmark(
                Bookmark(
                    id = UUID.randomUUID().toString(),
                    bookId = book.id,
                    chapterIndex = progress.chapter,
                    charOffset = progress.offset,
                    percent = progress.percent,
                    chapterTitle = content.chapters.getOrNull(progress.chapter)?.title ?: "",
                    snippet = snippet.take(80),
                    createdAt = System.currentTimeMillis()
                )
            )
            Toast.makeText(context, "书签添加成功", Toast.LENGTH_SHORT).show()
        }
        ReaderOverflowSheet(
            isBookmarked = isBookmarked,
            theme = theme,
            onDismiss = { showOverflow = false },
            onBookmark = { showOverflow = false; addBookmark() },
            onSearch = { showOverflow = false; showSearch = true },
            onShare = { showOverflow = false; shareBook(context, book, progress.percent) },
            onInfo = { showOverflow = false; showBookInfo = true }
        )
    }

    if (showBookInfo) {
        BookInfoDialog(
            book = currentHighlight,
            percent = progress.percent,
            chapterTitle = content.chapters.getOrNull(progress.chapter)?.title ?: "",
            theme = theme,
            onDismiss = { showBookInfo = false }
        )
    }

    if (showMoreSettings) {
        MoreSettingsSheet(
            settings = settings,
            onChange = { new -> settingsStore.update { new } },
            onDismiss = { showMoreSettings = false },
            theme = theme
        )
    }

    if (showHighlightSheet && activeHighlight != null) {
        val h = activeHighlight!!
        HighlightSheet(
            highlight = h,
            theme = theme,
            onDismiss = { showHighlightSheet = false },
            onEdit = {
                showHighlightSheet = false
                noteEditing = h
                noteQuote = h.snippet
                noteValue = h.note
                noteColor = h.color
                noteChapter = h.chapterIndex
                noteStart = h.start
                noteEnd = h.end
                noteOpen = true
            },
            onDelete = {
                library.deleteHighlight(h.id)
                showHighlightSheet = false
                Toast.makeText(context, "已删除划线", Toast.LENGTH_SHORT).show()
            },
            onCopy = {
                copyText(context, h.note.ifBlank { h.snippet })
                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (noteOpen) {
        NoteDialog(
            editing = noteEditing != null,
            quote = noteQuote,
            value = noteValue,
            color = noteColor,
            theme = theme,
            onValueChange = { noteValue = it },
            onColor = { noteColor = it },
            onDismiss = { noteOpen = false },
            onSave = {
                val editing = noteEditing
                if (editing != null) {
                    library.updateHighlight(editing.copy(note = noteValue.trim(), color = noteColor))
                } else {
                    val h = Highlight(
                        id = UUID.randomUUID().toString(),
                        bookId = book.id,
                        chapterIndex = noteChapter,
                        start = noteStart,
                        end = noteEnd,
                        color = noteColor,
                        note = noteValue.trim(),
                        chapterTitle = content.chapters.getOrNull(noteChapter)?.title ?: "",
                        snippet = noteQuote.take(140),
                        createdAt = System.currentTimeMillis()
                    )
                    library.addHighlight(h)
                    reader?.clearSelection()
                    selection = null
                }
                noteOpen = false
                Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
            },
            onDelete = if (noteEditing != null) {
                {
                    noteEditing?.let { library.deleteHighlight(it.id) }
                    noteOpen = false
                }
            } else null
        )
    }

    if (showRest) {
        val dlgBg = if (theme.isDark) Color(0xFF1C1C1E) else C.Card
        val dlgInk = if (theme.isDark) Color(0xFFD8D8D8) else C.Ink
        val dlgInk2 = if (theme.isDark) Color(0xFFA0A0A5) else C.Ink2
        val dlgAccent = if (theme.isDark) Color(theme.accent) else C.Brand
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showRest = false },
            containerColor = dlgBg,
            title = { Text("休息一下", color = dlgInk) },
            text = { Text("已经连续阅读 ${settings.restMinutes} 分钟了，起来走走吧。", color = dlgInk2) },
            confirmButton = {
                TextButton(onClick = {
                    showRest = false
                    restStart = SystemClock.elapsedRealtime()
                    restKey++
                }) { Text("继续阅读", color = dlgAccent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showRest = false
                    saveProgress(library, book.id, latestProgress, percentOf(latestProgress.chapter, latestProgress.offset))
                    library.flush()
                    nav.popBackStack()
                }) { Text("退出", color = dlgInk2) }
            }
        )
    }
}

@Composable
private fun TopBar(theme: ReaderTheme, fullscreen: Boolean, onBack: () -> Unit, onMore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Color(theme.bg))
            .then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top)) else Modifier)
            .height(50.dp)
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = Color(theme.text), modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onMore) {
            Icon(Icons.Outlined.MoreVert, "更多", tint = Color(theme.text), modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun BottomChrome(
    theme: ReaderTheme,
    settings: ReaderSettings,
    panel: ReaderPanel,
    sliderValue: Float,
    autoReading: Boolean,
    tts: TtsEngine,
    chapterTitle: String,
    onChange: (ReaderSettings) -> Unit,
    onThemeId: (String) -> Unit,
    onPanel: (ReaderPanel) -> Unit,
    onNight: () -> Unit,
    onToc: () -> Unit,
    onSlider: (Float, Boolean) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onAutoStart: () -> Unit,
    onAutoStop: () -> Unit,
    onMoreSettings: () -> Unit,
    onTtsPlayPause: () -> Unit,
    onTtsStop: () -> Unit,
    onBeforeEngineChange: () -> Unit,
    onRestoreTheme: () -> Unit,
    sleepMinutes: Int,
    onSetSleep: (Int) -> Unit
) {
    Column(
        Modifier.fillMaxWidth().background(Color(theme.bg))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(bottom = 4.dp)
    ) {
        when (panel) {
            ReaderPanel.BRIGHTNESS -> BrightnessPanel(theme, settings, onChange)
            ReaderPanel.SETTINGS -> ReaderSettingsPanel(
                theme = theme,
                settings = settings,
                onFontMinus = { onChange(settings.copy(fontSize = (settings.fontSize - 1).coerceIn(13f, 30f))) },
                onFontPlus = { onChange(settings.copy(fontSize = (settings.fontSize + 1).coerceIn(13f, 30f))) },
                onFontFamily = { onPanel(ReaderPanel.FONT) },
                onLineSpacing = { onChange(settings.copy(lineSpacing = it)) },
                onSpacingMore = { onPanel(ReaderPanel.SPACING) },
                onTheme = onThemeId,
                onMoreBg = { onPanel(ReaderPanel.MORE_BG) },
                onAuto = { onPanel(ReaderPanel.AUTO) },
                onPageTurn = { onPanel(ReaderPanel.PAGE_TURN) },
                onMore = onMoreSettings
            )
            ReaderPanel.FONT -> FontPanel(theme, settings, onChange)
            ReaderPanel.SPACING -> SpacingPanel(theme, settings, onChange)
            ReaderPanel.PAGE_TURN -> PageTurnPanel(theme, settings, onChange)
            ReaderPanel.AUTO -> AutoPanel(theme, settings, autoReading, onAutoStart, onAutoStop, onChange)
            ReaderPanel.MORE_BG -> MoreBgPanel(theme, settings, onChange, { onPanel(ReaderPanel.SETTINGS) }, onRestoreTheme)
            ReaderPanel.TTS -> TtsPanel(
                theme = theme,
                chapterTitle = chapterTitle,
                playing = tts.playing,
                ready = tts.ready,
                error = tts.error,
                speed = settings.ttsSpeed,
                engine = settings.ttsEngine,
                onPlayPause = onTtsPlayPause,
                onStop = onTtsStop,
                onChangeSpeed = { onChange(settings.copy(ttsSpeed = it)) },
                onChangeEngine = {
                    onBeforeEngineChange()
                    onChange(settings.copy(ttsEngine = it))
                },
                compact = tts.playing,
                sleepMinutes = sleepMinutes,
                onSetSleep = onSetSleep
            )
            ReaderPanel.NONE -> {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onPrevChapter) {
                        Text("上一章", fontSize = 11.sp, color = Color(theme.text).copy(alpha = 0.55f))
                    }
                    Slider(
                        value = sliderValue.coerceIn(0f, 1f),
                        onValueChange = { onSlider(it, false) },
                        onValueChangeFinished = { onSlider(sliderValue, true) },
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = Color(theme.accent),
                            activeTrackColor = Color(theme.accent),
                            inactiveTrackColor = Color(theme.text).copy(alpha = 0.15f)
                        )
                    )
                    TextButton(onClick = onNextChapter) {
                        Text("下一章", fontSize = 11.sp, color = Color(theme.text).copy(alpha = 0.55f))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
            ReaderNavItem(theme, Icons.AutoMirrored.Outlined.Toc, "目录", false, Modifier.weight(1f), onToc)
            ReaderNavItem(theme, Icons.Outlined.Brightness6, "亮度", panel == ReaderPanel.BRIGHTNESS, Modifier.weight(1f)) {
                onPanel(if (panel == ReaderPanel.BRIGHTNESS) ReaderPanel.NONE else ReaderPanel.BRIGHTNESS)
            }
            val isNight = theme.isDark
            ReaderNavItem(theme, if (isNight) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, if (isNight) "日间" else "夜间", false, Modifier.weight(1f), onNight)
            ReaderNavItem(theme, Icons.Outlined.Settings, "设置", panel == ReaderPanel.SETTINGS, Modifier.weight(1f)) {
                onPanel(if (panel == ReaderPanel.SETTINGS) ReaderPanel.NONE else ReaderPanel.SETTINGS)
            }
        }
    }
}

@Composable
private fun ReaderNavItem(
    theme: ReaderTheme,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val tint = if (active) Color(theme.accent) else Color(theme.text).copy(alpha = 0.66f)
    Column(
        modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 9.5.sp, color = tint)
    }
}

private fun saveProgress(library: com.qingye.reader.data.LibraryStore, bookId: String, p: ReaderProgress, percent: Float) {
    library.setProgress(bookId, p.chapter, p.offset, percent)
}

private fun addHighlight(
    library: com.qingye.reader.data.LibraryStore,
    bookId: String,
    sel: SelectionInfo,
    color: Int,
    chapters: List<Chapter>
) {
    library.addHighlight(
        Highlight(
            id = UUID.randomUUID().toString(),
            bookId = bookId,
            chapterIndex = sel.chapterIndex,
            start = sel.start,
            end = sel.end,
            color = color,
            note = "",
            chapterTitle = chapters.getOrNull(sel.chapterIndex)?.title ?: "",
            snippet = sel.text.take(140),
            createdAt = System.currentTimeMillis()
        )
    )
}

private fun copyText(context: android.content.Context, text: String) {
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("青阅", text))
}

private fun shareText(context: android.content.Context, text: String, bookTitle: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "《$bookTitle》\n$text\n\n—— 来自青阅")
    }
    context.startActivity(Intent.createChooser(intent, "分享"))
}

private fun shareBook(context: android.content.Context, book: Book, percent: Float) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "我在青阅读《${book.title}》，已读 ${"%.1f".format(percent * 100)}%。")
    }
    context.startActivity(Intent.createChooser(intent, "分享"))
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
