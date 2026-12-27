package com.qingye.reader.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.qingye.reader.MainActivity
import com.qingye.reader.R

/**
 * 朗读前台服务。
 *
 * 它不合成语音、也不持有 AudioTrack —— 播放仍在阅读页（引擎是 Compose 里的实例）。
 * 这个服务只做四件事：
 *
 *  1. 以前台服务身份让进程活过锁屏 / 切后台，朗读不再被 Activity 的 ON_STOP 掐断
 *  2. 通知栏 / 锁屏 / 耳机键的遥控：MediaSession + Notification.MediaStyle
 *  3. 播放期间持有 PARTIAL_WAKE_LOCK，否则屏幕熄灭后 CPU 睡了会让 AudioTrack 断流
 *  4. 音频焦点：来电或别的应用抢占时自动暂停，拿回焦点后恢复
 *
 * 遥控动作经 [ReadAloudBus] 回到阅读页执行；通知上的显示内容也由该桥推进来。
 */
class ReadAloudService : Service() {

    private var session: MediaSession? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var audioManager: AudioManager? = null
    private var hasFocus = false

    /** 被瞬时打断（来电、导航播报）时记一笔，拿到焦点后自动续上 */
    private var resumeOnGain = false
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        running = true
        createChannel()
        audioManager = getSystemService(AudioManager::class.java)
        session = MediaSession(this, "QingYueReadAloud").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    val cb = ReadAloudBus.onPlay ?: return shutdown()
                    ReadAloudBus.playing = true
                    cb.invoke()
                    refresh()
                }

                override fun onPause() {
                    val cb = ReadAloudBus.onPause ?: return shutdown()
                    ReadAloudBus.playing = false
                    cb.invoke()
                    refresh()
                }

                override fun onStop() {
                    val cb = ReadAloudBus.onStop ?: return shutdown()
                    cb.invoke()
                }

                override fun onSkipToNext() {
                    val cb = ReadAloudBus.onNext ?: return shutdown()
                    cb.invoke()
                    refresh()
                }

                override fun onSkipToPrevious() {
                    val cb = ReadAloudBus.onPrev ?: return shutdown()
                    cb.invoke()
                    refresh()
                }
            }, Handler(Looper.getMainLooper()))
            setSessionActivity(contentIntent())
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android 12+ 要求 startForegroundService() 之后必须先调用 startForeground() 才能 stopSelf()
        if (intent?.action == ACTION_START || !foregroundStarted) {
            ensureForeground()
        }
        // 已经收摊却又来了一条指令（典型是停止瞬间界面推来的 ACTION_UPDATE）：
        // 直接忽略并结束，否则 stopSelf 之后又被 startService 救活，通知永远撤不掉。
        if (!running || !startRequested) {
            ensureForeground()
            shutdown()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            // 通知栏的「停止」：先让界面做清理（停引擎、清高亮、存进度），
            // 界面清理时会再发 ACTION_CLOSE 回来收摊，两个动作不会互相递归。
            ACTION_STOP -> {
                val cb = ReadAloudBus.onStop
                if (cb != null) cb.invoke() else shutdown()
                return START_NOT_STICKY
            }
            // 界面主动停止，直接收
            ACTION_CLOSE -> {
                shutdown()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                val playing = ReadAloudBus.playing
                val cb = if (playing) ReadAloudBus.onPause else ReadAloudBus.onPlay
                if (cb == null) return shutdown().let { START_NOT_STICKY }
                ReadAloudBus.playing = !playing
                cb.invoke()
            }
            ACTION_NEXT -> ReadAloudBus.onNext?.invoke() ?: return shutdown().let { START_NOT_STICKY }
            ACTION_PREV -> ReadAloudBus.onPrev?.invoke() ?: return shutdown().let { START_NOT_STICKY }
        }
        refresh()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 从最近任务里划掉应用：不留下一个无人接管的通知
        ReadAloudBus.onStop?.invoke()
        shutdown()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        startRequested = false
        foregroundStarted = false
        releaseWake()
        abandonFocus()
        session?.isActive = false
        session?.release()
        session = null
        super.onDestroy()
    }

    private fun ensureForeground() {
        if (foregroundStarted) return
        val notification = buildNotification(ReadAloudBus.playing)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        )
        foregroundStarted = true
    }

    /** 通知、锁屏状态、唤醒锁、音频焦点全部按当前 [ReadAloudBus] 状态刷新一遍 */
    private fun refresh() {
        val playing = ReadAloudBus.playing
        val notification = buildNotification(playing)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        )
        foregroundStarted = true
        updateSession(playing)
        if (playing) {
            acquireWake()
            requestFocus()
        } else {
            releaseWake()
            if (!resumeOnGain) abandonFocus()
        }
    }

    private fun buildNotification(playing: Boolean): Notification {
        val title = ReadAloudBus.title.ifBlank { "青阅" }
        val subtitle = ReadAloudBus.subtitle
        // 用平台 Notification.MediaStyle 而不是 androidx.media 的版本：
        // minSdk 26 已经自带，省掉一个只为通知样式而引入的依赖
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_read_aloud)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent())
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(action(R.drawable.ic_prev, "上一章", ACTION_PREV, 11))
            .addAction(
                action(
                    if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                    if (playing) "暂停" else "继续",
                    ACTION_TOGGLE,
                    12
                )
            )
            .addAction(action(R.drawable.ic_next, "下一章", ACTION_NEXT, 13))
            .addAction(action(R.drawable.ic_stop, "停止", ACTION_STOP, 14))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun action(icon: Int, label: String, action: String, code: Int): Notification.Action =
        Notification.Action.Builder(
            Icon.createWithResource(this, icon),
            label,
            actionIntent(action, code)
        ).build()

    private fun updateSession(playing: Boolean) {
        val s = session ?: return
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, ReadAloudBus.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, ReadAloudBus.subtitle)
                .build()
        )
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    if (playing) 1f else 0f
                )
                .build()
        )
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        10,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun actionIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this,
        code,
        Intent(this, ReadAloudService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        // 早期调试版用的 read_aloud 是 IMPORTANCE_LOW，ColorOS 这类 ROM 会把低优先级通知
        // 折叠进「静音通知」，媒体控制条根本点不到。这里换新 id 并删掉旧通道（一次性迁移）。
        nm.deleteNotificationChannel("read_aloud")
        nm.createNotificationChannel(
            // 重要性必须 DEFAULT：LOW 在国产 ROM 上会被隐藏，而这条通知是唯一的遥控入口。
            // 通道本身关掉了声音与振动，DEFAULT 不会响。
            NotificationChannel(CHANNEL_ID, "朗读", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "锁屏与通知栏的朗读控制"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    private fun acquireWake() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QingYue:readAloud").apply {
            setReferenceCounted(false)
            // 上限 6 小时：防止异常路径忘记释放把电池耗干
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWake() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private fun requestFocus() {
        if (hasFocus) return
        val am = audioManager ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        hasFocus = false
                        resumeOnGain = false
                        abandonFocus()
                        ReadAloudBus.onPause?.invoke()
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        hasFocus = false
                        resumeOnGain = ReadAloudBus.playing
                        if (resumeOnGain) ReadAloudBus.onPause?.invoke()
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        hasFocus = true
                        if (resumeOnGain) {
                            resumeOnGain = false
                            ReadAloudBus.onPlay?.invoke()
                        }
                    }
                }
            }, Handler(Looper.getMainLooper()))
            .build()
        focusRequest = req
        hasFocus = am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        val am = audioManager ?: return
        focusRequest?.let { am.abandonAudioFocusRequest(it) }
        focusRequest = null
        hasFocus = false
    }

    private fun shutdown() {
        // 先落旗再停：running=false 之后 update() 不再发启动请求，晚到的指令也会被上面的判断挡掉
        running = false
        startRequested = false
        foregroundStarted = false
        releaseWake()
        abandonFocus()
        ReadAloudBus.playing = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "read_aloud_v2"
        private const val NOTIFICATION_ID = 41

        private const val ACTION_START = "com.qingye.reader.action.READ_ALOUD_START"
        private const val ACTION_UPDATE = "com.qingye.reader.action.READ_ALOUD_UPDATE"
        private const val ACTION_CLOSE = "com.qingye.reader.action.READ_ALOUD_CLOSE"
        private const val ACTION_STOP = "com.qingye.reader.action.READ_ALOUD_STOP"
        private const val ACTION_TOGGLE = "com.qingye.reader.action.READ_ALOUD_TOGGLE"
        private const val ACTION_NEXT = "com.qingye.reader.action.READ_ALOUD_NEXT"
        private const val ACTION_PREV = "com.qingye.reader.action.READ_ALOUD_PREV"

        /** 服务是否活着。界面据此决定用 startForegroundService 还是给已运行的服务发更新 */
        @Volatile
        var running = false
            private set

        @Volatile
        private var startRequested = false

        fun start(context: Context) {
            startRequested = true
            if (running) {
                update(context)
                return
            }
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ReadAloudService::class.java).setAction(ACTION_START)
                )
            }
        }

        /** 只更新通知状态，不启动服务；服务没跑时什么也不做（避免后台启动限制） */
        fun update(context: Context) {
            if (!running) return
            runCatching {
                context.startService(
                    Intent(context, ReadAloudService::class.java).setAction(ACTION_UPDATE)
                )
            }
        }

        fun stop(context: Context) {
            startRequested = false
            if (!running) return
            runCatching {
                context.startService(
                    Intent(context, ReadAloudService::class.java).setAction(ACTION_CLOSE)
                )
            }
        }
    }
}
