/**
 * 主界面 Activity
 *
 * 该文件是音乐播放器的用户界面入口，负责：
 *   1. 展示歌曲列表
 *   2. 提供播放控制（播放/暂停、上一首、下一首、进度条）
 *   3. 管理运行时权限
 *   4. 与 MusicService 通信并同步 UI 状态
 *
 * 【知识点：Activity 生命周期】
 * Activity 是 Android 四大组件之一，代表一个屏幕界面。
 * 核心生命周期回调：
 *   onCreate() → onStart() → onResume() → [可见可交互]
 *   → onPause() → onStop() → onDestroy()
 *
 * 本项目使用的关键回调：
 *   - onCreate(): 初始化视图、适配器、权限检查
 *   - onStart():  注册广播接收器、重新加载歌曲列表
 *   - onStop():   注销广播接收器、停止进度条更新
 *
 * 【知识点：ViewBinding】
 * Android 官方推荐的视图绑定方案，替代 findViewById()。
 * 优势：
 *   - 类型安全：编译期检查，不会出现 ClassCastException
 *   - 空安全：不会返回 null（与 Kotlin 合成属性不同）
 *   - 简洁：直接通过 binding.textView 访问视图
 *
 * 使用步骤：
 *   1. build.gradle 中启用 viewBinding
 *   2. 在 onCreate() 中调用 inflate() 获取 binding 实例
 *   3. setContentView(binding.root) 设置根视图
 *
 * 【知识点：运行时权限】
 * Android 6.0 (API 23) 引入运行时权限机制，危险权限必须用户手动授权。
 * 本项目涉及的权限：
 *   - READ_EXTERNAL_STORAGE: 读取外部存储（Android 12 及以下）
 *   - READ_MEDIA_AUDIO:      读取音频文件（Android 13+）
 *   - POST_NOTIFICATIONS:    发送通知（Android 13+）
 *
 * 权限请求流程：
 *   1. 检查权限是否已授予 (ContextCompat.checkSelfPermission)
 *   2. 未授予则请求权限 (ActivityResultContracts.RequestMultiplePermissions)
 *   3. 在回调中根据结果执行相应逻辑
 *
 * 【知识点：协程】
 * Kotlin 协程用于简化异步编程。本项目使用协程在 IO 线程扫描音乐，
 * 避免阻塞主线程导致 ANR（Application Not Responding）。
 *
 * 关键 API：
 *   - lifecycleScope:     与 Activity 生命周期绑定的协程作用域
 *   - launch:             启动协程
 *   - withContext(Dispatchers.IO): 切换到 IO 线程执行耗时操作
 *   - withContext(Dispatchers.Main): 切回主线程更新 UI
 */
package com.example.basemusic

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.basemusic.adapter.SongAdapter
import com.example.basemusic.data.MusicScanner
import com.example.basemusic.data.Song
import com.example.basemusic.databinding.ActivityMainBinding
import com.example.basemusic.service.MusicService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 主界面 Activity
 *
 * 职责：
 *   - 展示歌曲列表和播放控制界面
 *   - 管理运行时权限请求
 *   - 通过广播接收 MusicService 的状态更新
 *   - 通过 Intent 向 MusicService 发送控制命令
 */
class MainActivity : AppCompatActivity() {

    companion object {
        const val TAG = "MainActivity"
        // 广播 Action：MusicService 通过此 Action 发送 UI 更新广播
        const val ACTION_UPDATE_UI = "com.example.basemusic.ACTION_UPDATE_UI"
        // 以下为广播 Extra 的键名，用于传递不同类型的 UI 更新数据
        const val EXTRA_IS_PLAYING = "is_playing"           // 是否正在播放
        const val EXTRA_CURRENT_INDEX = "current_index"     // 当前播放歌曲索引
        const val EXTRA_SEEK_POSITION = "seek_position"     // 当前播放位置（毫秒）
        const val EXTRA_DURATION = "duration"                // 歌曲总时长（毫秒）
    }

    // ViewBinding 实例，用于类型安全地访问布局中的视图
    private lateinit var binding: ActivityMainBinding
    // 歌曲列表数据
    private var songList: List<Song> = emptyList()
    // RecyclerView 的适配器
    private lateinit var songAdapter: SongAdapter
    // 当前播放歌曲的索引，-1 表示未播放
    private var currentSongIndex: Int = -1
    // 当前是否正在播放
    private var isPlaying: Boolean = false
    // Handler 用于定时更新 SeekBar 进度
    private val handler = Handler(Looper.getMainLooper())
    // SeekBar 定时更新任务
    private var seekBarUpdater: Runnable? = null
    // 用户是否正在拖动 SeekBar（拖动时不更新进度，避免冲突）
    private var isSeeking: Boolean = false

