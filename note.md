# BaseMusic 音乐播放器 —— 关键知识点笔记

---

## 一、项目架构设计

### 1.1 整体架构

本项目采用经典的 **MVC（Model-View-Controller）** 分层架构：

```
┌─────────────────────────────────────────────────┐
│                    View 层                      │
│  ┌──────────────┐  ┌──────────────────────────┐ │
│  │ activity_main │  │      item_song.xml      │ │
│  │    .xml       │  │  (列表项布局)            │ │
│  └──────┬───────┘  └────────────┬─────────────┘ │
│         │                       │               │
│  ┌──────┴───────┐  ┌───────────┴──────────────┐ │
│  │ MainActivity │  │      SongAdapter         │ │
│  │   (主界面)    │  │    (列表适配器)          │ │
│  └──────┬───────┘  └──────────────────────────┘ │
└─────────┼───────────────────────────────────────┘
          │ Intent / Broadcast
┌─────────┼───────────────────────────────────────┐
│         ▼         Controller 层                 │
│  ┌──────────────┐  ┌──────────────────────────┐ │
│  │ MusicService │  │  NotificationReceiver    │ │
│  │ (播放控制)    │  │   (通知栏控制中转)        │ │
│  └──────┬───────┘  └──────────────────────────┘ │
└─────────┼───────────────────────────────────────┘
          │ ContentResolver / MediaPlayer
┌─────────┼───────────────────────────────────────┐
│         ▼         Model 层                      │
│  ┌──────────────┐  ┌──────────────────────────┐ │
│  │ MusicScanner │  │        Song              │ │
│  │ (音乐扫描)    │  │    (数据模型)            │ │
│  └──────────────┘  └──────────────────────────┘ │
└─────────────────────────────────────────────────┘
```

### 1.2 文件职责一览

| 文件                        | 包路径        | 职责                           |
|---------------------------|------------|------------------------------|
| `Song.kt`                 | `data`     | 歌曲数据模型，实现 Parcelable 用于跨组件传递 |
| `MusicScanner.kt`         | `data`     | 通过 MediaStore 扫描设备音乐文件       |
| `MusicService.kt`         | `service`  | 前台服务，管理 MediaPlayer 播放和音频焦点  |
| `MainActivity.kt`         | 根包         | 主界面，展示列表和播放控制，管理权限           |
| `SongAdapter.kt`          | `adapter`  | RecyclerView 适配器，绑定歌曲数据到列表项  |
| `NotificationReceiver.kt` | `receiver` | 转发通知栏按钮命令给 MusicService      |
| `BaseApplication.kt`      | 根包         | 应用入口类，预留全局初始化                |

---

## 二、核心时序图

### 2.1 应用启动与音乐加载时序

```
用户          MainActivity         MusicScanner        MusicService
 │                │                    │                   │
 │  启动应用       │                    │                   │
 │───────────────>│                    │                   │
 │                │  onCreate()        │                   │
 │                │  checkPermissionsAndLoad()              │
 │                │                    │                   │
 │  授予权限       │                    │                   │
 │───────────────>│                    │                   │
 │                │  loadMusic()       │                   │
 │                │───────────────────>│                   │
 │                │  scanMusic(context)│                   │
 │                │  [IO线程执行]       │                   │
 │                │                    │ ContentResolver   │
 │                │                    │ .query(MediaStore)│
 │                │                    │<──────────────────│
 │                │                    │ 遍历Cursor        │
 │                │                    │ 构建Song列表      │
 │                │  List<Song>        │                   │
 │                │<───────────────────│                   │
 │                │  updateSongs()     │                   │
 │                │  显示歌曲列表       │                   │
 │  看到歌曲列表   │                    │                   │
 │<───────────────│                    │                   │
```

### 2.2 播放控制时序

```
用户      MainActivity     MusicService     MediaPlayer     NotificationReceiver
 │            │                │                │                  │
 │ 点击歌曲   │                │                │                  │
 │───────────>│                │                │                  │
 │            │ startForegroundService()         │                  │
 │            │ (携带歌曲列表+索引)               │                  │
 │            │───────────────>│                │                  │
 │            │                │ requestAudioFocus()               │
 │            │                │ playSong(index) │                  │
 │            │                │ release旧MediaPlayer              │
 │            │                │ 创建新MediaPlayer                 │
 │            │                │ setDataSource() │                  │
 │            │                │ prepareAsync()  │                  │
 │            │                │───────────────>│                  │
 │            │                │                │ [异步准备...]     │
 │            │                │ OnPreparedListener                │
 │            │                │<───────────────│                  │
 │            │                │ mp.start()     │                  │
 │            │                │ updateNotification()              │
 │            │                │ sendBroadcast(ACTION_UPDATE_UI)   │
 │            │  更新播放器UI  │                │                  │
 │            │<───────────────│                │                  │
 │            │ startSeekBarUpdate()            │                  │
 │            │ [每500ms请求位置]                │                  │
```

