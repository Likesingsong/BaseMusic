/**
 * 音乐播放服务
 *
 * 该文件是整个音乐播放器的核心，实现了后台音乐播放功能。
 * 继承自 Android 的 Service 组件，可以在应用退到后台时继续播放音乐。
 *
 * 【知识点：Service 与 Foreground Service】
 * - 普通 Service：在后台运行，但系统可能在内存不足时杀死它
 * - 前台 Service（Foreground Service）：通过显示常驻通知来提高优先级，
 *   系统几乎不会杀死它，适合音乐播放、导航等需要持续运行的任务
 *
 * 前台 Service 的使用步骤：
 *   1. 在 onCreate() 中调用 startForeground(id, notification)
 *   2. 在 AndroidManifest 中声明 FOREGROUND_SERVICE 权限
 *   3. 在 AndroidManifest 中为 service 标签添加 foregroundServiceType
 *   4. Android 12+ 还需要在运行时请求相应权限
 *
 * 【知识点：MediaPlayer】
 * Android 提供的音视频播放核心类，支持本地和网络媒体。
 * 生命周期：Idle → Initialized → Prepared → Started → Paused → Stopped → Released
 *
 * 关键方法：
 *   - setDataSource(): 设置数据源（文件路径、URI 等）
 *   - prepareAsync():  异步准备（不阻塞主线程，推荐）
 *   - start():         开始播放
 *   - pause():         暂停播放
 *   - seekTo():        跳转到指定位置
 *   - release():       释放资源（必须调用，否则内存泄漏）
 *
 * 【知识点：Audio Focus（音频焦点）】
 * Android 的音频焦点机制确保同一时间只有一个应用播放音频。
 * 当电话来电、其他应用播放音频时，系统会通知当前持有焦点的应用。
 *
 * 焦点类型：
 *   - AUDIOFOCUS_GAIN:         获得永久焦点（适合音乐播放）
 *   - AUDIOFOCUS_LOSS:         永久失去焦点（应停止播放）
 *   - AUDIOFOCUS_LOSS_TRANSIENT:  临时失去焦点（如通知声，应暂停）
 *   - AUDIOFOCUS_GAIN:         重新获得焦点（可恢复播放）
 *
 * 【知识点：MediaSession】
 * Android 5.0 引入的媒体会话框架，用于与系统媒体控制集成：
 *   - 锁屏/通知栏媒体控制
 *   - 蓝牙耳机按键控制
 *   - Android Wear/Android Auto 集成
 *
 * 【知识点：组件间通信——Broadcast】
 * 本项目中 MusicService 与 MainActivity 通过广播通信：
 *   - Service → Activity: 发送 ACTION_UPDATE_UI 广播，携带播放状态
 *   - Activity → Service: 通过 startService() 传递 Action Intent
 *   - 通知栏 → Service: 通过 NotificationReceiver 转发控制命令
 */
package com.example.basemusic.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.basemusic.MainActivity
import com.example.basemusic.R
import com.example.basemusic.data.Song
import com.example.basemusic.receiver.NotificationReceiver

/**
 * 音乐播放前台服务
 *
 * 职责：
 *   1. 管理 MediaPlayer 的生命周期（创建、播放、暂停、释放）
 *   2. 处理播放控制命令（播放/暂停、上一首、下一首、跳转）
 *   3. 管理音频焦点（请求、释放、响应焦点变化）
 *   4. 显示和更新前台通知
 *   5. 通过广播向 MainActivity 同步播放状态
 */
class MusicService : Service() {

    companion object {
        // 通知渠道 ID，用于 Android 8.0+ 的通知分类
        const val CHANNEL_ID = "music_channel"
        // 前台通知 ID，必须在整个应用中唯一
        const val NOTIFICATION_ID = 1

        // 以下为 Intent Action 常量，用于组件间通信
        // Activity 和 NotificationReceiver 通过这些 Action 向 Service 发送命令
        const val ACTION_PLAY_PAUSE = "com.example.basemusic.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.basemusic.ACTION_NEXT"
        const val ACTION_PREVIOUS = "com.example.basemusic.ACTION_PREVIOUS"
        const val ACTION_STOP = "com.example.basemusic.ACTION_STOP"
        const val ACTION_SEEK = "com.example.basemusic.ACTION_SEEK"
        // 获取当前播放位置（用于 SeekBar 进度更新）
        const val ACTION_GET_POSITION = "com.example.basemusic.ACTION_GET_POSITION"

        // Intent Extra 键名
        const val EXTRA_SONG_LIST = "song_list"
        const val EXTRA_SONG_INDEX = "song_index"
        const val EXTRA_SEEK_POSITION = "seek_position"

        /**
         * 服务是否正在运行的标志
         * 使用 private set 确保只有本类可以修改，外部只读
         * MainActivity 通过此标志判断是否需要启动 SeekBar 更新
         */
        var isRunning = false
            private set
    }

