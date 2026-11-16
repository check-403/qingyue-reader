# 青阅朗读（TTS）改造设计方案

> 输入：青阅朗读现状审计与本地阅读器朗读方案调研（参考 legado 开源朗读服务架构 `BaseReadAloudService` / `TTSReadAloudService`）。
> 结论：采用 **段级队列** 而不是复杂的句级拉模型 —— 青阅的排版层已具备字符级映射，段级队列已经够用，句级拉模型是多余的复杂度。

---

## 1. 目标与约束

**目标**：把「念完一章」升级为「听书」，补上三个基本能力：**续读、跟随、后台**。

| 约束 | 说明 |
|---|---|
| 除语音运行时外不引入第三方库 | 播放、媒体会话、通知全部用平台 API（`AudioTrack` / `MediaSession` / `Notification.MediaStyle` / `AudioFocusRequest`）。唯一例外是 sherpa-onnx（Apache-2.0，见 §16），用于不依赖系统的离线合成 |
| **不加 INTERNET 权限** | `AndroidManifest.xml` 现在零权限，「本地优先、不联网」是产品定位。所有在线 TTS 方案（HTTP TTS / edge-tts）一律排除 |
| 不动排版层 | `ChapterLayout` 的字符↔像素映射已经够用，只在其上增加「朗读区间」一个绘制属性 |
| 分页 / 滚动双模式都要支持 | 现有两套坐标系不能只改一套 |

**非目标**：音色商品化、插件下载、声音克隆、逐字卡拉OK（有 `onRangeStart` 就做到句/词级，没有就退回按字数插值，不追求对齐精度）。

---

## 2. 现状差距（已实测）

| 项 | 现状 | 依据 |
|---|---|---|
| 送读粒度 | 整章一次 `speak(QUEUE_FLUSH)` | `ReaderScreen.kt:270-283` |
| 文本上限 | 单次 >4000 字符被截断，`onDone` 仍回调 → 表现为「跳段」 | `TextToSpeech.getMaxSpeechInputLength()==4000`，引擎侧不校验 |
| 位置回调 | 只有 `onDone` / `onError` | `ReaderTts.kt:39-59` |
| 暂停 | `stop()`，续读从章首 | `ReaderTts.kt:90-95` + `ReaderScreen.kt:294` |
| 后台 | `ON_STOP → tts.stop()` | `ReaderScreen.kt:591-599` |
| 进度 | 只在换章时 `notifyProgress`，章内不动 | `ReaderScreen.kt:281` |

---

## 3. 架构

```
ReaderScreen (Compose)
    │  remember(settings.ttsEngine) 选实现
    ▼
TtsEngine（接口，已落地）
    ├── SystemTtsEngine   手机系统 TTS（原 ReaderTts，保留作兜底）
    └── SherpaTtsEngine   内置 sherpa-onnx + Piper 中文模型（默认）
            │
            ├── splitSentences()      按标点切句，单句 ≤ 60 字
            ├── Channel(capacity=2)   播第 n 句时合成第 n+1 句
            └── AudioTrack            PCM float / 22.05kHz / 单声道

[规划中，见 §16 遗留]
ReadAloud（控制器：段级队列 / 状态机 / 进度节流 / 定时）
    └── ReadAloudHost（与 UI 解耦）+ ReadAloudService（前台服务 + MediaSession）
```

**文件清单**

| 文件 | 职责 | 状态 |
|---|---|---|
| `reader/TtsEngine.kt` | 引擎接口（ready/playing/error/onFinished/onSentence） | ✅ 已落地 |
| `reader/SystemTtsEngine.kt` | 系统 TTS 实现（原 `ReaderTts` 改名） | ✅ 已落地 |
| `reader/SherpaTtsEngine.kt` | 内置离线合成 + AudioTrack 播放 | ✅ 已落地 |
| `com/k2fsa/sherpa/onnx/Tts.kt` | 上游 Kotlin 绑定（原样引入，仅加告警抑制） | ✅ 已落地 |
| `androidTest/.../SherpaTtsSmokeTest.kt` | 合成 + 播放链路回归测试 | ✅ 已落地 |
| `reader/ReadAloud.kt` | 状态机 + 段级队列 + 进度节流 + 定时 | ⬜ 待做 |
| `reader/ReadAloudHost.kt` | 与 UI 的解耦接口 | ⬜ 待做 |
| `service/ReadAloudService.kt` | 前台服务 + MediaSession（P1） | ⬜ 待做 |
| `service/ReadAloudService.kt` | 前台服务 + MediaSession（P1） | 220 行 |

**改动文件**：`ReaderTts.kt`（删除，被 `SystemTtsEngine` 取代）、`ReaderScreen.kt`（接线）、`ReaderView.kt`（朗读区间 + 跟随）、`TtsPanel`（定时）、`AndroidManifest.xml`（服务与前台权限）。