    /**
     * UI 更新广播接收器
     *
     * 接收来自 MusicService 的播放状态变化广播，更新界面：
     *   - 播放/暂停状态 → 更新按钮图标
     *   - 当前歌曲索引 → 更新播放器信息和列表高亮
     *   - 播放位置     → 更新 SeekBar 进度
     *   - 歌曲时长     → 更新 SeekBar 最大值
     *
     * 【知识点：BroadcastReceiver】
     * Android 四大组件之一，用于接收 Intent 广播。
     * 注册方式：
     *   - 静态注册：在 AndroidManifest 中声明（应用未启动也能接收）
     *   - 动态注册：在代码中调用 registerReceiver()（更灵活，可控制注册时机）
     *
     * 本项目使用动态注册，在 onStart() 注册、onStop() 注销，
     * 确保只有界面可见时才接收广播，避免不必要的资源消耗。
     */
    private val uiUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_UPDATE_UI) return

            val hasPlayingState = intent.hasExtra(EXTRA_IS_PLAYING)
            val hasIndex = intent.hasExtra(EXTRA_CURRENT_INDEX)
            val hasSeekPosition = intent.hasExtra(EXTRA_SEEK_POSITION)

            // 更新播放/暂停状态
            if (hasPlayingState) {
                isPlaying = intent.getBooleanExtra(EXTRA_IS_PLAYING, false)
                updatePlayPauseButton()
            }

            // 更新当前播放歌曲
            if (hasIndex) {
                val index = intent.getIntExtra(EXTRA_CURRENT_INDEX, -1)
                if (index >= 0 && index < songList.size) {
                    currentSongIndex = index
                    updatePlayerUI(songList[index])
                    songAdapter.setCurrentPlaying(currentSongIndex)
                } else if (index == -1) {
                    // index 为 -1 表示服务已停止，隐藏播放器
                    binding.layoutPlayer.visibility = View.GONE
                    songAdapter.setCurrentPlaying(-1)
                    currentSongIndex = -1
                    stopSeekBarUpdate()
                }
            }

            // 更新 SeekBar 进度（仅当用户没有在拖动时）
            if (hasSeekPosition && !isSeeking) {
                val seekPosition = intent.getIntExtra(EXTRA_SEEK_POSITION, 0)
                binding.seekBar.progress = seekPosition
                updateCurrentTime(seekPosition.toLong())
            }

            // 更新歌曲总时长
            if (intent.hasExtra(EXTRA_DURATION)) {
                val duration = intent.getIntExtra(EXTRA_DURATION, 0)
                if (duration > 0) {
                    binding.seekBar.max = duration
                    updateTotalTime(duration.toLong())
                }
            }
        }
    }

    /**
     * 权限请求启动器
     *
     * 【知识点：ActivityResultContracts】
     * Android 提供的标准 API，用于替代已废弃的 onRequestPermissionsResult()。
     * 使用 registerForActivityResult() 注册回调，然后调用 launch() 发起请求。
     *
     * RequestMultiplePermissions: 同时请求多个权限
     * 回调参数 Map<String, Boolean> 中，key 是权限名，value 是是否授予
     *
     * 注意：此处只检查存储权限（hasStoragePermission），
     * 不使用 permissions.all { it.value }，因为 POST_NOTIFICATIONS 被拒绝
     * 不应阻止音乐扫描。
     */
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val storageGranted = hasStoragePermission()
        if (storageGranted) {
            loadMusic()
        } else {
            Toast.makeText(this, R.string.permission_denied, Toast.LENGTH_LONG).show()
            binding.textEmptyState.visibility = View.VISIBLE
            binding.recyclerViewSongs.visibility = View.GONE

        }
    }

    /**
     * Activity 创建时调用
     *
     * 初始化流程：
     *   1. 通过 ViewBinding 加载布局
     *   2. 设置 RecyclerView 和适配器
     *   3. 设置播放控制按钮的点击监听
     *   4. 检查权限并加载音乐列表
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupRecyclerView()
        setupControls()
        checkPermissionsAndLoad()
    }

    /**
     * Activity 可见时调用
     *
     * 注册广播接收器，用于接收 MusicService 的状态更新。
     * 使用 ContextCompat.registerReceiver() 兼容 Android 13+ 的要求。
     *
     * RECEIVER_NOT_EXPORTED: 表示只接收本应用发送的广播，
     * 提高安全性并避免接收到其他应用的恶意广播。
     *
     * 同时在列表为空且有权限时重新加载音乐（处理首次权限授予后的场景）
     */
    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(ACTION_UPDATE_UI)
        ContextCompat.registerReceiver(this, uiUpdateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        if (MusicService.isRunning) {
            startSeekBarUpdate()
        }

        if (songList.isEmpty() && hasStoragePermission()) {
            loadMusic()
        }
    }

    /**
     * Activity 不可见时调用
     *
     * 注销广播接收器，停止 SeekBar 更新，避免资源泄漏。
     * try-catch 防止重复注销导致的异常。
     */
    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(uiUpdateReceiver)
        } catch (_: Exception) {
        }
        stopSeekBarUpdate()
    }

    /**
     * 检查是否有存储权限
     *
     * 【知识点：Android 13 权限变更】
     * Android 13 (API 33) 将 READ_EXTERNAL_STORAGE 拆分为更细粒度的权限：
     *   - READ_MEDIA_AUDIO:   音频文件
     *   - READ_MEDIA_IMAGES:  图片文件
     *   - READ_MEDIA_VIDEO:   视频文件
     *
     * 旧版本仍使用 READ_EXTERNAL_STORAGE。
     *
     * @return true 表示有存储权限
     */
    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * 初始化 RecyclerView 和适配器
     *
     * 【知识点：RecyclerView】
     * Android 官方推荐的高性能列表控件，替代 ListView。
     * 核心组件：
     *   - Adapter:  数据与视图的桥梁，负责创建和绑定 ViewHolder
     *   - ViewHolder: 持有列表项的视图引用，避免重复 findViewById
     *   - LayoutManager: 控制列表项的排列方式（线性、网格、瀑布流）
     *
     * RecyclerView 的优势：
     *   - 默认只回收和复用屏幕可见范围的 ViewHolder
     *   - 强制使用 ViewHolder 模式
     *   - 支持自定义布局管理器
     *   - 支持列表项动画
     */
    private fun setupRecyclerView() {
        songAdapter = SongAdapter(emptyList()) { position ->
            playSongAt(position)
        }
        binding.recyclerViewSongs.apply {
            adapter = songAdapter
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this@MainActivity)
        }
    }

    /**
     * 设置播放控制按钮的事件监听
     *
     * 所有控制命令通过 startService() 发送 Intent 给 MusicService。
     * 不直接操作 MediaPlayer，实现 UI 与播放逻辑的解耦。
     *
     * SeekBar 监听：
     *   - onProgressChanged: 进度变化时更新时间显示
     *   - onStartTrackingTouch: 用户开始拖动，暂停自动更新
     *   - onStopTrackingTouch: 用户松手，发送跳转命令
     */
    private fun setupControls() {
        // 播放/暂停按钮
        binding.btnPlayPause.setOnClickListener {
            val intent = Intent(this, MusicService::class.java).apply {
                action = MusicService.ACTION_PLAY_PAUSE
            }
            startService(intent)
        }

        // 下一首按钮
        binding.btnNext.setOnClickListener {
            val intent = Intent(this, MusicService::class.java).apply {
                action = MusicService.ACTION_NEXT
            }
            startService(intent)
        }

        // 上一首按钮
        binding.btnPrevious.setOnClickListener {
            val intent = Intent(this, MusicService::class.java).apply {
                action = MusicService.ACTION_PREVIOUS
            }
            startService(intent)
        }

        // SeekBar 进度条监听
        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            // 进度变化回调
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                // 仅当用户手动拖动时更新时间显示
                if (fromUser) {
                    updateCurrentTime(progress.toLong())
                }
            }

            // 用户开始拖动
            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeeking = true  // 标记正在拖动，暂停自动更新
            }

            // 用户停止拖动
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false  // 恢复自动更新
                seekBar?.progress?.let { progress ->
                    val intent = Intent(this@MainActivity, MusicService::class.java).apply {
                        action = MusicService.ACTION_SEEK
                        putExtra(MusicService.EXTRA_SEEK_POSITION, progress)
                    }
                    startService(intent)
                }
            }
        })
    }

    /**
     * 检查权限并加载音乐
     *
     * 流程：
     *   1. 如果已有存储权限，直接加载音乐
     *   2. 否则请求所需权限
     *   3. 权限回调中根据结果决定是否加载
     */
    private fun checkPermissionsAndLoad() {
        if (hasStoragePermission()) {
            loadMusic()
            return
        }

        // 根据 Android 版本选择需要请求的权限
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

        permissionLauncher.launch(permissions)
    }

    /**
     * 加载音乐列表
     *
     * 使用协程在 IO 线程执行 MediaStore 查询（耗时操作），
     * 查询完成后在主线程更新 UI。
     *
     * 【知识点：协程线程切换】
     * withContext(Dispatchers.IO) - 切换到 IO 线程池执行耗时操作
     * 协程会自动挂起等待结果，不会阻塞主线程
     * withContext 返回后自动恢复到原来的调度器（主线程）
     */
    private fun loadMusic() {
        lifecycleScope.launch {
            val songs = withContext(Dispatchers.IO) {
                MusicScanner.scanMusic(this@MainActivity)
            }
            Log.d(TAG, "Loaded ${songs.size} songs")
            songList = songs
            songAdapter.updateSongs(songs)

            // 根据扫描结果切换空状态/列表显示
            if (songs.isEmpty()) {
                binding.textEmptyState.visibility = View.VISIBLE
                binding.recyclerViewSongs.visibility = View.GONE
            } else {
                binding.textEmptyState.visibility = View.GONE
                binding.recyclerViewSongs.visibility = View.VISIBLE
            }
        }
    }

    /**
     * 播放指定位置的歌曲
     *
     * 将歌曲列表和索引通过 Intent 传递给 MusicService，
     * 并使用 startForegroundService() 启动前台服务。
     *
     * 【知识点：startForegroundService vs startService】
     * Android 8.0 (API 26) 要求前台服务必须使用 startForegroundService() 启动，
     * 服务必须在 5 秒内调用 startForeground() 显示通知，否则抛出异常。
     *
     * 【知识点：Intent 传递复杂数据】
     * 使用 putParcelableArrayListExtra() 传递 Song 列表，
     * 要求 Song 实现 Parcelable 接口。
     */
    private fun playSongAt(position: Int) {
        if (position !in songList.indices) return

        val intent = Intent(this, MusicService::class.java).apply {
            putParcelableArrayListExtra(MusicService.EXTRA_SONG_LIST, ArrayList(songList))
            putExtra(MusicService.EXTRA_SONG_INDEX, position)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        // 乐观更新 UI（实际状态由广播确认）
        currentSongIndex = position
        isPlaying = true
        updatePlayerUI(songList[position])
        songAdapter.setCurrentPlaying(position)
        startSeekBarUpdate()
    }

    /**
     * 更新播放器区域的 UI
     *
     * 显示歌曲标题、艺术家、设置 SeekBar 范围和总时长。
     */
    private fun updatePlayerUI(song: Song) {
        binding.layoutPlayer.visibility = View.VISIBLE
        binding.textNowPlayingTitle.text = song.title
        binding.textNowPlayingArtist.text = song.artist
        binding.seekBar.max = song.duration.toInt()
        updateTotalTime(song.duration)
        updatePlayPauseButton()
    }

    /**
     * 根据播放状态更新播放/暂停按钮图标
     */
    private fun updatePlayPauseButton() {
        binding.btnPlayPause.setImageResource(
            if (isPlaying) android.R.drawable.ic_media_pause
            else android.R.drawable.ic_media_play
        )
    }

    /**
     * 更新当前播放时间显示
     */
    private fun updateCurrentTime(positionMs: Long) {
        binding.textCurrentTime.text = formatDuration(positionMs)
    }

    /**
     * 更新总时长显示
     */
    private fun updateTotalTime(durationMs: Long) {
        binding.textTotalTime.text = formatDuration(durationMs)
    }

    /**
     * 启动 SeekBar 定时更新
     *
     * 每 500ms 向 MusicService 请求当前播放位置，
     * Service 通过广播返回位置信息，uiUpdateReceiver 更新 SeekBar。
     *
     * 【知识点：Handler 定时任务】
     * Handler.postDelayed(runnable, delayMs) 实现定时循环：
     *   1. 首次调用 handler.post() 立即执行
     *   2. 在 Runnable 末尾调用 handler.postDelayed() 安排下次执行
     *   3. 形成循环，直到调用 handler.removeCallbacks() 停止
     *
     * 使用 Looper.getMainLooper() 确保在主线程执行 UI 更新
     */
    private fun startSeekBarUpdate() {
        stopSeekBarUpdate()
        seekBarUpdater = object : Runnable {
            override fun run() {
                if (MusicService.isRunning && isPlaying && !isSeeking) {
                    // 向 Service 请求当前播放位置
                    val intent = Intent(this@MainActivity, MusicService::class.java).apply {
                        action = MusicService.ACTION_GET_POSITION
                    }
                    startService(intent)
                }
                handler.postDelayed(this, 500)  // 500ms 后再次执行
            }
        }
        handler.post(seekBarUpdater!!)
    }

    /**
     * 停止 SeekBar 定时更新
     *
     * 移除所有待执行的 Runnable，避免内存泄漏。
     */
    private fun stopSeekBarUpdate() {
        seekBarUpdater?.let { handler.removeCallbacks(it) }
        seekBarUpdater = null
    }

    /**
     * 格式化时长
     *
     * 将毫秒转换为 "分:秒" 格式，如 3:05
     *
     * @param durationMs 时长（毫秒）
     * @return 格式化后的时间字符串
     */
    private fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000).toInt()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.CHINA, "%d:%02d", minutes, seconds)
    }
}