    // MediaPlayer 实例，nullable 因为在服务销毁时需要释放置空
    private var mediaPlayer: MediaPlayer? = null
    // 当前播放列表
    private var songList: List<Song> = emptyList()
    // 当前播放歌曲在列表中的索引，-1 表示未播放
    private var currentIndex: Int = -1
    // 当前是否正在播放
    private var isPlaying: Boolean = false
    // MediaSession 实例，用于与系统媒体控制集成
    private var mediaSession: MediaSessionCompat? = null
    // 通知栏按钮点击的广播接收器
    private var notificationReceiver: NotificationReceiver? = null
    // 音频管理器，用于请求/释放音频焦点
    private var audioManager: AudioManager? = null
    // Android 8.0+ 的音频焦点请求对象
    private var audioFocusRequest: AudioFocusRequest? = null
    // 当前是否持有音频焦点
    private var hasAudioFocus: Boolean = false

    /**
     * 音频焦点变化监听器
     *
     * 当其他应用请求音频焦点时，系统会回调此监听器。
     * 典型场景：来电、闹钟、其他音乐应用播放
     *
     * 处理策略：
     *   - AUDIOFOCUS_LOSS:          永久失去焦点 → 暂停播放
     *   - AUDIOFOCUS_LOSS_TRANSIENT: 临时失去焦点 → 暂停播放
     *   - AUDIOFOCUS_GAIN:          重新获得焦点 → 恢复播放
     */
    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                // 永久失去焦点（如另一个音乐应用开始播放）
                pausePlayback()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // 临时失去焦点（如通知声、来电）
                pausePlayback()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                // 重新获得焦点，恢复播放
                if (hasAudioFocus) {
                    resumePlayback()
                }
            }
        }
    }

    /**
     * 服务创建时调用（仅一次）
     *
     * 初始化工作：
     *   1. 设置运行标志
     *   2. 创建通知渠道（Android 8.0+ 必须）
     *   3. 获取 AudioManager 实例
     *   4. 注册通知栏控制按钮的广播接收器
     *   5. 初始化 MediaSession
     */
    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createNotificationChannel()
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager

        // 注册广播接收器，监听通知栏按钮的点击事件
        // 使用 ContextCompat.registerReceiver 兼容 Android 13+ 的 RECEIVER_EXPORTED 要求
        notificationReceiver = NotificationReceiver()
        val filter = IntentFilter().apply {
            addAction(ACTION_PLAY_PAUSE)
            addAction(ACTION_NEXT)
            addAction(ACTION_PREVIOUS)
            addAction(ACTION_STOP)
        }
        ContextCompat.registerReceiver(this, notificationReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        // 初始化 MediaSession，设置回调以响应系统媒体控制
        mediaSession = MediaSessionCompat(this, "MusicService").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    togglePlayPause()
                }

                override fun onPause() {
                    togglePlayPause()
                }

                override fun onSkipToNext() {
                    playNext()
                }

                override fun onSkipToPrevious() {
                    playPrevious()
                }

                override fun onSeekTo(pos: Long) {
                    mediaPlayer?.seekTo(pos.toInt())
                }

                override fun onStop() {
                    stopSelf()
                }
            })
        }
    }

    /**
     * 每次通过 startService() 启动服务时调用
     *
     * 根据 Intent 的 action 字段分发不同的处理逻辑：
     *   - ACTION_PLAY_PAUSE:  切换播放/暂停
     *   - ACTION_NEXT:        下一首
     *   - ACTION_PREVIOUS:    上一首
     *   - ACTION_STOP:        停止服务
     *   - ACTION_SEEK:        跳转到指定位置
     *   - ACTION_GET_POSITION: 返回当前播放位置
     *   - 其他（无 action）:   初始播放请求，携带歌曲列表和索引
     *
     * 【知识点：START_NOT_STICKY】
     * 返回值表示服务被系统杀死后不会自动重启。
     * 对于音乐播放器，这是合理的选择——用户需要主动重新播放。
     * 其他选项：START_STICKY（自动重启）、START_REDELIVER_INTENT（重启并重传最后一个 Intent）
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_NEXT -> playNext()
            ACTION_PREVIOUS -> playPrevious()
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SEEK -> {
                val position = intent.getIntExtra(EXTRA_SEEK_POSITION, 0)
                mediaPlayer?.seekTo(position)
            }
            // 获取当前播放位置，通过广播返回给 MainActivity
            ACTION_GET_POSITION -> {
                val currentPosition = mediaPlayer?.currentPosition ?: 0
                val duration = mediaPlayer?.duration ?: 0
                sendBroadcast(Intent(MainActivity.ACTION_UPDATE_UI).apply {
                    putExtra(MainActivity.EXTRA_SEEK_POSITION, currentPosition)
                    putExtra(MainActivity.EXTRA_DURATION, duration)
                })
            }
            // 无 action 时为初始播放请求
            else -> {
                // 从 Intent 中提取歌曲列表（兼容不同 API 版本）
                @Suppress("DEPRECATION")
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(EXTRA_SONG_LIST, Song::class.java)
                } else {
                    intent.getParcelableArrayListExtra(EXTRA_SONG_LIST)
                }
                val index = intent.getIntExtra(EXTRA_SONG_INDEX, 0)

                if (!list.isNullOrEmpty()) {
                    songList = list
                    playSong(index)
                }
            }
        }

        return START_NOT_STICKY
    }

    /**
     * 请求音频焦点
     *
     * 【知识点：AudioFocusRequest】
     * Android 8.0 (API 26) 引入了 AudioFocusRequest.Builder，
     * 要求明确指定音频属性（用途和内容类型），
     * 系统根据这些属性智能决定如何处理焦点请求。
     *
     * 旧版本使用 requestAudioFocus(listener, streamType, durationHint)
     *
     * @return true 表示成功获取焦点，false 表示获取失败
     */
    private fun requestAudioFocus(): Boolean {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Android 8.0+ 使用 AudioFocusRequest.Builder
            audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)         // 媒体用途
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC) // 音乐内容
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusChangeListener)
                .build()
            audioManager?.requestAudioFocus(audioFocusRequest!!) ?: AudioManager.AUDIOFOCUS_REQUEST_FAILED
        } else {
            // Android 8.0 以下使用旧 API
            @Suppress("DEPRECATION")
            audioManager?.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) ?: AudioManager.AUDIOFOCUS_REQUEST_FAILED
        }
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasAudioFocus
    }

    /**
     * 释放音频焦点
     *
     * 在停止播放或服务销毁时调用，允许其他应用获取音频焦点。
     */
    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager?.abandonAudioFocus(audioFocusChangeListener)
        }
        hasAudioFocus = false
    }

    /**
     * 播放指定索引的歌曲
     *
     * 完整流程：
     *   1. 检查索引有效性
     *   2. 请求音频焦点
     *   3. 释放旧的 MediaPlayer（避免内存泄漏）
     *   4. 创建新 MediaPlayer 并设置数据源
     *   5. 异步准备（prepareAsync），准备完成后开始播放
     *   6. 更新通知和 MediaSession 状态
     *   7. 通过广播通知 MainActivity 更新 UI
     *
     * 【知识点：prepareAsync vs prepare】
     * - prepare():   同步准备，会阻塞调用线程，可能导致 ANR
     * - prepareAsync(): 异步准备，不阻塞线程，通过 OnPreparedListener 回调通知
     * 对于网络流媒体或大文件，必须使用 prepareAsync()
     */
    private fun playSong(index: Int) {
        if (index < 0 || index >= songList.size) return

        // 请求音频焦点，失败则不播放
        if (!requestAudioFocus()) return

        // 释放旧的 MediaPlayer 实例
        // 每次播放新歌都需要重新创建，因为 MediaPlayer 不能重复 setDataSource
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer()

        try {
            mediaPlayer?.apply {
                // 设置数据源：使用内容 URI 播放
                setDataSource(this@MusicService, songList[index].uri)
                // 异步准备，不阻塞主线程
                prepareAsync()

                // 准备完成回调——此时可以开始播放
                setOnPreparedListener { mp ->
                    mp.start()
                    this@MusicService.isPlaying = true
                    this@MusicService.currentIndex = index
                    // 更新前台通知（显示当前歌曲信息）
                    updateNotification()
                    // 更新 MediaSession 播放状态
                    updateMediaSessionState(PlaybackStateCompat.STATE_PLAYING)
                    // 广播通知 Activity 更新 UI
                    sendBroadcast(Intent(MainActivity.ACTION_UPDATE_UI).apply {
                        putExtra(MainActivity.EXTRA_IS_PLAYING, true)
                        putExtra(MainActivity.EXTRA_CURRENT_INDEX, this@MusicService.currentIndex)
                    })
                }

                // 播放完成回调——自动播放下一首
                setOnCompletionListener {
                    playNext()
                }

                // 错误回调——标记错误状态，返回 true 表示已处理
                setOnErrorListener { _, _, _ ->
                    this@MusicService.isPlaying = false
                    updateMediaSessionState(PlaybackStateCompat.STATE_ERROR)
                    true
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            mediaPlayer?.release()
            mediaPlayer = null
            isPlaying = false
        }
    }

    /**
     * 切换播放/暂停状态
     */
    private fun togglePlayPause() {
        if (mediaPlayer == null) return

        if (isPlaying) {
            pausePlayback()
        } else {
            resumePlayback()
        }
    }

    /**
     * 暂停播放
     *
     * 暂停后更新通知图标和 MediaSession 状态，
     * 并通过广播通知 Activity 更新播放按钮图标。
     */
    private fun pausePlayback() {
        if (mediaPlayer?.isPlaying == true) {
            mediaPlayer?.pause()
        }
        isPlaying = false
        updateNotification()
        updateMediaSessionState(PlaybackStateCompat.STATE_PAUSED)
        sendBroadcast(Intent(MainActivity.ACTION_UPDATE_UI).apply {
            putExtra(MainActivity.EXTRA_IS_PLAYING, false)
            putExtra(MainActivity.EXTRA_CURRENT_INDEX, currentIndex)
        })
    }

    /**
     * 恢复播放
     *
     * 恢复前需要重新请求音频焦点（可能已被其他应用抢占）。
     */
    private fun resumePlayback() {
        if (mediaPlayer == null) return
        if (!requestAudioFocus()) return

        mediaPlayer?.start()
        isPlaying = true
        updateNotification()
        updateMediaSessionState(PlaybackStateCompat.STATE_PLAYING)
        sendBroadcast(Intent(MainActivity.ACTION_UPDATE_UI).apply {
            putExtra(MainActivity.EXTRA_IS_PLAYING, true)
            putExtra(MainActivity.EXTRA_CURRENT_INDEX, currentIndex)
        })
    }

    /**
     * 播放下一首
     *
     * 使用取模运算实现循环播放：当到达列表末尾时回到第一首
     */
    private fun playNext() {
        if (songList.isEmpty()) return
        val nextIndex = (currentIndex + 1) % songList.size
        playSong(nextIndex)
    }

    /**
     * 播放上一首
     *
     * 当当前索引为 0 时，跳到列表最后一首（循环播放）
     */
    private fun playPrevious() {
        if (songList.isEmpty()) return
        val prevIndex = if (currentIndex - 1 < 0) songList.size - 1 else currentIndex - 1
        playSong(prevIndex)
    }

    /**
     * 更新 MediaSession 的播放状态
     *
     * MediaSession 的状态会影响：
     *   - 锁屏界面的播放控制按钮
     *   - 蓝牙设备的播放状态显示
     *   - 系统媒体控制面板
     *
     * @param state PlaybackStateCompat 中的状态常量
     */
    private fun updateMediaSessionState(state: Int) {
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                            PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                            PlaybackStateCompat.ACTION_SEEK_TO
                )
                .setState(state, mediaPlayer?.currentPosition?.toLong() ?: 0L, 1.0f)
                .build()
        )
    }

    /**
     * 创建通知渠道
     *
     * 【知识点：NotificationChannel】
     * Android 8.0 (API 26) 引入通知渠道机制，用户可以按渠道管理通知行为。
     * 必须在发送通知前创建渠道，否则通知不会显示。
     *
     * IMPORTANCE_LOW: 低重要度——不发出声音，不弹出悬浮通知
     * 适合音乐播放通知：用户不需要被声音打扰，但需要看到控制按钮
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_description)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * 更新前台通知
     *
     * 通知包含：
     *   - 歌曲标题和艺术家
     *   - 上一首、播放/暂停、下一首、停止按钮
     *   - MediaStyle 样式（折叠时显示 3 个按钮）
     *   - 点击通知内容区域打开 MainActivity
     *
     * 【知识点：PendingIntent】
     * PendingIntent 是对 Intent 的封装，允许其他应用在将来执行此 Intent。
     * 因为通知由系统进程管理，系统需要代替本应用执行 Intent。
     *
     * FLAG_IMMUTABLE: Intent 内容不可修改（Android 12+ 强制要求）
     * FLAG_UPDATE_CURRENT: 如果已存在相同的 PendingIntent，更新其 Extra 数据
     *
     * 【知识点：NotificationCompat.MediaStyle】
     * 专为媒体播放设计的通知样式，支持：
     *   - 折叠时显示紧凑控制按钮（setShowActionsInCompactView）
     *   - 关联 MediaSession 以显示播放进度
     *   - 锁屏界面媒体控制
     */
    private fun updateNotification() {
        val song = if (currentIndex in songList.indices) songList[currentIndex] else null

        // 点击通知内容区域打开 MainActivity
        val contentIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this, 0, contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 通知栏按钮的 PendingIntent
        // setPackage(packageName) 确保广播只发送给本应用的接收器
        val prevIntent = Intent(ACTION_PREVIOUS).apply { setPackage(packageName) }
        val prevPendingIntent = PendingIntent.getBroadcast(
            this, 1, prevIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val playPauseIntent = Intent(ACTION_PLAY_PAUSE).apply { setPackage(packageName) }
        val playPausePendingIntent = PendingIntent.getBroadcast(
            this, 2, playPauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextIntent = Intent(ACTION_NEXT).apply { setPackage(packageName) }
        val nextPendingIntent = PendingIntent.getBroadcast(
            this, 3, nextIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(ACTION_STOP).apply { setPackage(packageName) }
        val stopPendingIntent = PendingIntent.getBroadcast(
            this, 4, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 构建通知
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(song?.title ?: "BaseMusic")
            .setContentText(song?.artist ?: "")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(contentPendingIntent)
            .addAction(android.R.drawable.ic_media_previous, "上一首", prevPendingIntent)
            .addAction(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (isPlaying) "暂停" else "播放",
                playPausePendingIntent
            )
            .addAction(android.R.drawable.ic_media_next, "下一首", nextPendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", stopPendingIntent)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2) // 折叠时显示前3个按钮
            )
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)     // 只在首次显示时提醒，更新时不重复提醒
            .setDeleteIntent(stopPendingIntent) // 用户滑动删除通知时停止服务
            .build()

        // startForeground() 将服务提升为前台服务
        // 必须在服务启动后尽快调用，否则 Android 12+ 会抛出异常
        startForeground(NOTIFICATION_ID, notification)
    }

    /**
     * 服务销毁时调用
     *
     * 清理所有资源：
     *   1. 释放 MediaPlayer
     *   2. 释放 MediaSession
     *   3. 注销广播接收器
     *   4. 释放音频焦点
     *   5. 通知 Activity 重置 UI
     */
    override fun onDestroy() {
        super.onDestroy()
        // 释放 MediaPlayer 资源（非常重要！不释放会导致内存泄漏）
        mediaPlayer?.release()
        mediaPlayer = null
        // 释放 MediaSession
        mediaSession?.release()
        mediaSession = null
        // 注销广播接收器
        notificationReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        // 释放音频焦点
        abandonAudioFocus()
        // 重置运行标志
        isRunning = false
        isPlaying = false
        // 通知 Activity 服务已停止，重置播放器 UI
        sendBroadcast(Intent(MainActivity.ACTION_UPDATE_UI).apply {
            putExtra(MainActivity.EXTRA_IS_PLAYING, false)
            putExtra(MainActivity.EXTRA_CURRENT_INDEX, -1)
        })
    }

    /**
     * 绑定服务时调用
     *
     * 返回 null 表示不支持绑定。
     * 本项目使用 startService() 方式启动服务，不需要绑定。
     * 如果需要 Activity 直接调用 Service 方法，可以返回 Binder 实现。
     */
    override fun onBind(intent: Intent?): IBinder? = null
}
