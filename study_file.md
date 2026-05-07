# BaseMusic 音乐播放器 —— 面试知识点学习手册

> 本文档从项目代码出发，提炼 Android 面试高频知识点，每个知识点包含：
> **概念说明 → 项目代码实例 → 面试问答 → 易错点**

---

## 目录

- [第一章 Android 四大组件](#第一章-android-四大组件)
- [第二章 Service 与前台服务](#第二章-service-与前台服务)
- [第三章 MediaPlayer 与音频播放](#第三章-mediaplayer-与音频播放)
- [第四章 音频焦点机制](#第四章-音频焦点机制)
- [第五章 运行时权限](#第五章-运行时权限)
- [第六章 组件间通信](#第六章-组件间通信)
- [第七章 MediaStore 与内容提供者](#第七章-mediasotre-与内容提供者)
- [第八章 RecyclerView 与列表优化](#第八章-recyclerview-与列表优化)
- [第九章 ViewBinding 视图绑定](#第九章-viewbinding-视图绑定)
- [第十章 Kotlin 协程](#第十章-kotlin-协程)
- [第十一章 Parcelable 序列化](#第十一章-parcelable-序列化)
- [第十二章 通知系统](#第十二章-通知系统)
- [第十三章 MediaSession 媒体会话](#第十三章-mediasession-媒体会话)
- [第十四章 Handler 与消息机制](#第十四章-handler-与消息机制)
- [第十五章 Android 版本适配](#第十五章-android-版本适配)
- [附录 面试速查表](#附录-面试速查表)

---

## 第一章 Android 四大组件

### 1.1 概念

Android 四大组件是构成 Android 应用的基石，每个组件都有独立的生命周期和职责：

| 组件 | 作用 | 入口 | 本项目使用 |
|------|------|------|-----------|
| Activity | 用户界面 | Intent | ✅ MainActivity |
| Service | 后台操作 | Intent / bind | ✅ MusicService |
| BroadcastReceiver | 接收广播 | Intent | ✅ NotificationReceiver |
| ContentProvider | 数据共享 | ContentResolver | ✅ 间接使用 MediaStore |

### 1.2 面试问答

**Q1：四大组件的共同特点是什么？**

> 1. 必须在 AndroidManifest.xml 中注册
> 2. 都有独立的生命周期
> 3. 都通过 Intent 启动/通信
> 4. 运行在主线程（Service 也不例外）

**Q2：为什么说 ContentProvider 是"间接使用"？**

> MediaStore 是 Android 系统内置的 ContentProvider，我们通过 ContentResolver 查询它，
> 不需要自己实现 ContentProvider。这就像使用数据库（系统提供）vs 创建数据库（自己实现）。

**Q3：Service 运行在哪个线程？需要注意什么？**

> Service 默认运行在**主线程**。如果 Service 中执行耗时操作（如网络请求、文件读写），
> 会导致 ANR（Application Not Responding）。因此耗时操作必须放在子线程或使用协程。
> 本项目中 MusicService 的 MediaPlayer.prepareAsync() 就是异步操作，不会阻塞主线程。

---

## 第二章 Service 与前台服务

### 2.1 概念

Service 分为两种：**普通 Service** 和 **前台 Service（Foreground Service）**。

```
普通 Service：后台运行，系统内存不足时可能被杀死
前台 Service：显示常驻通知，系统几乎不会杀死，适合音乐播放等持续任务
```

### 2.2 项目代码实例

**启动前台服务：**
```kotlin
// MainActivity.kt —— 启动前台服务
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    startForegroundService(intent)  // Android 8.0+ 必须用这个
} else {
    startService(intent)
}
```

**服务中显示通知：**
```kotlin
// MusicService.kt —— 必须在 5 秒内调用
startForeground(NOTIFICATION_ID, notification)
```

**AndroidManifest 声明：**
```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />

<service
    android:name=".service.MusicService"
    android:foregroundServiceType="mediaPlayback" />
```

### 2.3 Service 生命周期

```
startService()
    │
    ▼
onCreate() ──→ onStartCommand() ──→ [运行中] ──→ onDestroy()
 (仅调用1次)   (每次startService调用)               (stopSelf)
```

### 2.4 面试问答

**Q1：前台 Service 和普通 Service 的区别？**

| 对比项 | 普通 Service | 前台 Service |
|--------|-------------|-------------|
| 系统杀死优先级 | 低 | 高（几乎不杀） |
| 通知 | 不需要 | **必须**显示常驻通知 |
| 启动方式 | startService() | startForegroundService() |
| 5秒限制 | 无 | 必须在5秒内调用 startForeground() |
| Manifest 声明 | FOREGROUND_SERVICE | + foregroundServiceType |

**Q2：onStartCommand 的三个返回值分别是什么意思？**

| 返回值 | 被杀后行为 | 适用场景 |
|--------|-----------|---------|
| `START_NOT_STICKY` | 不重启 | 音乐播放（用户主动重播） |
| `START_STICKY` | 重启但 Intent 为 null | 后台监控 |
| `START_REDELIVER_INTENT` | 重启并重传最后一个 Intent | 重要任务（下载） |

**Q3：Android 8.0+ 不调用 startForeground() 会怎样？**

> 抛出 `RemoteServiceException`，应用崩溃。系统要求前台服务必须在创建后 5 秒内
> 调用 startForeground() 显示通知，否则认为服务不是"前台"的。

**Q4：Android 14 的 foregroundServiceType 是什么？**

> Android 14 要求前台服务必须声明类型（如 mediaPlayback、location、camera 等），
> 系统根据类型进行权限检查和资源管理。每种类型对应一个权限声明。

### 2.5 易错点

- ❌ 在 Service 中直接执行耗时操作 → ANR
- ❌ 忘记在 Manifest 中声明 FOREGROUND_SERVICE 权限 → 崩溃
- ❌ startForegroundService() 后超过 5 秒未调用 startForeground() → 崩溃
- ❌ Android 14+ 未声明 foregroundServiceType → 崩溃

---

## 第三章 MediaPlayer 与音频播放

### 3.1 概念

MediaPlayer 是 Android 提供的音视频播放核心类，支持本地文件和网络流媒体。

### 3.2 生命周期状态图

```
                  ┌──────────┐
                  │  Idle    │ ← new MediaPlayer()
                  └────┬─────┘
                       │ setDataSource()
                       ▼
                  ┌──────────┐
                  │Initialized│
                  └────┬─────┘
                       │ prepare() 或 prepareAsync()
                       ▼
                  ┌──────────┐
            ┌─────│ Prepared │ ← 可以调用 start()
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
                 │ End/Error│ ← 必须到达的终点
                 └──────────┘
```

### 3.3 项目代码实例

```kotlin
// MusicService.kt —— 播放一首歌的完整流程
mediaPlayer?.release()                    // 1. 释放旧实例
mediaPlayer = MediaPlayer()               // 2. 创建新实例
mediaPlayer?.apply {
    setDataSource(this@MusicService, songList[index].uri)  // 3. 设置数据源
    prepareAsync()                        // 4. 异步准备（不阻塞主线程）
    setOnPreparedListener { mp ->         // 5. 准备完成回调
        mp.start()                        // 6. 开始播放
    }
    setOnCompletionListener {             // 7. 播放完成回调
        playNext()                        // 8. 自动播放下一首
    }
    setOnErrorListener { _, _, _ ->       // 9. 错误回调
        true                              // 返回true表示已处理
    }
}
```

### 3.4 面试问答

**Q1：为什么用 prepareAsync() 而不是 prepare()？**

> - `prepare()` 是同步方法，会阻塞调用线程。如果在主线程调用，可能导致 ANR
> - `prepareAsync()` 是异步方法，不阻塞线程，准备完成后通过 OnPreparedListener 回调通知
> - 对于本地小文件，prepare() 也可以；但对于网络流媒体，必须用 prepareAsync()

**Q2：为什么每次换歌都要 release() 再重新创建 MediaPlayer？**

> MediaPlayer 的状态机规定：一旦进入 Prepared 状态，就不能再调用 setDataSource()。
> 换歌意味着新的数据源，必须 release 旧实例，创建新实例，重新走一遍生命周期。

**Q3：MediaPlayer 内存泄漏怎么避免？**

> 必须在不需要时调用 `release()` 释放底层资源。本项目在以下场景调用 release：
> - 播放新歌前（释放旧实例）
> - Service 的 onDestroy() 中（释放最终实例）
> - setDataSource 异常时（释放创建的实例）

**Q4：MediaPlayer 的 setOnErrorListener 返回 true 和 false 有什么区别？**

> - 返回 `true`：表示错误已处理，不会触发 OnCompletionListener
> - 返回 `false`：表示错误未处理，会触发 OnCompletionListener
> - 通常返回 true，避免错误后误触发完成回调

### 3.5 易错点

- ❌ 在主线程调用 prepare() → ANR
- ❌ 不调用 release() → 内存泄漏
- ❌ 重复调用 setDataSource() → IllegalStateException
- ❌ 在 Prepared 之前调用 start() → IllegalStateException
- ❌ 不设置 OnErrorListener → 播放失败时无反馈

---

## 第四章 音频焦点机制

### 4.1 概念

音频焦点是 Android 的协作机制，确保同一时间只有一个应用播放音频。
当来电、闹钟、其他音乐应用播放时，系统通知持有焦点的应用做出响应。

```
应用A请求焦点 ──→ 系统判断 ──→ 通知应用B失去焦点 ──→ 应用B暂停播放
应用A释放焦点 ──→ 系统判断 ──→ 通知应用B获得焦点 ──→ 应用B恢复播放
```

### 4.2 项目代码实例

```kotlin
// MusicService.kt —— 请求音频焦点
private fun requestAudioFocus(): Boolean {
    val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        // Android 8.0+ 使用 AudioFocusRequest.Builder
        audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(audioFocusChangeListener)
            .build()
        audioManager?.requestAudioFocus(audioFocusRequest!!)
    } else {
        // 旧 API
        audioManager?.requestAudioFocus(listener, STREAM_MUSIC, AUDIOFOCUS_GAIN)
    }
    return result == AUDIOFOCUS_REQUEST_GRANTED
}
```

### 4.3 面试问答

**Q1：音频焦点有哪几种变化类型？**

| 焦点类型 | 含义 | 应对策略 |
|----------|------|---------|
| `AUDIOFOCUS_GAIN` | 获得永久焦点 | 开始/恢复播放 |
| `AUDIOFOCUS_LOSS` | 永久失去焦点 | 停止播放，释放资源 |
| `AUDIOFOCUS_LOSS_TRANSIENT` | 临时失去焦点（来电） | 暂停播放 |
| `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` | 可以"压低"音量 | 降低音量播放 |

**Q2：Android 8.0 前后音频焦点 API 有什么区别？**

> - Android 8.0 前：`requestAudioFocus(listener, streamType, durationHint)`
> - Android 8.0+：`AudioFocusRequest.Builder` 构建请求对象
> - 新 API 要求指定 AudioAttributes（用途+内容类型），系统据此智能决策
> - 新 API 支持自动暂停（setAcceptsDelayedFocusGain）

**Q3：不处理音频焦点会怎样？**

> 不会崩溃，但用户体验很差：多个应用同时播放音频，声音混乱。
> Google Play 商店可能拒绝不处理音频焦点的应用上架。

### 4.4 易错点

- ❌ 忘记在暂停/停止后释放音频焦点 → 其他应用无法播放
- ❌ AUDIOFOCUS_LOSS 后不调用 abandonAudioFocus → 焦点泄漏
- ❌ 恢复播放前不重新请求焦点 → 可能焦点已被其他应用持有

---

## 第五章 运行时权限

### 5.1 概念

Android 6.0 引入运行时权限机制，危险权限必须用户手动授权，不能仅靠 Manifest 声明。

**权限分类：**

| 类型 | 示例 | 授权方式 |
|------|------|---------|
| 普通权限 | INTERNET, VIBRATE | 安装时自动授予 |
| 危险权限 | READ_STORAGE, CAMERA | 运行时请求用户授权 |
| 特殊权限 | SYSTEM_ALERT_WINDOW | 跳转设置页面授权 |

### 5.2 项目代码实例

```kotlin
// MainActivity.kt —— 权限检查与请求
private fun checkPermissionsAndLoad() {
    if (hasStoragePermission()) {
        loadMusic()  // 已有权限，直接加载
        return
    }
    // 根据 Android 版本选择权限
    val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(READ_MEDIA_AUDIO, POST_NOTIFICATIONS)  // Android 13+
    } else {
        arrayOf(READ_EXTERNAL_STORAGE)                 // Android 12 及以下
    }
    permissionLauncher.launch(permissions)
}

// 使用 ActivityResultContracts 替代已废弃的 onRequestPermissionsResult
private val permissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
) { _ ->
    if (hasStoragePermission()) {
        loadMusic()
    } else {
        // 显示权限被拒绝提示
    }
}
```

### 5.3 面试问答

**Q1：Android 13 权限有什么重大变化？**

> `READ_EXTERNAL_STORAGE` 被拆分为三个细粒度权限：
> - `READ_MEDIA_AUDIO`：音频文件
> - `READ_MEDIA_IMAGES`：图片文件
> - `READ_MEDIA_VIDEO`：视频文件
> 同时新增 `POST_NOTIFICATIONS` 通知运行时权限。

**Q2：requestPermissions 和 ActivityResultContracts 有什么区别？**

> - `requestPermissions()`：旧 API，通过 `onRequestPermissionsResult()` 回调，已废弃
> - `ActivityResultContracts`：新 API，通过 `registerForActivityResult()` 注册回调，类型安全
> - 新 API 优势：回调与请求绑定，不会混淆；支持更多合约类型

**Q3：用户拒绝权限后应该怎么处理？**

> 1. 首次拒绝：显示解释说明，告知权限用途
> 2. 勾选"不再询问"后拒绝：引导用户到设置页面手动开启
> 3. 本项目简化处理：显示 Toast 提示 + 空状态界面

**Q4：权限请求回调中为什么不用 permissions.all { it.value }？**

> 因为同时请求 `READ_MEDIA_AUDIO` + `POST_NOTIFICATIONS`，
> 如果用户拒绝通知权限但授予存储权限，`all` 会返回 false，
> 导致不加载音乐。实际上只需要存储权限就能扫描音乐。

### 5.4 易错点

- ❌ 忘记在 Manifest 中声明权限 → requestPermissions 无效
- ❌ 在 onCreate 之前调用 requestPermissions → 崩溃
- ❌ 使用已废弃的 onRequestPermissionsResult → Lint 警告
- ❌ 不处理"永久拒绝"（用户勾选不再询问）→ 无法再次请求

---

## 第六章 组件间通信

### 6.1 概念

Android 组件间通信有四种主要方式：

| 方式 | 方向 | 适用场景 | 本项目使用 |
|------|------|---------|-----------|
| Intent + startService | Activity → Service | 发送控制命令 | ✅ 播放/暂停/切歌 |
| Broadcast | Service → Activity | 一对多通知 | ✅ UI 状态更新 |
| PendingIntent | 通知栏 → 应用 | 跨进程回调 | ✅ 通知栏控制 |
| Binder | Activity ↔ Service | 双向通信 | ❌ 未使用 |

### 6.2 项目通信架构图

```
┌──────────────┐    Intent     ┌──────────────┐
│              │ ─────────────→│              │
│  MainActivity│               │ MusicService │
│              │←──────────────│              │
└──────┬───────┘   Broadcast   └──────┬───────┘
       │                             │
       │                             │ 注册接收器
       │                             ▼
       │                      ┌──────────────────┐
       │                      │NotificationReceiver│
       │                      └────────┬─────────┘
       │                               │
       │    PendingIntent(广播)         │ startForegroundService
       │                               │
       └────── 通知栏按钮 ←────────────┘
```

### 6.3 面试问答

**Q1：为什么用 Broadcast 而不是 Binder 通信？**

> - Broadcast：解耦、一对多、不需要绑定服务、实现简单
> - Binder：高效、双向通信、但需要 bindService，生命周期管理复杂
> - 音乐播放器场景：Service 只需通知 UI 更新，不需要 UI 直接调用 Service 方法，
>   Broadcast 更合适

**Q2：LocalBroadcastManager 和普通 Broadcast 有什么区别？**

> - `LocalBroadcastManager`：应用内广播，不经过系统，更安全高效
> - 普通 Broadcast：经过系统分发，可跨应用
> - 注意：LocalBroadcastManager 已在 AndroidX 1.1.0 废弃，
>   推荐使用 LiveData 或 Flow 替代

**Q3：为什么通知栏控制需要 NotificationReceiver 中转？**

> 通知按钮通过 PendingIntent 发送广播，不能直接调用 Service 方法。
> NotificationReceiver 接收广播后，通过 startForegroundService() 将命令转发给 MusicService。
> 这种"中转"模式确保了通知栏点击的可靠性。

**Q4：RECEIVER_EXPORTED 和 RECEIVER_NOT_EXPORTED 的区别？**

> - `RECEIVER_NOT_EXPORTED`：只接收本应用发送的广播（默认推荐）
> - `RECEIVER_EXPORTED`：可以接收其他应用发送的广播
> - Android 13+ 必须显式指定，否则 Lint 报错
> - 本项目所有广播都是应用内部通信，使用 NOT_EXPORTED

---

## 第七章 MediaStore 与内容提供者

### 7.1 概念

MediaStore 是 Android 系统提供的 ContentProvider，维护设备上所有媒体文件的索引数据库。

```
┌────────────┐     ContentResolver      ┌──────────────┐
│  本应用     │ ──────────────────────→  │  MediaStore   │
│            │ ←──────────────────────  │ (系统数据库)   │
└────────────┘     Cursor 结果集        └──────────────┘
                                              │
                                              │ 自动索引
                                              ▼
                                       ┌──────────────┐
                                       │  设备存储     │
                                       │ (音频/视频/图片)│
                                       └──────────────┘
```

### 7.2 项目代码实例

```kotlin
// MusicScanner.kt —— 查询流程
val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI  // "表名"
val projection = arrayOf(_ID, TITLE, ARTIST, DURATION)        // "SELECT"
val selection = "${IS_MUSIC} != 0"                             // "WHERE"
val sortOrder = "${TITLE} ASC"                                 // "ORDER BY"

val cursor = resolver.query(collection, projection, selection, null, sortOrder)
cursor?.use {
    val idColumn = it.getColumnIndexOrThrow(_ID)
    while (it.moveToNext()) {
        val id = it.getLong(idColumn)
        val uri = Uri.withAppendedPath(EXTERNAL_CONTENT_URI, id.toString())
        // content://media/external/audio/media/33
    }
}
```

### 7.3 面试问答

**Q1：ContentProvider 和 ContentResolver 的关系？**

> - `ContentProvider`：数据提供方，对外暴露标准接口（query/insert/update/delete）
> - `ContentResolver`：数据消费方，通过 URI 调用 Provider 的接口
> - 关系：ContentResolver 是 ContentProvider 的客户端代理
> - 类比：ContentProvider 是服务器，ContentResolver 是 HTTP 客户端

**Q2：MediaStore 查询和直接读文件有什么区别？**

| 对比 | MediaStore | 直接读文件 |
|------|-----------|-----------|
| 速度 | 快（查数据库索引） | 慢（遍历目录） |
| 权限 | READ_MEDIA_AUDIO | READ_EXTERNAL_STORAGE + 文件路径访问 |
| 元数据 | 直接获取标题/艺术家等 | 需要自己解析文件头 |
| Android 10+ | 推荐方式 | 受限（Scoped Storage） |

**Q3：Cursor 为什么要用 use{} 包裹？**

> `use{}` 是 Kotlin 的扩展函数，确保 Cursor 在使用完毕后自动关闭。
> 等价于 Java 的 try-finally { cursor.close() }。
> 不关闭 Cursor 会导致内存泄漏和数据库连接泄漏。

**Q4：Uri.withAppendedPath() 构建的 URI 长什么样？**

> `content://media/external/audio/media/33`
> - `content://`：固定前缀，表示内容 URI
> - `media`：授权者（Authority）
> - `external/audio/media`：路径，表示外部存储的音频媒体表
> - `33`：记录 ID
> 这个 URI 可以直接传给 MediaPlayer.setDataSource() 播放

### 7.4 易错点

- ❌ 忘记请求存储权限 → query 返回 null 或空 Cursor
- ❌ 不关闭 Cursor → 内存泄漏
- ❌ 使用 getColumnIndex 而非 getColumnIndexOrThrow → 列名拼写错误时不报错
- ❌ 在主线程执行查询 → ANR

---

## 第八章 RecyclerView 与列表优化

### 8.1 概念

RecyclerView 是 Android 官方推荐的高性能列表控件，核心是**视图复用**机制。

### 8.2 核心组件关系

```
RecyclerView
    ├── Adapter（数据桥梁）
    │   ├── onCreateViewHolder()：创建 ViewHolder
    │   ├── onBindViewHolder()：绑定数据到 ViewHolder
    │   └── getItemCount()：数据总数
    ├── ViewHolder（视图容器）
    │   └── 持有列表项中所有 View 的引用
    └── LayoutManager（布局管理）
        ├── LinearLayoutManager：线性列表
        ├── GridLayoutManager：网格
        └── StaggeredGridLayoutManager：瀑布流
```

### 8.3 项目代码实例

```kotlin
// SongAdapter.kt
class SongAdapter(
    private var songs: List<Song>,
    private val onSongClick: (Int) -> Unit   // Lambda 回调
) : RecyclerView.Adapter<SongAdapter.SongViewHolder>() {

    inner class SongViewHolder(val binding: ItemSongBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongViewHolder {
        val binding = ItemSongBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return SongViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SongViewHolder, position: Int) {
        val song = songs[position]
        holder.binding.textSongTitle.text = song.title
        holder.binding.textSongArtist.text = song.artist
        holder.binding.root.setOnClickListener { onSongClick(position) }
    }

    override fun getItemCount(): Int = songs.size
}
```

### 8.4 面试问答

**Q1：RecyclerView 和 ListView 的区别？**

| 对比 | ListView | RecyclerView |
|------|----------|-------------|
| ViewHolder | 可选 | 强制 |
| 布局方式 | 仅垂直 | 线性/网格/瀑布流 |
| 列表项动画 | 无 | ItemAnimator |
| 局部刷新 | 不支持 | notifyItemChanged() |
| 分割线 | addHeaderView | ItemDecoration |
| 性能 | 一般 | 更优（四级缓存） |

**Q2：RecyclerView 的缓存层级有哪些？**

| 缓存层级 | 名称 | 作用 | 容量 |
|----------|------|------|------|
| 一级 | Scrap | 屏幕内临时分离的 View | 无限制 |
| 二级 | Cache | 屏幕外刚滑出的 View | 默认2个 |
| 三级 | ViewCacheExtension | 自定义缓存 | 开发者定义 |
| 四级 | RecycledViewPool | 按 viewType 缓存 | 默认5个/viewType |

**Q3：notifyDataSetChanged 和 notifyItemChanged 的区别？**

> - `notifyDataSetChanged()`：全量刷新，无动画，性能差
> - `notifyItemChanged(pos)`：局部刷新，有默认动画，性能好
> - 最佳实践：使用 DiffUtil 自动计算差异并局部更新

**Q4：为什么 onBindViewHolder 中不能做耗时操作？**

> onBindViewHolder 在滚动时高频调用，如果执行耗时操作（如图片加载），
> 会导致列表卡顿。正确做法：图片用 Glide/Coil 异步加载，复杂计算在 IO 线程。

### 8.5 易错点

- ❌ 在 onBindViewHolder 中创建新对象 → 频繁 GC，卡顿
- ❌ 不处理列表项点击事件的 position 更新 → 点击错位
- ❌ 使用 notifyDataSetChanged 而非局部更新 → 闪烁、无动画

---

## 第九章 ViewBinding 视图绑定

### 9.1 概念

ViewBinding 是 Android 官方的视图绑定方案，为每个 XML 布局生成一个绑定类。

### 9.2 三种视图访问方式对比

| 方式 | 类型安全 | 空安全 | 代码量 | 本项目使用 |
|------|---------|--------|--------|-----------|
| `findViewById` | ❌ 需强转 | ❌ 可能 null | 多 | ❌ |
| Kotlin 合成属性 | ✅ | ❌ | 少 | ❌ (已废弃) |
| **ViewBinding** | ✅ | ✅ | 中 | ✅ |

### 9.3 项目代码实例

```kotlin
// Activity 中使用
private lateinit var binding: ActivityMainBinding

override fun onCreate(savedInstanceState: Bundle?) {
    binding = ActivityMainBinding.inflate(layoutInflater)
    setContentView(binding.root)
    binding.textNowPlayingTitle.text = "歌曲名"
}

// Adapter 中使用
override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongViewHolder {
    val binding = ItemSongBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    return SongViewHolder(binding)
}
```

### 9.4 面试问答

**Q1：ViewBinding 和 DataBinding 的区别？**

> - ViewBinding：只绑定视图，不支持数据绑定表达式
> - DataBinding：支持布局中的数据绑定表达式 `android:text="@{user.name}"`
> - ViewBinding 更轻量，编译更快；DataBinding 功能更强但更复杂
> - 如果只需要替代 findViewById，选 ViewBinding

**Q2：为什么 Kotlin 合成属性（kotlinx.android.synthetic）被废弃？**

> 1. 不支持类型安全（可能 ClassCastException）
> 2. 不支持空安全（可能 NPE）
> 3. 全局命名空间污染（不同布局的同名 ID 冲突）
> 4. Kotlin 1.4+ 已正式废弃

---

## 第十章 Kotlin 协程

### 10.1 概念

协程是 Kotlin 的轻量级线程方案，用于简化异步编程。

### 10.2 项目代码实例

```kotlin
// MainActivity.kt —— 在 IO 线程扫描音乐，主线程更新 UI
private fun loadMusic() {
    lifecycleScope.launch {                    // ① 在主线程启动协程
        val songs = withContext(Dispatchers.IO) {  // ② 切换到 IO 线程
            MusicScanner.scanMusic(this@MainActivity)  // ③ 执行耗时操作
        }                                          // ④ 自动切回主线程
        songAdapter.updateSongs(songs)             // ⑤ 安全更新 UI
    }
}
```

### 10.3 面试问答

**Q1：协程和线程的区别？**

| 对比 | 线程 | 协程 |
|------|------|------|
| 创建成本 | 高（约1MB栈空间） | 极低（约几十字节） |
| 切换成本 | 高（内核态切换） | 低（用户态切换） |
| 数量上限 | 几千 | 几十万 |
| 调度方式 | OS 抢占式 | 协作式 |

**Q2：lifecycleScope 和 viewModelScope 的区别？**

> - `lifecycleScope`：与 Activity/Fragment 生命周期绑定，onDestroy 时自动取消
> - `viewModelScope`：与 ViewModel 生命周期绑定，ViewModel 清除时自动取消
> - 都能避免协程泄漏

**Q3：withContext 切换线程后，协程会阻塞吗？**

> 不会。`withContext` 是**挂起函数**，它挂起当前协程但不阻塞线程。
> 线程可以去做其他工作，等 withContext 内的操作完成后，协程恢复执行。
> 这就是"非阻塞式挂起"——协程的核心优势。

**Q4：Dispatchers 有哪几种？**

| 调度器 | 线程 | 适用场景 |
|--------|------|---------|
| `Dispatchers.Main` | 主线程 | UI 操作 |
| `Dispatchers.IO` | IO 线程池（64+线程） | 文件/网络/数据库 |
| `Dispatchers.Default` | 计算线程池（CPU核心数） | 排序、解析、计算 |
| `Dispatchers.Unconfined` | 不指定 | 特殊场景 |

### 10.4 易错点

- ❌ 在 IO 线程更新 UI → CalledFromWrongThreadException
- ❌ 不使用 lifecycleScope → Activity 销毁后协程仍在运行（泄漏）
- ❌ 混淆挂起和阻塞 → 在协程中使用 Thread.sleep 而非 delay

---

## 第十一章 Parcelable 序列化

### 11.1 概念

Parcelable 是 Android 的高性能序列化接口，用于跨组件（Intent、Bundle）传递对象。

### 11.2 项目代码实例

```kotlin
// Song.kt
data class Song(
    val id: Long,
    val title: String,
    val duration: Long,
    val uri: Uri
) : Parcelable {

    // 从 Parcel 反序列化（读取顺序必须与写入一致！）
    constructor(parcel: Parcel) : this(
        parcel.readLong(),                    // id
        parcel.readString() ?: "",            // title
        parcel.readLong(),                    // duration
        Uri.parse(parcel.readString() ?: "")  // uri（String → Uri）
    )

    // 序列化写入 Parcel
    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeLong(id)
        parcel.writeString(title)
        parcel.writeLong(duration)
        parcel.writeString(uri.toString())     // Uri → String
    }

    companion object CREATOR : Parcelable.Creator<Song> {
        override fun createFromParcel(parcel: Parcel): Song = Song(parcel)
        override fun newArray(size: Int): Array<Song?> = arrayOfNulls(size)
    }
}
```

### 11.3 面试问答

**Q1：Parcelable 和 Serializable 的区别？**

| 对比 | Parcelable | Serializable |
|------|-----------|-------------|
| 性能 | **约10倍快** | 慢 |
| 实现 | 手动读写 | 标记接口 |
| 原理 | 直接内存操作 | 反射机制 |
| 适用 | Intent、Bundle 传递 | 持久化、网络传输 |
| 推荐 | Android 组件间 | Java 通用场景 |

**Q2：为什么 Parcelable 比 Serializable 快？**

> - Parcelable：直接在内存中读写 Parcel 缓冲区，无额外开销
> - Serializable：通过反射获取类信息，创建大量临时对象，触发频繁 GC

**Q3：writeToParcel 和构造函数的读写顺序为什么必须一致？**

> Parcel 是顺序读写的流式结构，没有索引或键值对。
> 写入顺序决定了数据在 Parcel 中的排列位置，
> 读取时必须按相同顺序取出，否则数据错位或类型不匹配导致崩溃。

### 11.4 易错点

- ❌ 读写顺序不一致 → 运行时崩溃或数据错乱
- ❌ 忘记实现 CREATOR → 运行时崩溃
- ❌ Uri 直接写入 Parcel → Uri 不是 Parcelable，需转为 String

---

## 第十二章 通知系统

### 12.1 概念

Android 8.0+ 引入通知渠道（NotificationChannel），用户可以按渠道管理通知行为。

### 12.2 项目代码实例

```kotlin
// 创建通知渠道
val channel = NotificationChannel(CHANNEL_ID, "音乐播放", IMPORTANCE_LOW)
channel.description = "音乐播放通知"
manager.createNotificationChannel(channel)

// 构建媒体通知
val notification = NotificationCompat.Builder(this, CHANNEL_ID)
    .setContentTitle(song?.title)
    .setContentText(song?.artist)
    .setSmallIcon(android.R.drawable.ic_media_play)
    .addAction(ic_previous, "上一首", prevPendingIntent)
    .addAction(if (isPlaying) ic_pause else ic_play, "播放/暂停", playPausePendingIntent)
    .addAction(ic_next, "下一首", nextPendingIntent)
    .setStyle(
        NotificationCompat.MediaStyle()
            .setMediaSession(mediaSession?.sessionToken)
            .setShowActionsInCompactView(0, 1, 2)
    )
    .build()
```

### 12.3 面试问答

**Q1：NotificationChannel 的重要度级别有哪些？**

| 级别 | 声音 | 悬浮通知 | 适用 |
|------|------|---------|------|
| IMPORTANCE_HIGH | ✅ | ✅ | 紧急消息 |
| IMPORTANCE_DEFAULT | ✅ | ❌ | 普通消息 |
| IMPORTANCE_LOW | ❌ | ❌ | 音乐播放 |
| IMPORTANCE_MIN | ❌ | ❌ | 最低优先 |

**Q2：PendingIntent 是什么？为什么通知需要它？**

> PendingIntent 是对 Intent 的封装 + 执行授权。
> 通知由系统进程管理，系统需要代替本应用执行 Intent。
> PendingIntent 授权系统在未来某个时刻执行此 Intent。

**Q3：FLAG_IMMUTABLE 和 FLAG_MUTABLE 的区别？**

> - `FLAG_IMMUTABLE`：Intent 内容不可修改（Android 12+ 强制要求，除非必须修改）
> - `FLAG_MUTABLE`：Intent 内容可修改（如动态更新通知内容）
> - 安全原则：默认使用 IMMUTABLE，仅在需要修改 Extra 时使用 MUTABLE

### 12.4 易错点

- ❌ Android 8.0+ 不创建 NotificationChannel → 通知不显示
- ❌ Android 12+ 不使用 FLAG_IMMUTABLE → 崩溃
- ❌ 前台服务 5 秒内不调用 startForeground → 崩溃

---

## 第十三章 MediaSession 媒体会话

### 13.1 概念

MediaSession 是 Android 5.0 引入的媒体控制框架，用于与系统媒体控制集成。

### 13.2 项目代码实例

```kotlin
// MusicService.kt
mediaSession = MediaSessionCompat(this, "MusicService").apply {
    setCallback(object : MediaSessionCompat.Callback() {
        override fun onPlay() { togglePlayPause() }
        override fun onPause() { togglePlayPause() }
        override fun onSkipToNext() { playNext() }
        override fun onSkipToPrevious() { playPrevious() }
        override fun onSeekTo(pos: Long) { mediaPlayer?.seekTo(pos.toInt()) }
    })
}

// 更新播放状态
mediaSession?.setPlaybackState(
    PlaybackStateCompat.Builder()
        .setActions(ACTION_PLAY or ACTION_PAUSE or ACTION_SKIP_TO_NEXT)
        .setState(PlaybackStateCompat.STATE_PLAYING, currentPosition, 1.0f)
        .build()
)
```

### 13.3 面试问答

**Q1：MediaSession 的作用是什么？**

> 1. 锁屏界面显示媒体控制按钮
> 2. 蓝牙耳机/车载系统按键控制
> 3. 通知栏媒体样式关联
> 4. Android Wear / Android Auto 集成
> 5. 系统音量面板显示当前播放应用

**Q2：MediaSession 和 MediaBrowserService 有什么关系？**

> - `MediaSession`：处理媒体控制命令（播放/暂停/切歌）
> - `MediaBrowserService`：提供媒体库浏览功能 + 内含 MediaSession
> - 简单播放器只需 MediaSession；需要浏览媒体库的应用用 MediaBrowserService

---

## 第十四章 Handler 与消息机制

### 14.1 概念

Handler 是 Android 的线程间通信机制，本项目用于定时更新 SeekBar 进度。

### 14.2 项目代码实例

```kotlin
// MainActivity.kt —— 定时请求播放位置
private fun startSeekBarUpdate() {
    stopSeekBarUpdate()
    seekBarUpdater = object : Runnable {
        override fun run() {
            if (MusicService.isRunning && isPlaying && !isSeeking) {
                // 向 Service 请求当前播放位置
                startService(Intent(this@MainActivity, MusicService::class.java).apply {
                    action = MusicService.ACTION_GET_POSITION
                })
            }
            handler.postDelayed(this, 500)  // 500ms 后再次执行
        }
    }
    handler.post(seekBarUpdater!!)  // 首次立即执行
}
```

### 14.3 面试问答

**Q1：Handler 机制的四大部分是什么？**

| 组件 | 作用 |
|------|------|
| Handler | 发送和处理消息 |
| Message | 消息载体 |
| MessageQueue | 消息队列（按时间排序） |
| Looper | 循环取出消息并分发给 Handler |

**Q2：为什么 Handler 能实现线程切换？**

> Handler 绑定到创建它的线程的 Looper。
> 在子线程中调用 handler.sendMessage()，消息进入主线程的 MessageQueue，
> 主线程的 Looper 取出消息，调用 handler.handleMessage()，此时已在主线程。

**Q3：Handler 可能导致内存泄漏吗？怎么解决？**

> 会。非静态内部类（如 Runnable）隐式持有 Activity 引用，
> 如果 Activity 销毁时 Runnable 还在 MessageQueue 中，Activity 无法回收。
> 解决方案：
> 1. 在 onStop/onDestroy 中调用 handler.removeCallbacks()
> 2. 使用弱引用持有 Activity
> 3. 本项目方案：onStop() 中调用 stopSeekBarUpdate()

---

## 第十五章 Android 版本适配

### 15.1 版本适配要点

| Android 版本 | API | 关键变更 | 本项目适配 |
|-------------|-----|---------|-----------|
| 6.0 | 23 | 运行时权限 | ✅ 请求存储权限 |
| 8.0 | 26 | 通知渠道 + startForegroundService | ✅ 创建渠道 + 使用新 API |
| 10 | 29 | 分区存储 | ✅ 使用 MediaStore API |
| 12 | 31 | PendingIntent 必须指定 FLAG_IMMUTABLE | ✅ 添加 FLAG |
| 13 | 33 | 细粒度媒体权限 + 通知权限 + RECEIVER_EXPORTED | ✅ 全部适配 |
| 14 | 34 | 前台服务类型必须声明 | ✅ mediaPlayback |

### 15.2 项目中的适配代码模式

```kotlin
// 模式1：if-else 版本判断
val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    arrayOf(READ_MEDIA_AUDIO, POST_NOTIFICATIONS)
} else {
    arrayOf(READ_EXTERNAL_STORAGE)
}

// 模式2：ContextCompat 兼容方法
ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

// 模式3：@Suppress("DEPRECATION") 标注旧 API
@Suppress("DEPRECATION")
val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    intent.getParcelableArrayListExtra(EXTRA_SONG_LIST, Song::class.java)
} else {
    intent.getParcelableArrayListExtra(EXTRA_SONG_LIST)
}
```

### 15.3 面试问答

**Q1：Android 10 的分区存储（Scoped Storage）对文件访问有什么影响？**

> - 应用只能访问自己创建的文件和通过 MediaStore/SAF 访问的公共文件
> - 不能直接通过文件路径访问其他应用的文件
> - `READ_EXTERNAL_STORAGE` 不再授予直接文件路径访问权限
> - 推荐使用 MediaStore API 访问媒体文件

**Q2：如何确保应用在不同 Android 版本上正常运行？**

> 1. 在 Manifest 中声明正确的权限和 maxSdkVersion
> 2. 运行时根据 Build.VERSION.SDK_INT 选择不同的 API
> 3. 使用 AndroidX 兼容库（ContextCompat、NotificationCompat 等）
> 4. 在多个 API 级别的模拟器/真机上测试

---

## 附录 面试速查表

### 高频面试题速查

| # | 题目 | 关键答案 |
|---|------|---------|
| 1 | 四大组件 | Activity、Service、BroadcastReceiver、ContentProvider |
| 2 | Service 运行线程 | **主线程**，耗时操作需开子线程 |
| 3 | 前台 Service | 必须显示通知，5秒内 startForeground()，几乎不被杀 |
| 4 | MediaPlayer 换歌 | 必须 release + 重新创建，不能重复 setDataSource |
| 5 | prepare vs prepareAsync | 同步 vs 异步，主线程必须用 prepareAsync |
| 6 | 音频焦点 | AUDIOFOCUS_GAIN/LOSS/LOSS_TRANSIENT |
| 7 | 运行时权限 | 危险权限需用户授权，Android 13 细粒度媒体权限 |
| 8 | RecyclerView 缓存 | Scrap → Cache → Extension → Pool 四级 |
| 9 | Parcelable vs Serializable | 快10倍，手动实现 vs 反射，Android 推荐 Parcelable |
| 10 | ViewBinding vs DataBinding | 轻量视图绑定 vs 支持数据绑定表达式 |
| 11 | 协程优势 | 轻量、挂起不阻塞、结构化并发 |
| 12 | Handler 机制 | Handler + Message + MessageQueue + Looper |
| 13 | PendingIntent | 授权其他进程执行 Intent，FLAG_IMMUTABLE |
| 14 | 通知渠道 | Android 8.0+ 必须，用户可按渠道管理 |
| 15 | MediaSession | 锁屏/蓝牙/车载媒体控制集成 |

### 项目中踩过的坑

| 问题 | 原因 | 解决方案 |
|------|------|---------|
| 权限授予后仍不加载音乐 | `permissions.all` 在通知权限被拒时返回 false | 改为只检查存储权限 |
| registerReceiver Lint 报错 | Android 13+ 必须指定 EXPORTED/NOT_EXPORTED | 使用 ContextCompat.registerReceiver |
| 前台服务崩溃 | 超过 5 秒未调用 startForeground | 在 playSong 中立即调用 |
| 音乐扫描返回空 | API 31 上请求了不存在的 READ_MEDIA_AUDIO | 权限按 API 版本分别处理 |
| ADB 命令不可用 | PowerShell 中 adb 不在 PATH | 使用完整路径 |

### 技术选型理由

| 选择 | 理由 |
|------|------|
| Service 而非 IntentService | IntentService 已废弃，且需要持续运行 |
| Broadcast 而非 LiveData | Service 和 Activity 无共享 ViewModel |
| ViewBinding 而非 DataBinding | 不需要数据绑定表达式，更轻量 |
| 协程而非 RxJava | 官方推荐，学习成本低 |
| MediaPlayer 而非 ExoPlayer | 本地播放足够，ExoPlayer 更适合网络流媒体 |
| MediaStore 而非文件遍历 | 官方推荐，兼容分区存储 |