---

## 4. 数据模型

位置用「章 + 章内字符偏移」，与现有 `progress.offset` 完全同构，**不需要任何换算式**：

```kotlin
data class ReadAloudPosition(val chapter: Int, val offset: Int)

/** 一段待读文本；text 是 chapterLayout.body 的子串 */
data class Segment(
    val chapter: Int,
    val start: Int,      // 相对 body
    val end: Int,
    val text: String
) { val tag: String get() = "$chapter:$start" }
```

要点：朗读文本必须取自 **`chapterLayout.body`**（与绘制同一份字符串），不能像现在这样从 `content.text.substring(...)` 另取一份 —— 否则偏移对不上 `layoutOffset()`，高亮会错位。

`ChapterLayout` 的 `titlePrefixLength` 已经把标题行排除在 body 偏移之外，`progress.offset` 语义正好等于 body 偏移。

---

## 5. 引擎抽象

```kotlin
interface TtsEngine {
    interface Listener {
        fun onStart(tag: String)
        fun onRange(tag: String, start: Int, end: Int)  // 段内字符区间，可能不回调
        fun onDone(tag: String)
        fun onError(tag: String, code: Int)
    }
    fun prepare(onReady: (ok: Boolean, message: String?) -> Unit)
    fun speak(text: String, flush: Boolean, tag: String): Boolean
    fun stop()
    fun release()
    /** true=已生效；false=该引擎必须重建才生效 */
    fun setRate(rate: Float): Boolean
    fun setAudioAttributes()
}
```

`SystemTtsEngine` 的三处关键实现：

1. `prepare()` 里 `TextToSpeech(ctx, listener, engineName)` —— 第三参数留给 P2 的引擎选择，现在传 `null`。
2. `setRate()` 直接 `setSpeechRate` 并返回 `true`；若上层发现「改语速后 onStart 未在 300ms 内触发」，走 `release()` + `prepare()` 重建（legado 的 `ttsFlowSys` 兜底）。
3. `onError` **不重试同一段**：抛给控制器，控制器重建引擎后从当前段重发；连续 3 次失败 → 停止并提示。

---

## 6. 队列与预取

### 6.1 切分

```kotlin
// 伪码：保留偏移，不用 split（split 丢偏移）
fun segments(body: String, chapter: Int): List<Segment> {
    val out = ArrayList<Segment>()
    var i = 0
    while (i < body.length) {
        var j = body.indexOf('\n', i)
        if (j < 0) j = body.length
        var s = i; while (s < j && body[s].isWhitespace()) s++
        if (j > s && !body.substring(s, j).matches(NOT_SPEAKABLE)) {   // 纯标点/控制符跳过
            splitLong(chapter, body, s, j).forEach { out += it }
        }
        i = j + 1
    }
    return out
}
```

- `NOT_SPEAKABLE = Regex("^[\\s\\p{C}\\p{P}\\p{Z}\\p{S}]+$")`（legado 的 `notReadAloudRegex`）
- `splitLong()`：单段 > 800 字时用 `BreakIterator.getSentenceInstance(Locale.CHINA)` 按句切开，保证单次 `speak` 远低于 4000，同时让跟随更细腻。

### 6.2 排队策略

| 时机 | 动作 |
|---|---|
| 起播 | 第 1 段 `flush=true`，随后 2 段 `flush=false` |
| `onDone` | 补 1 段，保持队列里始终有 2 段待播 |
| 剩余 2 段且当前章将尽 | 预取下一章第 1 段（只取文本，不建 layout） |
| 跳段/上一段 | `stop()` → 清队列 → 从目标段重新排队（不做增量修补） |

队列深度 2 是刻意的：再多会让「暂停」的响应变慢（引擎队列里堆的文本要等 `stop()` 清空），再少会露出引擎合成的空档。

### 6.3 章节切换

控制器自己维护 `chapter` 游标和该章的段列表；跨章时不重建 `ReaderView` 的 layout，只调 `host.follow(chapter, 0, 0)` 让它翻章 —— 于是「TTS 翻章」和「手动翻章」走同一条路径。

---

## 7. 跟随与高亮

### 7.1 ReaderView 增量

