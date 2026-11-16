package com.qingye.reader.reader

/**
 * 朗读与前台服务之间的桥。
 *
 * 播放本身留在阅读页里（引擎和 AudioTrack 都是 Compose 持有的实例），服务只负责
 * 「让进程活过锁屏」以及通知栏 / 锁屏 / 耳机键的遥控。所以这里只有两类东西：
 *
 *  - 服务要显示的状态：[playing] / [title] / [subtitle]
 *  - 服务要回调到界面的动作：暂停、继续、停止、上/下一章
 *
 * 动作可能为 null（界面上没有阅读页，比如进程被重建后），此时服务会自己收摊，
 * 不会留下一个点了没反应的通知。
 */
object ReadAloudBus {
    @Volatile var playing = false
    @Volatile var title = ""
    @Volatile var subtitle = ""

    var onPlay: (() -> Unit)? = null
    var onPause: (() -> Unit)? = null
    var onStop: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null

    /** 离开阅读页时清空，避免服务回调到已经销毁的界面 */
    fun clearActions() {
        onPlay = null
        onPause = null
        onStop = null
        onNext = null
        onPrev = null
    }
}
