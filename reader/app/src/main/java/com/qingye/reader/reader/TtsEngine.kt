package com.qingye.reader.reader

/**
 * 朗读引擎抽象。
 *
 * 两个实现：
 * - [SystemTtsEngine]  走手机系统的 TTS 引擎，零体积，但音色/是否可用取决于设备
 * - [SherpaTtsEngine]  内置 sherpa-onnx + 中文 VITS 模型，完全离线、不依赖系统
 *
 * UI 只认 ready / playing / error 三个状态和 speak / stop 两个动作，
 * 换引擎不需要改阅读页。
 */
interface TtsEngine {
    val ready: Boolean
    val playing: Boolean
    val error: String?

    /** 一整个章节念完时回调，用于自动续下一章 */
    var onFinished: (() -> Unit)?

    /**
     * 每开始念一句回调一次（句级进度）。**回调在主线程**。
     * 内置引擎逐句合成，能精确给出边界；系统引擎拿不到句边界，不会回调。
     */
    var onSentence: ((String) -> Unit)?

    fun init()

    /** 语速倍数，1.0 为正常 */
    fun setSpeed(rate: Float)

    fun speak(text: String)

    fun stop()

    fun release()
}
