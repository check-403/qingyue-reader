package com.qingye.reader.reader

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * 内置离线语音：sherpa-onnx + Piper 中文 VITS（zh_CN-xiao_ya-medium，22.05kHz，单一女声）。
 *
 * 为什么不自己播而是交给系统：模型直接吐 PCM，边合成边写 AudioTrack，
 * 首句延迟约 0.3s；如果先合成整章再播，长章要等好几秒。
 *
 * 逐句合成还顺带解决了进度问题：句边界是天然的朗读位置锚点。
 */
class SherpaTtsEngine(private val context: Context) : TtsEngine {
    override var onFinished: (() -> Unit)? = null
    override var onSentence: ((String) -> Unit)? = null

    override var ready by mutableStateOf(false)
        private set
    override var playing by mutableStateOf(false)
        private set
    override var error by mutableStateOf<String?>(null)
        private set

    private var tts: OfflineTts? = null
    private var initJob: Job? = null
    private var speakJob: Job? = null

    /** 所有 native OfflineTts 调用（构造、generate、release）严格串行到该线程，杜绝 JNI 竞态与 UAF */
    private val synthExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SherpaSynth").apply { isDaemon = true }
    }
    private val synthDispatcher = synthExecutor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val trackLock = Any()
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var generation = 0L

    @Volatile
    private var released = false

    @Volatile
    private var speed = 1.0f
    private var speakerId = 0

    override fun init() {
        if (released || tts != null || initJob?.isActive == true) return
        initJob = scope.launch(synthDispatcher) {
            if (released || tts != null) return@launch
            try {
                val dir = ensureModelFiles()
                val config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(
                            model = File(dir, MODEL).absolutePath,
                            lexicon = File(dir, LEXICON).absolutePath,
                            tokens = File(dir, TOKENS).absolutePath,
                        ),
                        // 手机上 2 线程最稳：再多会和合成线程抢核，实测反而更慢
                        numThreads = 2,
                        debug = false,
                        provider = "cpu",
                    ),
                    maxNumSentences = 1,
                    silenceScale = 0.2f,
                )
                val engine = OfflineTts(assetManager = null, config = config)
                if (released) {
                    runCatching { engine.release() }
                    return@launch
                }
                tts = engine
                val sr = engine.sampleRate()
                val spk = engine.numSpeakers()
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (!released) {
                        ready = true
                        error = null
                    }
                }
                Log.i(TAG, "ready, sampleRate=$sr speakers=$spk")
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Log.e(TAG, "init failed", t)
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (!released) {
                        ready = false
                        error = "内置语音初始化失败：${t.message ?: t.javaClass.simpleName}"
                    }
                }
            }
        }
    }

    override fun setSpeed(rate: Float) {
        // 语速是每次 generate 的参数，不需要重建引擎；下一句生效
        speed = rate.coerceIn(0.5f, 2.0f)
    }

    override fun speak(text: String) {
        if (text.isBlank() || released) return
        val myGen = ++generation
        speakJob?.cancel()
        speakJob = null
        interruptActiveTrack()
        playing = true
        error = null

        speakJob = scope.launch {
            var localTrack: AudioTrack? = null
            var completedNormally = false
            try {
                val engine = awaitEngine() ?: throw IllegalStateException("engine not ready")
                if (generation != myGen || released) return@launch
                val sampleRate = withContext(synthDispatcher) {
                    if (generation != myGen || released) 0 else engine.sampleRate()
                }
                if (sampleRate <= 0 || generation != myGen || released) return@launch

                val track = createTrack(sampleRate)
                val registered = synchronized(trackLock) {
                    if (generation != myGen || released) {
                        false
                    } else {
                        activeTrack = track
                        true
                    }
                }
                if (!registered) {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                    return@launch
                }
                localTrack = track

                // 一句合成好就交给播放线程；合成的下一句在 channel 里排队，播完前就绪，句间不留空档。
                // 不用 generateWithCallback：实测 v2.0.1 的流式接口只吐出一半音频。
                val sentences = splitSentences(text)
                val queue = Channel<Pair<String, GeneratedAudio>>(capacity = 2)
                val producer = launch(synthDispatcher) {
                    try {
                        for (sentence in sentences) {
                            if (generation != myGen || released) break
                            val audio = engine.generate(sentence, sid = speakerId, speed = speed)
                            if (generation != myGen || released) break
                            queue.send(sentence to audio)
                        }
                    } finally {
                        queue.close()
                    }
                }

                var writtenFrames = 0L
                for ((sentence, audio) in queue) {
                    if (generation != myGen || released) break
                    // 回调统一在主线程：消费方会直接操作 View（高亮、翻页）
                    withContext(Dispatchers.Main.immediate) {
                        if (generation == myGen && !released) onSentence?.invoke(sentence)
                    }
                    writtenFrames += writeSamples(track, audio.samples, myGen)
                }
                producer.cancel()
                // 写完不等于播完：缓冲里还压着约一个 bufferSizeInFrames（本机 0.5 秒）。
                // 不等排空就 release，最后半秒会被掐掉。
                waitPlaybackDrained(track, sampleRate, writtenFrames, myGen)
                completedNormally = (generation == myGen && !released)
            } catch (t: Throwable) {
                if (t !is CancellationException && generation == myGen && !released) {
                    Log.e(TAG, "speak failed", t)
                    withContext(NonCancellable + Dispatchers.Main.immediate) {
                        if (generation == myGen && !released) {
                            error = "朗读失败：${t.message ?: t.javaClass.simpleName}"
                        }
                    }
                }
            } finally {
                if (localTrack != null) {
                    synchronized(trackLock) {
                        if (activeTrack === localTrack) activeTrack = null
                    }
                    runCatching { localTrack.stop() }
                    runCatching { localTrack.release() }
                }
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (generation == myGen && !released) {
                        playing = false
                        if (completedNormally) onFinished?.invoke()
                    }
                }
            }
        }
    }

    override fun stop() {
        generation++
        speakJob?.cancel()
        speakJob = null
        // 阻塞中的 write 要靠 pause/flush 唤醒，否则要等缓冲区自然播完
        interruptActiveTrack()
        playing = false
    }

    override fun release() {
        if (released) return
        released = true
        stop()
        scope.cancel()
        ready = false
        // 在单线程 synthExecutor 上排队释放 native 句柄，确保等待任何进行中的 generate() 完成后再 release
        runCatching {
            synthExecutor.execute {
                runCatching { tts?.release() }
                tts = null
                synthExecutor.shutdown()
            }
        }.onFailure {
            runCatching { synthExecutor.shutdown() }
        }
    }

    // ---- 合成与播放 ----

    private fun interruptActiveTrack() {
        synchronized(trackLock) {
            activeTrack?.let {
                runCatching { it.pause() }
                runCatching { it.flush() }
            }
        }
    }

    private suspend fun awaitEngine(): OfflineTts? {
        tts?.let { return it }
        init()
        initJob?.join()
        return tts
    }

    /** 把一段 PCM 写进 AudioTrack，阻塞到写完（写入速度受播放速度节流） */
    private fun writeSamples(audioTrack: AudioTrack, samples: FloatArray, myGen: Long): Long {
        var offset = 0
        var total = 0L
        while (offset < samples.size) {
            if (generation != myGen || released) return total
            val written = audioTrack.write(
                samples, offset, samples.size - offset, AudioTrack.WRITE_BLOCKING
            )
            if (written < 0) return total
            offset += written
            total += written
        }
        return total
    }

    /** 等缓冲区里的音频播完，最多等 6 秒，取消时立即返回 */
    private suspend fun waitPlaybackDrained(
        audioTrack: AudioTrack,
        sampleRate: Int,
        writtenFrames: Long,
        myGen: Long
    ) {
        val played = runCatching { audioTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(writtenFrames)
        val pending = writtenFrames - played
        if (pending <= 0L || sampleRate <= 0) return
        val remainMs = (pending * 1000L / sampleRate).coerceAtMost(6_000L)
        Log.d(TAG, "drain sr=$sampleRate written=$writtenFrames played=$played buffer=${audioTrack.bufferSizeInFrames} remain=${remainMs}ms")
        val end = SystemClock.uptimeMillis() + remainMs
        while (generation == myGen && !released && SystemClock.uptimeMillis() < end) {
            delay(20)
        }
    }

    private fun createTrack(sampleRate: Int): AudioTrack {
        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT
        )
        // 0.5 秒缓冲：太小会在合成段落交界处断续
        val bufferBytes = maxOf(minBytes, sampleRate / 2 * 4)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        t.play()
        return t
    }

    // ---- 资源准备 ----

    /** onnxruntime 只认文件路径，assets 里的模型必须先落到 filesDir */
    private fun ensureModelFiles(): File {
        val dir = File(context.filesDir, DIR)
        val stamp = File(dir, ".ready")
        if (stamp.exists() && File(dir, MODEL).length() > 1_000_000L) return dir
        dir.mkdirs()
        for (name in listOf(MODEL, LEXICON, TOKENS)) {
            val out = File(dir, name)
            context.assets.open("tts/$name").use { input ->
                FileOutputStream(out).use { output ->
                    input.copyTo(output, DEFAULT_BUFFER_SIZE * 4)
                }
            }
        }
        stamp.writeText("1")
        return dir
    }

    companion object {
        private const val TAG = "SherpaTts"
        private const val DIR = "tts/xiao_ya"
        private const val MODEL = "zh_CN-xiao_ya-medium.onnx"
        private const val LEXICON = "lexicon.txt"
        private const val TOKENS = "tokens.txt"

        /**
         * 按句切分：句数以「合成一句的时间」为上限，太长的句子会拖慢首句出声。
         * 只在标点处断，不硬切字，避免念出半个词。
         */
        internal fun splitSentences(text: String, maxLen: Int = 60): List<String> {
            val out = ArrayList<String>()
            val sb = StringBuilder()

            fun flush() {
                val s = sb.toString().trim()
                if (s.isNotEmpty() && s.any { it.isLetterOrDigit() || it.code > 0x2E80 }) out.add(s)
                sb.setLength(0)
            }

            for (ch in text) {
                if (ch == '\n') {
                    flush()
                    continue
                }
                sb.append(ch)
                val hardBreak = ch in "。！？…；!?;"
                val softBreak = sb.length >= maxLen && ch in "，,、：:"
                if (hardBreak || softBreak || sb.length >= maxLen * 2) flush()
            }
            flush()
            return out
        }
    }
}