### 2.3 通知栏控制时序

```
用户      通知栏系统    NotificationReceiver    MusicService     MediaPlayer
 │            │                │                    │                │
 │ 点击暂停   │                │                    │                │
 │───────────>│                │                    │                │
 │            │ PendingIntent  │                    │                │
 │            │ (广播)         │                    │                │
 │            │───────────────>│                    │                │
 │            │                │ startForegroundService()            │
 │            │                │ (转发Action)       │                │
 │            │                │───────────────────>│                │
 │            │                │                    │ pause()        │
 │            │                │                    │───────────────>│
 │            │                │                    │ updateNotification()
 │            │                │                    │ sendBroadcast()│
 │            │  更新通知图标  │                    │                │
 │            │<───────────────────────────────────│                │
```

### 2.4 SeekBar 进度更新时序

```
MainActivity          MusicService          MediaPlayer
     │                     │                     │
     │ startSeekBarUpdate()│                     │
     │ [每500ms循环]       │                     │
     │                     │                     │
     │ startService        │                     │
     │ (ACTION_GET_POSITION)│                    │
     │────────────────────>│                     │
     │                     │ getCurrentPosition()│
     │                     │────────────────────>│
     │                     │ currentPosition     │
     │                     │<────────────────────│
     │                     │ sendBroadcast()     │
     │  (position+duration)│                     │
     │<────────────────────│                     │
     │ updateSeekBar()     │                     │
     │ updateCurrentTime() │                     │
     │                     │                     │
     │ [500ms后重复]       │                     │
```

---

## 三、关键知识点详解

### 3.1 Android 四大组件

本项目涉及三大组件：

| 组件                    | 本项目使用                                   | 核心概念              |
|-----------------------|-----------------------------------------|-------------------|
| **Activity**          | MainActivity                            | 代表一个屏幕界面，有完整的生命周期 |
| **Service**           | MusicService                            | 后台长时间运行的操作，无界面    |
| **BroadcastReceiver** | NotificationReceiver + uiUpdateReceiver | 接收和响应广播消息         |

> ContentProvider 未直接使用，通过 MediaStore（系统提供的 ContentProvider）间接使用。

### 3.2 Service 详解

#### 普通 Service vs 前台 Service

| 特性   | 普通 Service            | 前台 Service               |
|------|-----------------------|--------------------------|
| 优先级  | 低，可能被系统杀死             | 高，几乎不会被杀死                |
| 通知   | 不需要                   | 必须显示常驻通知                 |
| 适用场景 | 短时后台任务                | 音乐播放、导航、下载               |
| 启动方式 | startService()        | startForegroundService() |
| 声明要求 | FOREGROUND_SERVICE 权限 | + foregroundServiceType  |

#### Service 生命周期

```
startService()
    │
    ▼
onCreate() ──→ onStartCommand() ──→ [运行中] ──→ onDestroy()
    (仅一次)     (每次startService)                  (stopSelf)
```

#### onStartCommand 返回值

| 返回值                      | 行为                  | 适用场景         |
|--------------------------|---------------------|--------------|
| `START_NOT_STICKY`       | 被杀后不重启              | 音乐播放（用户主动重播） |
| `START_STICKY`           | 被杀后自动重启，但不重传 Intent | 后台监控         |
| `START_REDELIVER_INTENT` | 被杀后重启并重传最后一个 Intent | 重要任务（如下载）    |

### 3.3 MediaPlayer 生命周期

```
                  ┌──────────┐
                  │  Idle    │
                  └────┬─────┘
                       │ setDataSource()
                       ▼
                  ┌──────────┐
                  │Initialized│
                  └────┬─────┘
                       │ prepare() 或 prepareAsync()
                       ▼
                  ┌──────────┐
            ┌─────│ Prepared │
            │     └────┬─────┘
            │          │ start()
            │          ▼
            │    ┌──────────┐     pause()
            │    │ Started  │──────────────┐
            │    └────┬─────┘              │
            │         │                    ▼
            │         │            ┌──────────┐
            │         │            │ Paused   │──── start() ──→ Started
            │         │            └──────────┘
            │         │ stop()
            │         ▼
            │    ┌──────────┐
            └────│ Stopped  │──── prepareAsync() ──→ Prepared
                 └────┬─────┘
                      │ release()
                      ▼
                 ┌──────────┐
                 │ End/Error│
                 └──────────┘
```

