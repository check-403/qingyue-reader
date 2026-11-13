package com.qingye.reader

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.qingye.reader.reader.SherpaTtsEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 在真机上验证内置离线语音链路：模型加载 → 合成 → 音频有效。
 * 跑法：./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class SherpaTtsSmokeTest {

    @Test
    fun synthesizeChinese() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.filesDir, "tts/xiao_ya").apply { mkdirs() }
        for (name in listOf(MODEL, "lexicon.txt", "tokens.txt")) {
            val out = File(dir, name)
            if (!out.exists() || out.length() == 0L) {
                ctx.assets.open("tts/$name").use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
            }
        }

        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = File(dir, MODEL).absolutePath,
                    lexicon = File(dir, "lexicon.txt").absolutePath,
                    tokens = File(dir, "tokens.txt").absolutePath,
                ),
                numThreads = 2,
            ),
            maxNumSentences = 1,
        )

        val loadStart = System.currentTimeMillis()
        val tts = OfflineTts(assetManager = null, config = config)
        val loadMs = System.currentTimeMillis() - loadStart
        Log.i(TAG, "load=${loadMs}ms sampleRate=${tts.sampleRate()} speakers=${tts.numSpeakers()}")

        val text = "床前明月光，疑是地上霜。举头望明月，低头思故乡。"
        val genStart = System.currentTimeMillis()
        val audio = tts.generate(text, sid = 0, speed = 1.0f)
        val genMs = System.currentTimeMillis() - genStart

        val durationSec = if (audio.sampleRate > 0) audio.samples.size.toFloat() / audio.sampleRate else 0f
        var energy = 0.0
        var peak = 0f
        for (s in audio.samples) {
            energy += s.toDouble() * s
            if (abs(s) > peak) peak = abs(s)
        }
        val rms = if (audio.samples.isEmpty()) 0.0 else sqrt(energy / audio.samples.size)
        Log.i(
            TAG,
            "gen=${genMs}ms samples=${audio.samples.size} rate=${audio.sampleRate} " +
                "dur=${durationSec}s rms=$rms peak=$peak chars=${text.length}"
        )

        // 留一份 wav 供人工试听
        runCatching {
            val wav = File(ctx.getExternalFilesDir(null), "tts-smoke.wav")
            audio.save(wav.absolutePath)
            Log.i(TAG, "wav=${wav.absolutePath} size=${wav.length()}")
        }

        assertTrue("没有产出音频", audio.samples.isNotEmpty())
        assertTrue("采样率异常: ${audio.sampleRate}", audio.sampleRate >= 16000)
        // 24 个汉字正常应念 3 秒以上
        assertTrue("时长过短: ${durationSec}s", durationSec > 2.0f)
        assertTrue("音频是静音: rms=$rms", rms > 0.01)
        assertTrue("峰值异常: $peak", peak > 0.1f)

        tts.release()
    }

    /**
     * 走完整播放链路：SherpaTtsEngine.init → speak → AudioTrack 阻塞写入。
     * 断言「确实按实时时长播完了」，能覆盖 AudioTrack 建轨失败、PCM 格式不支持这类问题。
     */
    @Test
    fun enginePlaysThroughAudioTrack() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = SherpaTtsEngine(ctx)
        engine.init()

        val readyDeadline = System.currentTimeMillis() + 30_000
        while (!engine.ready && engine.error == null && System.currentTimeMillis() < readyDeadline) {
            Thread.sleep(100)
        }
        assertTrue("引擎未就绪: ${engine.error}", engine.ready)

        val sentences = java.util.Collections.synchronizedList(ArrayList<String>())
        engine.onSentence = { s -> sentences.add(s) }
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        engine.onFinished = { finished.set(true) }

        val start = System.currentTimeMillis()
        engine.speak("床前明月光，疑是地上霜。举头望明月，低头思故乡。")
        val deadline = start + 60_000
        while (!finished.get() && engine.error == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }
        val elapsed = System.currentTimeMillis() - start
        Log.i(TAG, "played=${elapsed}ms sentences=${sentences.size} error=${engine.error}")

        assertTrue("朗读报错: ${engine.error}", engine.error == null)
        assertTrue("没有念完", finished.get())
        // 24 字 ≈ 5.5 秒音频，写入是阻塞的，耗时应与之接近
        assertTrue("播放耗时异常: ${elapsed}ms（24 字应约 6 秒）", elapsed > 5_000)
        assertTrue("句子数异常: ${sentences.size}", sentences.size >= 2)
        engine.release()
    }

    companion object {
        private const val TAG = "TtsSmoke"
        private const val MODEL = "zh_CN-xiao_ya-medium.onnx"
    }
}