```kotlin
private var spkChapter = -1
private var spkStart = 0
private var spkEnd = 0

/** 只更新区间与视口，不重建 layout（重建代价太高，朗读时每秒都会调） */
fun followSpeaking(chapter: Int, start: Int, end: Int) {
    if (chapter != chapterIndex) { goChapter(chapter, start, animate = false); return }
    val pageChanged = if (!scrollMode) {
        val p = chapterLayout?.pageIndexForOffset(start) ?: 0
        (p != pageIndex).also { if (it) pageIndex = p }
    } else {
        val lineTop = lineTopForOffset(start)
        val threshold = scrollY + pageHeight * 0.8f
        if (lineTop > threshold) {
            smoothScrollBy((lineTop - scrollY - pageHeight * 0.25f).toInt()); true
        } else false
    }
    spkChapter = chapter; spkStart = start; spkEnd = end
    if (pageChanged) notifyProgress(true)
    invalidate()
}
```

绘制：在 `drawMarks()` 里追加一段，用主题色的 12% 透明度铺底（与用户高亮、搜索命中并列，互不影响）：

```kotlin
if (spkChapter == chapterIndex && spkEnd > spkStart) {
    path.reset()
    layout.layout.getSelectionPath(layout.layoutOffset(spkStart), layout.layoutOffset(spkEnd), path)
    canvas.drawPath(path, Paint().apply { color = accent and 0x1FFFFFFF })
}
```

注意 `layoutOffset()` 已经处理了段间距空行的位移，跨段高亮不会错位 —— 这是复用现有映射的直接收益。

### 7.2 位置来源与降级

| 引擎回调 | 处理 |
|---|---|
| `onRange(tag, s, e)` | `bodyOffset = segStart + s`，直接 `followSpeaking` |
| 只有 `onStart`/`onDone` | 插值：`msPerChar = 180 / rate`（中文 TTS 实测 ~5.5 字/秒），Handler 每 250ms 推进到 `segStart + elapsed/msPerChar`；`onDone` 校正到 `segEnd` |

国产引擎（讯飞/百度）多数不回调 `onRangeStart`，所以插值路径是主路径之一，必须写好，不能当兜底凑合。

---

## 8. 进度回写

```kotlin
// 控制器内部
private var dirty: ReadAloudPosition? = null
private var lastSave = 0L
fun markDirty(pos: ReadAloudPosition) {
    dirty = pos
    val now = SystemClock.uptimeMillis()
    if (now - lastSave > 5_000) flushProgress()
}
fun flushProgress() { dirty?.let { host.saveProgress(it.chapter, it.offset) }; lastSave = now }
```

- 触发点：每段 `onDone`、暂停、停止、`ON_STOP`、`onDispose`
- 续读粒度：**段首**，不是字中 —— 避免从半个词开始念
- 与现有持久化打通：直接复用 `library.setProgress(book.id, chapter, offset, percent)`，`percent` 走 `chapterPrefixChars + totalChars`（`ReaderScreen.kt:353` 已有 `percentOf`）

---

## 9. 后台播放（P1）

### 9.1 清单变更

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />   <!-- API 33+ 运行时申请 -->
<service android:name=".service.ReadAloudService"
         android:exported="false"
         android:foregroundServiceType="mediaPlayback" />