**关键注意事项：**

- 一个 MediaPlayer 实例只能 setDataSource 一次，换歌必须 release 后重新创建
- 必须使用 prepareAsync() 避免阻塞主线程导致 ANR
- 必须在不需要时调用 release() 释放资源，否则内存泄漏
- setOnPreparedListener 是异步回调，在准备完成后才能 start()

### 3.4 音频焦点（Audio Focus）

```
应用A请求焦点 ──→ 系统判断 ──→ 通知应用B失去焦点 ──→ 应用B暂停播放
                                                    │
应用A释放焦点 ──→ 系统判断 ──→ 通知应用B获得焦点 ──→ 应用B恢复播放
```

| 焦点变化                                 | 含义     | 应对策略      |
|--------------------------------------|--------|-----------|
| `AUDIOFOCUS_GAIN`                    | 获得永久焦点 | 可以开始播放    |
| `AUDIOFOCUS_LOSS`                    | 永久失去焦点 | 停止播放，释放资源 |
| `AUDIOFOCUS_LOSS_TRANSIENT`          | 临时失去焦点 | 暂停播放，等待恢复 |
| `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` | 可以降低音量 | 降低音量播放    |

### 3.5 运行时权限

```
Android 6.0 (API 23)  引入运行时权限
Android 10 (API 29)   引入分区存储（Scoped Storage）
Android 11 (API 30)   强制分区存储
Android 12 (API 31)   前台服务限制
Android 13 (API 33)   细粒度媒体权限 + 通知权限
Android 14 (API 34)   前台服务类型必须声明
```

**本项目的权限策略：**

| Android 版本 | 存储权限                    | 通知权限                 |
|------------|-------------------------|----------------------|
| API ≤ 32   | `READ_EXTERNAL_STORAGE` | 不需要                  |
| API ≥ 33   | `READ_MEDIA_AUDIO`      | `POST_NOTIFICATIONS` |

### 3.6 组件间通信方式

本项目使用了两种组件间通信方式：

#### 方式一：Intent + startService（Activity → Service）

```kotlin
// 发送控制命令
val intent = Intent(this, MusicService::class.java).apply {
    action = MusicService.ACTION_PLAY_PAUSE
}
startService(intent)
```

#### 方式二：Broadcast（Service → Activity）

```kotlin
// Service 发送广播
sendBroadcast(Intent(MainActivity.ACTION_UPDATE_UI).apply {
    putExtra(MainActivity.EXTRA_IS_PLAYING, true)
})

// Activity 接收广播
private val uiUpdateReceiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        // 更新 UI
    }
}
```

### 3.7 MediaStore 查询详解

MediaStore 查询类似 SQL 操作：

| SQL 概念    | MediaStore 对应 | 本项目使用                                         |
|-----------|---------------|-----------------------------------------------|
| 表名        | URI           | `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` |
| SELECT    | projection    | `_ID, TITLE, ARTIST, DURATION`                |
| WHERE     | selection     | `IS_MUSIC != 0`                               |
| ORDER BY  | sortOrder     | `TITLE ASC`                                   |
| ResultSet | Cursor        | 遍历获取数据                                        |

### 3.8 ViewBinding 工作原理

```
XML 布局文件 ──→ apt/kapt 编译处理 ──→ 生成 Binding 类
                                          │
Activity 中使用：                          │
binding = ActivityMainBinding.inflate()   │
                                          ▼
                                   binding.textView
                                   binding.btnPlay
                                   binding.seekBar
                                   ... (类型安全访问)
```

### 3.9 RecyclerView 性能优化要点

```
┌────────────────────────────────────────────────┐
│              RecyclerView                       │
│  ┌──────┐ ┌──────┐ ┌──────┐                   │
│  │ VH 1 │ │ VH 2 │ │ VH 3 │  ← 屏幕可见区域   │
│  └──┬───┘ └──────┘ └──┬───┘                   │
│     │                  │                        │
│     │  滚出屏幕        │  滚入屏幕               │
│     ▼                  ▼                        │
│  ┌──────┐         ┌──────┐                     │
│  │回收到 │         │从缓存 │                     │
│  │缓存池 │         │复用   │                     │
│  └──────┘         └──────┘                     │
└────────────────────────────────────────────────┘
```

**关键方法调用频率：**

- `onCreateViewHolder()`：低频，只在需要新 ViewHolder 时调用
- `onBindViewHolder()`：高频，滚动时频繁调用，**避免耗时操作**
- `getItemCount()`：高频，用于计算滚动范围

### 3.10 Kotlin 协程基础

