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

/**
 * 系统 TTS 引擎：用手机里装的 TTS（Google / 讯飞 / 厂商自带）。
 * 零体积，但音色、是否可用完全取决于设备；拿不到句边界，所以不回调 onSentence。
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
    private var pending: String? = null
    private var currentId = 0
    private var initialized = false
    private val handler = Handler(Looper.getMainLooper())

    override fun init() {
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

    override fun setSpeed(rate: Float) {
        tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
    }

    override fun speak(text: String) {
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

    override fun stop() {
        currentId++
        playing = false
        pending = null
        runCatching { tts?.stop() }
    }

    override fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
    }
}
