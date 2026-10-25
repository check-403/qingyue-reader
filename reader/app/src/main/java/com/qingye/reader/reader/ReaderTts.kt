package com.qingye.reader.reader

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

class ReaderTts(private val context: Context) {
    var onFinished: (() -> Unit)? = null
    var ready by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var tts: TextToSpeech? = null
    private var pending: String? = null
    private var currentId = 0
    private var initialized = false
    private val handler = Handler(Looper.getMainLooper())

    fun init() {
        if (initialized) return
        initialized = true
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val lang = engine.setLanguage(Locale.CHINA)
                if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                    error = "系统未安装中文语音"
                    ready = false
                } else {
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            val id = utteranceId?.toIntOrNull() ?: return
                            handler.post {
                                if (id == currentId && playing) {
                                    playing = false
                                    onFinished?.invoke()
                                }
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            handler.post {
                                if (utteranceId?.toIntOrNull() == currentId) {
                                    playing = false
                                    error = "朗读中断"
                                }
                            }
                        }
                    })
                    ready = true
                    pending?.let { text ->
                        pending = null
                        speak(text)
                    }
                }
            } else {
                error = "语音初始化失败"
                ready = false
            }
        }
    }

    fun setSpeed(speed: Float) {
        tts?.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
    }

    fun speak(text: String) {
        init()
        if (text.isBlank()) return
        if (!ready) {
            pending = text
            return
        }
        currentId++
        playing = true
        error = null
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, currentId.toString())
    }

    fun stop() {
        currentId++
        playing = false
        pending = null
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
    }
}