```

**不加 INTERNET**。这三条都是普通权限或运行时通知权限，不改「不联网」的定位。

### 9.2 三件套

| 组件 | 做法 |
|---|---|
| 前台服务 | `startForeground(NOTI_ID, notification, FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)`；通知用平台 `Notification.MediaStyle`（零依赖，别引 androidx.media） |
| MediaSession | 平台 `android.media.session.MediaSession`，回调 play/pause/stop/skipToNext/skipToPrevious；`PlaybackState.position = 当前段起始偏移`，车机/锁屏能显示进度 |
| 音频焦点 | `AudioFocusRequest(AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK 不合适，用 GAIN)`；`LOSS_TRANSIENT`（来电）→ 暂停并置 `resumeOnGain`；`LOSS` → 停止 |
| 语音属性 | `tts.setAudioAttributes(AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_SPEECH))`，否则蓝牙/车机把它当通知音，音量键控制的是通知音量 |

### 9.3 必须删掉的代码

`ReaderScreen.kt:591-599` 的 `ON_STOP → tts.stop()`。这条不删，后台播放永远做不成。改为：`ON_STOP` 只 `flushProgress()`，朗读交给服务。同时 `onDispose` 里的 `tts.shutdown()` 也要改成「仅当用户主动停止时」。

---

## 10. 定时关闭

四个档位：关 / 15 分 / 30 分 / 60 分，外加「本章结束」。

- 实现：服务内协程 `while (remaining > 0) { delay(60_000); if (!paused) remaining-- }`
- **暂停不计时**（legado 的做法）：暂停期间 `remaining` 不动，避免用户睡醒发现「定时早就烧完了」
- 到点：`stop()` + 通知栏 toast「朗读已停止」，不弹 Activity

---

## 11. 状态机

| 状态 | 进入条件 | 转移 |
|---|---|---|
| `IDLE` | 初始 / 停止 | `start()` → `PREPARING` |
| `PREPARING` | 等引擎 ready | ready → `PLAYING`；失败 → `ERROR` |
| `PLAYING` | 首段 `onStart` | `pause()` → `PAUSED`；章末无下一章 → `IDLE`；连续错误 → `ERROR` |
| `PAUSED` | 用户暂停 / 焦点丢失 | `resume()` → `PLAYING`（从当前段首重发）；`stop()` → `IDLE` |
| `ERROR` | 3 次连续失败 | `start()` → `PREPARING`（重建引擎） |

单一 `StateFlow<State>` 暴露给 UI；`ReaderScreen` 里现有的 `tts.playing` / `tts.ready` / `tts.error` 三个散装状态合并掉。

---

## 12. 分阶段落地

| 阶段 | 内容 | 验收（可量化） | 工作量 | 状态 |
|---|---|---|---|---|
| **P0** | 引擎抽象 + 段级队列 + `onRangeStart` 跟随 + 高亮 + 进度回写 + 插值降级 | ① 5000 字长章连续读完不跳段 ② 暂停 10 秒后从**当前段**续读 ③ 朗读中页面自动翻，朗读行不出视口 ④ 退出重进落点与停止时一致 ⑤ 分页/滚动两种模式都成立 | 1.5 天 | 🟡 引擎抽象已完成；队列/跟随/高亮/进度待做 |
| **P1** | 前台服务 + MediaSession + 通知栏 + 音频焦点 + 定时关闭 + 引擎选择 | ① 锁屏继续播 ② 耳机键暂停/继续 ③ 来电自动暂停、挂断后恢复 ④ 定时 30 分钟准时停 ⑤ 锁屏显示书名/章节 | 1.5 天 | 🟡 引擎选择提前完成（面板可切内置/系统） |
| **P2** | 离线引擎（sherpa-onnx）、连续语速滑块、音色枚举 | ① 飞行模式下可朗读 ② 语速 0.6–2.0 连续可调 | 3 天+ | ✅ 离线引擎已完成；语速仍是 4 档预设 |

> 计划外的顺序调整：P2 的离线引擎提到最前面做。原因是实测目标设备（ColorOS/Android 16）**一个 TTS 引擎都没装**，`settings get secure tts_default_synth` 为 null，纯系统路线在真机上是不可用状态。

P0 原本预计「不新增依赖、体积不变」，实际因为内置引擎提前落地，变成 +43.7MB（见 §16）。

---

## 13. 风险与对策

| 风险 | 对策 |
|---|---|
| 部分引擎不回调 `onRangeStart` | 插值路径作为一等公民实现；首次使用时探测 5 秒内是否收到回调，据此切换模式并记住结果 |
| 改字号/间距时 layout 重建 → 朗读位置漂移 | 设置变更时暂停朗读并提示「已暂停，版面已更新」，不尝试热迁移（成本高于收益） |
| 分页模式翻页与用户手动翻页打架 | 朗读期间（`spkChapter >= 0`）用户手动翻页 → 暂停朗读，避免「我翻它翻」 |
| `notifyProgress` 每段一次导致页脚闪烁 | 只在**页号变化**时回调（见 `followSpeaking` 里的 `pageChanged`） |
| 后台服务被系统杀 | 前台服务 + `mediaPlayback` 类型已能获得较高优先级；不申请 `WAKE_LOCK`（TTS 本身持有音频通道） |
| 长段切分后语义断裂 | `BreakIterator` 按句切，不按字数硬切；切点保留在 `Segment.start/end`，高亮仍连续 |

---

## 14. 架构方案取舍对照

| 设计点 | 句级拉模型（插件式方案） | 段级队列（如 legado） | 本方案 | 理由 |
|---|---|---|---|---|
| 队列粒度 | 句级 + 异步按需拉取 | 段级 + `QUEUE_ADD` 预排 | **段级 + 深度 2 预取** | 句级拉模型主要面向在线/插件异步合成与网络抖动；本地引擎用预排队列即可 |
| 跨页 | 独立跨页状态标记 | `onRangeStart + getReadLength` | **`onRangeStart + layoutOffset`** | 青阅的映射比 `getReadLength` 精确到字符 |
| 位置对象 | 随句子附带上下文对象 | `readAloudNumber` 单一整数 | **`Segment.tag = "chapter:start"`** | 字符串 tag 免维护下标，`stop()` 后重排也不会错乱 |
| 引擎 | 可下载插件 + 商业音色 | 系统 TTS + HTTP 模板 | **本地离线 + 系统 TTS** | 插件体系依赖账号/支付/网络，不符合本地优先定位 |
| 后台 | 独立服务 + MediaSession | `BaseReadAloudService` | **前台服务 + MediaSession** | 平台组件，零额外依赖 |

---

## 15. 落地顺序（P0 内部）

1. `TtsEngine` + `SystemTtsEngine`，把现有行为原样包一层 —— 编译通过，功能不变
2. `SpeechSegmenter` + 队列，替换 `speakFrom` 里的整章 `speak` —— 只做「分段」，不做跟随
3. `onRangeStart` + `followSpeaking` + 绘制 —— 跟随与高亮
4. 进度节流与续读 —— 打通退出重进
5. 真机回归：长章、跨章、暂停续读、改设置、两种翻页模式

---

## 16. 实现进展（2026-11-13）

### 16.1 完成项

| 项 | 文件 | 说明 |
|---|---|---|
| 引擎抽象 | `reader/TtsEngine.kt` | `ready/playing/error` 三个状态 + `speak/stop/setSpeed/release` + `onFinished/onSentence` 两个回调 |
| 系统引擎 | `reader/SystemTtsEngine.kt` | 原 `ReaderTts` 改名并实现接口，行为不变，保留作兜底 |
| 内置引擎 | `reader/SherpaTtsEngine.kt` | sherpa-onnx 合成 + AudioTrack 播放，逐句预取 |
| 引擎切换 | `ReaderPanels.kt` / `ReaderScreen.kt` | 朗读面板底部「引擎：内置（离线）/ 系统语音」，持久化到 `settings.ttsEngine`（默认 `builtin`） |
| 回归测试 | `androidTest/.../SherpaTtsSmokeTest.kt` | 合成正确性 + 完整播放链路，两个用例 |

`ReaderScreen` 侧只改了三处：`remember(settings.ttsEngine)` 选实现、`DisposableEffect(tts)` 释放、`shutdown()` 改名 `release()`。其余（面板、语速、换章续读）沿用原有连线。

### 16.2 离线引擎选型（都是实机测出来的）

| 候选 | 体积 | 实测采样率 | 结论 |
|---|---|---|---|
| `csukuangfj/vits-zh-aishell3` int8 | 38MB | **8000** | 淘汰。模型元数据 `sample_rate=8000`，合成出来是电话音质 |
| `vits-icefall-zh-aishell3`（官方发布包） | 29MB | 无该字段 → sherpa 回落 8000 | 淘汰，同上 |
| **`vits-piper-zh_CN-xiao_ya-medium-int8`** | **17.8MB** | **22050** | 采用。单女声、附 `lexicon.txt`，不需要 espeak-ng 数据目录 |

选型方法：下载后用 `strings model.onnx | grep -A1 '^sample_rate$'` 看元数据，再在设备上 `generate()` 一次核对 `audio.sampleRate`。**只看体积会踩到 8kHz 的坑**。

### 16.3 运行时裁剪

- 官方 `sherpa-onnx-v2.0.1-android.tar.bz2`（43MB）里**只有 .so，没有 Kotlin 类**。
- AAR 目录下的 `.kt` 全是指向 `sherpa-onnx/kotlin-api/Tts.kt` 的符号链接，直接按 AAR 路径取 raw 会 404；要按 `kotlin-api/Tts.kt` 取，且**版本必须与 .so 同 tag**。
- `libsherpa-onnx-jni.so` 只依赖 `libonnxruntime.so`（`strings | grep '^lib.*\.so$'` 可验证），`c-api`/`cxx-api` 删掉省 4.4MB。
- `abiFilters += "arm64-v8a"`：4 个 ABI 全带体积翻三倍；代价是 32 位设备装不上。
- `androidResources { noCompress += "onnx" }`：权重本身几乎不可压缩，Stored 省掉首次解压。
- 模型不能直接放 assets 读——onnxruntime 只认文件路径，首次使用拷到 `filesDir/tts/xiao_ya/`，用 `.ready` 标记跳过重复拷贝。

### 16.4 播放链路

```kotlin
val queue = Channel<Pair<String, GeneratedAudio>>(capacity = 2)
val producer = launch(Dispatchers.Default) {          // 合成线程
    for (s in splitSentences(text)) queue.send(s to engine.generate(s, sid, speed))
    queue.close()
}
val track = ensureTrack(engine.sampleRate())          // USAGE_MEDIA / PCM_FLOAT / 单声道
for ((s, audio) in queue) {                            // 播放线程
    onSentence?.invoke(s)
    writeSamples(track, audio.samples)                 // WRITE_BLOCKING，受播放速度节流
}
waitPlaybackDrained(engine.sampleRate())
```

三个关键点：

1. **逐句合成 + `Channel(2)` 预取**：播第 n 句时第 n+1 句已在合成，句间不留空档；首句延迟 ≈ 单句合成时间（0.5~0.7 秒）。
2. **`onSentence` 在「开始播这一句」时回调**，天然就是朗读位置锚点，接 `ReaderView` 即可做高亮/跟随。
3. **取消**靠 `cancelled` 标志 + `track.pause()/flush()` 唤醒阻塞中的 `write`，否则要等缓冲自然播完才能停。

### 16.5 两个坑（都改过一版实现）

**① `generateWithCallback` 只吐 1/4 音频** —— 同一段 24 字文本：

| 调用方式 | 帧数 | 时长 |
|---|---|---|
| `generate()` | 133,058 | 5.9s |
| `generateWithCallback()` 回调累计 | 33,388 | 1.5s |
| `generateWithCallback()` 返回值 | 33,388 | 1.5s |

回调与返回值一致，说明流式接口本身就是残缺的，不是我们漏接。→ 改为逐句 `generate()` + 预取。

**② AudioTrack 的尾部缓冲** —— `bufferSizeInFrames = 11,025`（0.5 秒）。写完最后一块时缓冲里还压着约 0.45 秒，直接 `release()` 会掐掉结尾。→ `waitPlaybackDrained()` 用 `writtenFrames - playbackHeadPosition` 估算剩余并等待（上限 6 秒）。

> 排查顺序上的教训：最初把「5.9 秒音频只播 3.2 秒」归因为「缓冲太大」，实际日志 `buffer=11025` 就摆在那里——真正的原因是①。**先量缓冲和写入帧数，再猜原因**。

### 16.6 体积

| 组成 | 大小 |
|---|---|
| 原有代码/资源 | ~16MB |
| `libonnxruntime.so` + `libsherpa-onnx-jni.so` | 25.6MB |
| `zh_CN-xiao_ya-medium.onnx` | 17.8MB |
| `lexicon.txt` + `tokens.txt` | 2.0MB |
| **APK 合计** | **59.7MB**（62,589,742 B） |

⚠️ 增量构建会残留旧模型：换模型后必须 `--rerun-tasks`（或 clean），否则 APK 会多出十几 MB 且旧资产仍在包里。

### 16.7 验证

| 用例 | 关键数据 | 结论 |
|---|---|---|
| `synthesizeChinese`（合成正确性） | 加载 1.6s；24 字 → 1.37s 出 5.84s 音频（RTF 0.23）；rms 0.074 / peak 0.45 | 通过 |
| `enginePlaysThroughAudioTrack`（完整播放） | 写入 127,478 帧 ≈ 5.78s；实际播放 6.53s；2 句；无错误 | 通过 |

跑法（`connectedDebugAndroidTest` 会因 UTP 选到旧设备号装包失败，手动更稳）：

```
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.qingye.reader.test/androidx.test.runner.AndroidJUnitRunner
```

**未验证**：带真实书籍的 UI 全链路（导入 → 打开 → 点朗读）。`adb push` 测试文本被安全策略拦截，需要人工导入一本 txt 后确认。

### 16.8 与设计稿的偏差

| 设计稿 | 实际 | 原因 |
|---|---|---|
| 不引入第三方库 | 引入 sherpa-onnx（Apache-2.0） | 目标设备无任何系统 TTS 引擎，纯平台 API 无法发声 |
| P2 才做离线引擎 | 提到最前 | 同上，否则真机不可用 |
| 段级队列 | 当前是**句级**队列（`splitSentences`，≤60 字/句） | Piper 单次合成越长韵律越差；句级同时天然给出位置锚点。等 `ReadAloud` 控制器落地后再包一层段级，切分函数可复用 |
| 句内进度靠 `onRangeStart` | 内置引擎用 `onSentence`（句边界），系统引擎无句边界 | 内置引擎自己合成，句边界比字符回调更可靠 |

### 16.9 剩余工作（按优先级）

> 其中 1、2 已在 1.0.6 落地，实现细节见 16.12。

1. **跟随 + 高亮**（P0）：`onSentence` → 把句子在 `chapterLayout.body` 里定位 → `ReaderView.followSpeaking()`（§7.1 已给实现草案，需新增 `spkChapter/spkStart/spkEnd` 与 `drawMarks` 里的一段）。
2. **进度回写与续读**（P0）：每句/每段调 `host.saveProgress()`，节流 5 秒；续读粒度取句首。
3. **后台服务**（P1）：`ReadAloudService` + `MediaSession`，并删掉 `ReaderScreen` 里 `ON_STOP → tts.stop()`。
4. **定时关闭**（P1）。
5. **语速连续 / 音色**（P2）：Piper 模型单说话人，音色要换模型；语速目前 4 档预设，`speed` 参数已支持 0.5–2.0 连续。

### 16.10 维护注意

- `com/k2fsa/sherpa/onnx/Tts.kt` 必须与 `.so` 同版本升级，JNI 字段名对不上会直接崩在 `OfflineTts()` 构造。
- 模型换新后删掉 `filesDir/tts/xiao_ya/.ready`，否则设备上仍用旧模型。
- 内置引擎是单例式使用（`remember(settings.ttsEngine)`），切引擎会重建实例并 `release()` 旧实例；不要在多处 `new`。

### 16.11 许可与分发（1.0.5）

随包分发的第三方资产及其条款，已逐项落地：

| 组件 | 许可 | 分发形式 |
|---|---|---|
| sherpa-onnx v2.0.1 | Apache-2.0 | `libsherpa-onnx-jni.so` + `com/k2fsa/sherpa/onnx/`（上游原样） |
| ONNX Runtime | MIT | `libonnxruntime.so` |
| Piper 音色「小雅」zh_CN-xiao_ya-medium | **仅限非商业** | `assets/tts/` 三个文件 |
| AndroidX / Compose / Kotlin | Apache-2.0 | Gradle 依赖，未修改 |

实现位置：`ui/Licenses.kt` + `assets/licenses/`。入口在「我的 → 关于 → 开源许可」。

三个决定：

1. **许可证全文随包打包，不放链接** —— Apache-2.0 第 4 条要求分发时附带副本，而本应用不申请网络权限，给链接等于拿不到。
2. **全文显示前按段重排** —— 原文按 80 列硬换行，手机窄屏会二次折行到无法阅读。`reflow()` 按空行分段、段内合并换行，只改排版不改文字。
3. **音色的非商业限制已在应用内显式披露** —— 上游 MODEL_CARD 只对训练数据（BZNSYP）标注「Non-commercial use」，未对该音色单独声明许可。按最严格解释处理。青阅免费、无广告、无内购，符合该限制；**若要商业化必须换模型**（改 `scripts/fetch-tts-assets.sh` 的 `MODEL_NAME` 与校验和）。

### 16.12 朗读跟随与续读（P0 落地）

| 能力 | 实现 |
|---|---|
| 句子高亮 | `ReaderView.drawSpeakingBand()`，按行取 `lineLeft..lineRight` 填充 |
| 自动翻页 | 分页模式下 `layout.pageIndexForOffset(start)` 与当前页不同才换页 |
| 滚动跟随 | 句子行离开视口 ±28% 时 `startScroll` 到视口上三分之一 |
| 进度回写 | `followSpeaking()` 末尾 `notifyProgress(true)`，走原有 onProgress → library.setProgress |
| 断点续读 | 每句把句首写入 `ttsOffset`；暂停不重置它，恢复时 `speakFrom(ttsChapter, ttsOffset)` |

四个必须记住的点：

1. **文本源必须换成 `chapterLayout.body`**。原来 `speakFrom` 用 `content.text.substring(...)`，与绘制用的不是同一份字符串；换成 body 后，句子的字符偏移、段间距空行映射、`layoutOffset()` 全部天然对齐，不需要任何换算。新增 `ReaderView.chapterBody()` 暴露它。
2. **`onSentence` 必须在主线程**。引擎的播放循环跑在 `Dispatchers.Default`，原来直接回调；高亮/翻页是 View 操作，会偶发状态错乱。改为 `withContext(Dispatchers.Main) { onSentence?.invoke(sentence) }`，并在接口注释里写死这个契约。
3. **高亮不能用 `getSelectionPath`**。段末插入的间距空行让 `layoutOffset(end)` 越过段界，把下一段开头也染上（实测出现"两句同时高亮"）。按行绘制 `lineLeft..lineRight` 天然止于目标行。
4. **朗读不再和面板生命周期绑定**。原来 `LaunchedEffect(panel)` 在面板收起时 `stop()`，用户点正文想专心听，一点就停。现在只有「停止」按钮和退出阅读页才停；`暂停` 与 `停止` 分离——暂停保留高亮与位置，停止才 `clearSpeaking()`。

面板还改成播放时收成一行（`compact = tts.playing`）：三行设置面板会盖住正在朗读的那一句，这正是之前"高亮突然消失"的真相（句子被面板压住了）。

验证（PHK110，逐帧截图 + `QyTts` 临时日志）：

| 场景 | 结果 |
|---|---|
| 同页内句子推进 | 高亮从「夜里读书」→「我年轻时读书」，一句一块，不越界 |
| 章末 | 自动续第二章「旧书」，页眉与面板标题同步 |
| 暂停 → 恢复 | `speakFrom ch=3 off=160`，从暂停句接着念（不是章首） |
| 退出重进 | 落点与停止时一致（落库 chapter=3 / char=170） |

### 16.13 定时关闭（1.0.6）

- 面板第一行右侧「定时」：播放中（紧凑面板）也能点，一次一档循环 关闭 → 15 → 30 → 60 分钟
- 暂停时展开完整面板，「定时」行给出四档 chip，可精确选择
- 实现：`LaunchedEffect(sleepMinutes)` + `delay(minutes * 60_000)`；到点只 `pauseTts()` 不销毁引擎，
  同时把档位归零并提示「定时到，已暂停朗读」——用户想接着听只需再点播放
- 停止朗读会顺带清掉定时，避免下次播放时被上一个定时打断

验证：临时把系数改成秒级跑通「15 → 自动暂停 → 档位归零」，改回分钟后复测「定时 15′ 显示且 5 秒后仍在朗读」。系数改动没有留在代码里。

## 17. P1：后台播放与通知栏（1.0.7）

### 17.1 架构：服务保活，播放留在界面

前台服务不合成语音、也不持有 AudioTrack —— 引擎仍是 Compose 里的实例。服务只做四件事：

| 职责 | 实现 |
|---|---|
| 让进程活过锁屏/后台 | `startForeground(mediaPlayback)` |
| 通知栏 / 锁屏 / 耳机键遥控 | `MediaSession` + 通知 `MediaStyle` + 4 个 action |
| 熄屏后不断流 | `PARTIAL_WAKE_LOCK`（6 小时上限，停止/暂停即释放） |
| 被抢占时让路 | `AudioFocusRequest`：LOSS 暂停、LOSS_TRANSIENT 暂停并在 GAIN 后续播 |

播放继续放在界面里的理由：引擎持有 `AudioTrack` 和协程，搬进 Service 要重写整条
「句子→偏移→高亮→进度」链路，而前台服务本身已经足够阻止进程被回收。

`ReadAloudBus` 是两者之间的桥：服务读 `playing/title/subtitle` 画通知，遥控动作回调到界面。

### 17.2 三个必须知道的坑

1. **`ON_STOP → stopTts()` 是锁屏就停的元凶**。删掉这行才谈得上后台播放；同时 `tts.release()`
   从生命周期 `onDispose` 移到遥控绑定的 `DisposableEffect`，避免两次释放。
2. **服务被「停止瞬间的更新」复活**。`stopTts()` 把 `playing` 置 false 会触发
   `LaunchedEffect` 里的 `update()`，若此时 `running` 还是 true，`startService` 会救活刚
   `stopSelf()` 的服务，通知永远撤不掉。修法：`shutdown()` 先落 `running = false`，
   `onStartCommand` 开头再挡一次。
3. **通知通道必须 DEFAULT**。第一版用 `IMPORTANCE_LOW`，ColorOS 把低优先级通知折叠进
   「静音通知」，媒体控制条根本点不到。改成 `read_aloud_v2` + `IMPORTANCE_DEFAULT`
   （通道关掉声音与振动，不会响），并删除旧的 LOW 通道做一次性迁移。

另外两点实现细节：

- **平台 `Notification.MediaStyle` 而不是 `androidx.media`**：minSdk 26 自带，省一个依赖。
- **`MediaMetadata.Builder` 没有 `setTitle`**（那是 media3 的 API），要用 `putString(METADATA_KEY_TITLE)`。

### 17.3 「听」的起播位置

改为「从当前页开始」：只有暂停在同一章时才接着刚才那句。原先固定从 `ttsChapter/ttsOffset`
起播，用户翻到别的章节再点「听」会被拉回上次朗读的位置。

### 17.4 实测（PHK110 / Android 16）

| 场景 | 判定方式 | 结果 |
|---|---|---|
| 回桌面继续播 | `dumpsys audio` 有 `AudioTrack … state:started`（uid 10009） | 通过 |
| 熄屏继续播 | 同上 + `PARTIAL_WAKE_LOCK 'QingYue:readAloud' ACQ` | 通过 |
| 媒体键暂停 | `dumpsys media_session` → `PAUSED`，音轨消失，唤醒锁释放 | 通过 |
| 媒体键恢复 | 回到 `PLAYING`，新音轨 `piid:383`，唤醒锁重新持有 | 通过 |
| 通知卡片暂停/继续 | 控制中心媒体卡片图标在 ▶/❚❚ 间切换 | 通过 |
| 通知内容 | `android.title=灯下读书记`、`android.text=第六章 灯下` | 通过 |
| 点「停止」 | ServiceRecord / 前台服务 / 通知 / 活动会话 全部归零 | 通过 |
| 退出阅读页 | 同上，四项全部归零 | 通过 |
| 高亮跟随 | 播放中截图，蓝色底纹逐句推进 | 通过 |

**未能验证**：锁屏界面的媒体卡片 —— 这台机器没设锁屏密码，唤醒直接进桌面。`MediaSession`
已 `setSessionActivity`，有锁屏的设备会正常显示。
