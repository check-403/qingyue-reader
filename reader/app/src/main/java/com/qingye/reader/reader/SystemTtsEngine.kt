package com.qingye.reader.reader

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * 系统 TTS 引擎：用手机里装的 TTS（Google / 讯飞 / 厂商自带）。
 * 零体积，按句段队列送读避免超过 TextToSpeech.getMaxSpeechInputLength() 被截断。
 */
class SystemTtsEngine(private val context: Context) : TtsEngine {
    override var onFinished: (() -> Unit)? = null
    override var onSentence: ((String) -> Unit)? = null
    override var ready by mutableStateOf(false)
        private set
    override var playing by mutableStateOf(false)
        private set
    override var error by mutableStateOf<String?>(null)
        private set

    private var tts: TextToSpeech? = null
    private var pendingText: String? = null
    private var activeSession = 0
    private var uttSeq = 0
    private val queue = ArrayDeque<String>()
    private val pendingChunks = HashMap<String, String>()
    private var speed = 1.0f
    private var initialized = false
    private val handler = Handler(Looper.getMainLooper())

    override fun init() {
        if (initialized) return
        initialized = true
        error = null
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context.applicationContext) { status ->
            handler.post {
                val engine = instance ?: return@post
                if (tts !== engine) return@post
                if (status == TextToSpeech.SUCCESS) {
                    val lang = engine.setLanguage(Locale.CHINA)
                    if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                        error = "系统未安装中文语音"
                        ready = false
                        initialized = false
                        runCatching { engine.shutdown() }
                        if (tts === engine) tts = null
                    } else {
                        engine.setSpeechRate(speed)
                        engine.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                val parsed = parseUtteranceId(utteranceId) ?: return
                                val (session, _) = parsed
                                handler.post {
                                    if (session == activeSession && playing) {
                                        pendingChunks[utteranceId]?.let { chunk ->
                                            onSentence?.invoke(chunk)
                                        }
                                    }
                                }
                            }

                            override fun onDone(utteranceId: String?) {
                                val parsed = parseUtteranceId(utteranceId) ?: return
                                val (session, _) = parsed
                                handler.post {
                                    if (session == activeSession && playing) {
                                        pendingChunks.remove(utteranceId)
                                        enqueueUpTo(session, QUEUE_DEPTH)
                                        if (queue.isEmpty() && pendingChunks.isEmpty()) {
                                            playing = false
                                            onFinished?.invoke()
                                        }
                                    }
                                }
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                handleError(utteranceId)
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                handleError(utteranceId)
                            }

                            private fun handleError(utteranceId: String?) {
                                val parsed = parseUtteranceId(utteranceId) ?: return
                                val (session, _) = parsed
                                handler.post {
                                    if (session == activeSession) {
                                        queue.clear()
                                        pendingChunks.clear()
                                        playing = false
                                        error = "朗读中断"
                                    }
                                }
                            }
                        })
                        ready = true
                        error = null
                        pendingText?.let { text ->
                            pendingText = null
                            speak(text)
                        }
                    }
                } else {
                    error = "语音初始化失败"
                    ready = false
                    initialized = false
                    runCatching { engine.shutdown() }
                    if (tts === engine) tts = null
                }
            }
        }
        tts = instance
    }

    override fun setSpeed(rate: Float) {
        speed = rate.coerceIn(0.5f, 2.0f)
        if (ready) tts?.setSpeechRate(speed)
    }

    override fun speak(text: String) {
        val chunks = splitForSystemTts(text)
        if (chunks.isEmpty()) return
        init()
        if (!ready) {
            pendingText = text
            return
        }
        val engine = tts ?: return
        activeSession++
        val session = activeSession
        queue.clear()
        pendingChunks.clear()
        chunks.forEach { queue.addLast(it) }
        playing = true
        error = null
        engine.setSpeechRate(speed)
        enqueueChunk(engine, session, flush = true)
        enqueueUpTo(session, QUEUE_DEPTH)
    }

    override fun stop() {
        activeSession++
        playing = false
        pendingText = null
        queue.clear()
        pendingChunks.clear()
        runCatching { tts?.stop() }
    }

    override fun release() {
        stop()
        initialized = false
        ready = false
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun enqueueUpTo(session: Int, depth: Int) {
        val engine = tts ?: return
        while (pendingChunks.size < depth && queue.isNotEmpty()) {
            enqueueChunk(engine, session, flush = false)
        }
    }

    private fun enqueueChunk(engine: TextToSpeech, session: Int, flush: Boolean) {
        val chunk = queue.removeFirstOrNull() ?: return
        val id = "$session:${++uttSeq}"
        pendingChunks[id] = chunk
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val rc = engine.speak(chunk, mode, null, id)
        if (rc != TextToSpeech.SUCCESS) {
            pendingChunks.remove(id)
        }
    }

    private fun parseUtteranceId(id: String?): Pair<Int, Int>? {
        if (id.isNullOrBlank()) return null
        val sep = id.indexOf(':')
        if (sep <= 0) return null
        val session = id.substring(0, sep).toIntOrNull() ?: return null
        val seq = id.substring(sep + 1).toIntOrNull() ?: return null
        return session to seq
    }

    companion object {
        private const val QUEUE_DEPTH = 2

        /**
         * 将长章切分为不超过 [maxChunkLen] 字符的可朗读片段，
         * 避免系统 TextToSpeech.getMaxSpeechInputLength()（通常 4000 字）静默截断。
         */
        internal fun splitForSystemTts(text: String, maxChunkLen: Int = 800): List<String> {
            val limit = maxChunkLen.coerceAtLeast(1)
            val out = ArrayList<String>()

            fun isSpeakable(s: String): Boolean =
                s.any { it.isLetterOrDigit() || it.code > 0x2E80 }

            fun emitSentence(raw: String) {
                var s = raw.trim()
                while (s.isNotEmpty()) {
                    if (s.length <= limit) {
                        if (isSpeakable(s)) out.add(s)
                        return
                    }
                    var cut = -1
                    for (i in (limit - 1) downTo (limit / 2).coerceAtLeast(0)) {
                        if (s[i] in "，,、：:") {
                            cut = i + 1
                            break
                        }
                    }
                    if (cut <= 0) cut = limit
                    val piece = s.substring(0, cut).trim()
                    if (piece.isNotEmpty() && isSpeakable(piece)) out.add(piece)
                    s = s.substring(cut).trimStart()
                }
            }

            val sb = StringBuilder()
            fun flush() {
                if (sb.isNotEmpty()) {
                    emitSentence(sb.toString())
                    sb.setLength(0)
                }
            }

            for (ch in text) {
                if (ch == '\n') {
                    flush()
                    continue
                }
                sb.append(ch)
                if (ch in "。！？…；!?;") {
                    flush()
                } else if (sb.length >= limit && ch in "，,、：:") {
                    flush()
                } else if (sb.length >= limit * 2) {
                    flush()
                }
            }
            flush()
            return out
        }
    }
}