```kotlin
lifecycleScope.launch {                    // 在主线程启动协程
    val songs = withContext(Dispatchers.IO) {  // 切换到 IO 线程
        MusicScanner.scanMusic(context)        // 执行耗时操作
    }                                          // 自动切回主线程
    songAdapter.updateSongs(songs)             // 安全更新 UI
}
```

**协程调度器：**

| 调度器                   | 线程池    | 适用场景          |
|-----------------------|--------|---------------|
| `Dispatchers.Main`    | 主线程    | UI 操作         |
| `Dispatchers.IO`      | IO 线程池 | 文件读写、网络请求、数据库 |
| `Dispatchers.Default` | 计算线程池  | CPU 密集型任务     |

### 3.11 Parcelable vs Serializable

| 特性    | Parcelable    | Serializable |
|-------|---------------|--------------|
| 性能    | 高（约10倍）       | 低            |
| 实现复杂度 | 需手动实现         | 标记接口即可       |
| 原理    | 手动读写 Parcel   | 反射机制         |
| 推荐场景  | Android 组件间传递 | 持久化存储、网络传输   |

### 3.12 NotificationChannel 与通知系统

```
Android 8.0+ 通知架构：

应用 ──→ NotificationChannel（渠道）──→ NotificationManager ──→ 系统通知栏
              │
              ├── 渠道ID
              ├── 重要度级别
              ├── 声音/震动设置
              └── 用户可自定义每个渠道的行为
```

**重要度级别：**

| 级别                   | 行为            |
|----------------------|---------------|
| `IMPORTANCE_HIGH`    | 发出声音，弹出悬浮通知   |
| `IMPORTANCE_DEFAULT` | 发出声音，不弹出悬浮通知  |
| `IMPORTANCE_LOW`     | 不发出声音，不弹出悬浮通知 |
| `IMPORTANCE_MIN`     | 不发出声音，折叠显示    |

### 3.13 PendingIntent 详解

```
PendingIntent = Intent + 执行授权

本应用创建 PendingIntent ──→ 交给系统/其他应用 ──→ 在将来某个时刻执行

使用场景：
├── 通知按钮点击 → 系统进程执行
├── 闹钟触发 → 系统闹钟服务执行
├── Widget 点击 → 系统桌面进程执行
└── 蓝牙按键 → 系统媒体会话执行

FLAG 标志：
├── FLAG_IMMUTABLE: Intent 内容不可修改（Android 12+ 强制）
├── FLAG_MUTABLE: Intent 内容可修改
└── FLAG_UPDATE_CURRENT: 更新已存在的 PendingIntent 的 Extra
```

---

## 四、项目数据流总结

```
┌─────────────────────────────────────────────────────────────┐
│                        数据流总览                            │
│                                                             │
│  [设备存储]                                                  │
│      │                                                      │
│      │ MediaStore 索引                                       │
│      ▼                                                      │
│  [MusicScanner] ──ContentResolver.query()──→ List<Song>     │
│      │                                                      │
│      │ 协程 IO 线程                                          │
│      ▼                                                      │
│  [MainActivity] ──SongAdapter──→ RecyclerView 显示          │
│      │                                                      │
│      │ 点击歌曲 → Intent + Parcelable                        │
│      ▼                                                      │
│  [MusicService] ──MediaPlayer──→ 音频输出                    │
│      │                                                      │
│      │ 广播通知                                              │
│      ▼                                                      │
│  [MainActivity] ←── 更新播放器UI / SeekBar进度              │
│                                                             │
│  [通知栏] ←── NotificationCompat.MediaStyle                 │
│      │                                                      │
│      │ PendingIntent 广播                                    │
│      ▼                                                      │
│  [NotificationReceiver] ──转发──→ [MusicService]            │
└─────────────────────────────────────────────────────────────┘
```

---

## 五、扩展学习方向

| 方向        | 涉及技术                    | 说明              |
|-----------|-------------------------|-----------------|
| 播放模式      | 队列管理、随机播放、单曲循环          | 当前仅支持列表循环       |
| 歌词显示      | LRC 解析、SyncTextView     | 解析 .lrc 文件并同步显示 |
| 专辑封面      | MediaStore.Albums、Glide | 加载并缓存专辑封面图片     |
| 均衡器       | AudioEffect、Equalizer   | 系统音频效果 API      |
| 播放列表      | Room 数据库                | 本地持久化播放列表       |
| 网络音乐      | ExoPlayer、Retrofit      | 支持在线流媒体播放       |
| 桌面 Widget | AppWidgetProvider       | 桌面小组件控制播放       |
| Media3 迁移 | Jetpack Media3          | Google 最新媒体框架   |
