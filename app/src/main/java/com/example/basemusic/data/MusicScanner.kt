/**
 * 音乐扫描器
 *
 * 该文件负责从设备存储中扫描和检索音乐文件。
 * 使用 Android 的 MediaStore API 查询系统媒体数据库，获取所有音频文件信息。
 *
 * 【知识点：MediaStore】
 * MediaStore 是 Android 提供的内容提供者（ContentProvider），
 * 它维护了设备上所有媒体文件（音频、视频、图片）的索引数据库。
 * 应用通过 ContentResolver 查询 MediaStore，无需直接访问文件系统。
 *
 * 优势：
 *   - 统一的媒体文件访问接口，屏蔽了文件系统差异
 *   - 自动扫描和索引，无需手动遍历目录
 *   - 支持按标题、艺术家、专辑等元数据排序和筛选
 *
 * 【知识点：object 单例】
 * Kotlin 中使用 object 关键字声明单例类，整个应用中只有一个 MusicScanner 实例。
 * 这比 Java 的单例模式（私有构造 + 静态实例）更简洁安全。
 *
 * 【知识点：ContentResolver 查询】
 * 查询流程：ContentResolver.query(uri, projection, selection, selectionArgs, sortOrder)
 *   - uri:        要查询的内容 URI（类似数据库的表名）
 *   - projection: 要返回的列（类似 SELECT 子句）
 *   - selection:  筛选条件（类似 WHERE 子句）
 *   - sortOrder:  排序方式（类似 ORDER BY 子句）
 * 返回 Cursor 对象，类似 JDBC 的 ResultSet，通过游标遍历查询结果。
 */
package com.example.basemusic.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log

/**
 * 音乐扫描单例对象
 *
 * 通过查询 MediaStore.Audio.Media 获取设备上的音乐文件列表。
 * 使用 object 声明确保全局唯一实例。
 */
object MusicScanner {

    private const val TAG = "MusicScanner"

    /**
     * 扫描设备上的音乐文件
     *
     * 完整流程：
     *   1. 根据 Android 版本选择查询 URI
     *   2. 定义要查询的列（投影）
     *   3. 定义筛选条件（仅查询音乐类型）
     *   4. 执行查询并遍历 Cursor
     *   5. 将每条记录转换为 Song 对象
     *
     * 【知识点：API 版本兼容】
     * Android 10 (Q, API 29) 引入了分区存储（Scoped Storage），
     * 推荐使用 MediaStore.Audio.Media.getContentUri(VOLUME_EXTERNAL)
     * 而非传统的 EXTERNAL_CONTENT_URI，但二者在功能上等价。
     *
     * @param context 上下文对象，用于获取 ContentResolver
     * @return 扫描到的歌曲列表，按标题升序排列
     */
    fun scanMusic(context: Context): List<Song> {
        val songs = mutableListOf<Song>()

        // ContentResolver：Android 四大组件之外的核心 API，
        // 用于访问 ContentProvider 提供的数据（此处即 MediaStore）
        val resolver: ContentResolver = context.contentResolver

        // 【步骤1】选择查询 URI
        // Android 10+ 推荐使用 getContentUri(VOLUME_EXTERNAL)
        // 旧版本使用 EXTERNAL_CONTENT_URI（两者效果相同）
        val collection = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        // 【步骤2】定义投影（Projection）—— 要查询的列
        // 类似 SQL 的 SELECT 子句，只查询需要的列以提高性能
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,       // 文件唯一 ID，用于构建内容 URI
            MediaStore.Audio.Media.TITLE,     // 歌曲标题
            MediaStore.Audio.Media.ARTIST,    // 艺术家名称
            MediaStore.Audio.Media.DURATION,  // 时长（毫秒）
        )

        // 【步骤3】定义筛选条件（Selection）—— 类似 SQL 的 WHERE 子句
        // IS_MUSIC != 0 确保只查询音乐类型的文件（排除录音、通知音等）
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"

        // 排序方式：按标题升序排列
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        Log.d(TAG, "Querying MediaStore: collection=$collection, selection=$selection")

        // 【步骤4】执行查询
        // query() 返回 Cursor 对象，可能为 null（如权限不足）
        var cursor: android.database.Cursor? = null
        try {
            cursor = resolver.query(
                collection,    // 查询的 URI
                projection,    // 返回的列
                selection,     // 筛选条件
                null,          // 筛选参数（selection 中的占位符值，此处无占位符）
                sortOrder      // 排序方式
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query MediaStore", e)
        }

        // 【步骤5】遍历 Cursor 提取数据
        // cursor?.use {} 确保遍历结束后自动关闭 Cursor，释放资源
        // use{} 是 Kotlin 的扩展函数，实现了 AutoCloseable 接口的对象的安全使用模式
        cursor?.use {
            Log.d(TAG, "Cursor count: ${it.count}")

            // 获取列索引——通过列名获取该列在结果集中的位置
            // getColumnIndexOrThrow() 在列名不存在时抛出异常（比返回 -1 更安全）
            val idColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durationColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

            // moveToNext() 将游标移到下一行，遍历所有结果
            while (it.moveToNext()) {
                val id = it.getLong(idColumn)
                val title = it.getString(titleColumn) ?: "未知标题"
                val artist = it.getString(artistColumn) ?: "未知艺术家"
                val duration = it.getLong(durationColumn)

                Log.d(TAG, "Found: id=$id, title=$title, artist=$artist, duration=$duration")

                // 过滤掉时长为 0 的记录（可能是损坏的文件或不完整的元数据）
                if (duration > 0) {
                    // 【关键】通过 ID 构建内容 URI
                    // Uri.withAppendedPath() 将 ID 追加到基础 URI 后面
                    // 例如：content://media/external/audio/media/33
                    // 这个 URI 可以直接传给 MediaPlayer.setDataSource() 进行播放
                    val contentUri: Uri = Uri.withAppendedPath(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id.toString()
                    )
                    songs.add(Song(id, title, artist, duration, contentUri))
                }
            }
        }

        Log.d(TAG, "Total songs found: ${songs.size}")
        return songs
    }
}
