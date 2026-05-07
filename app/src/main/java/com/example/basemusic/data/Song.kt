/**
 * 歌曲数据模型
 *
 * 该文件定义了音乐播放器中最核心的数据结构——Song（歌曲）。
 * 每一首歌曲包含以下信息：
 *   - id:       在 MediaStore 数据库中的唯一标识符
 *   - title:    歌曲标题
 *   - artist:   艺术家/歌手名称
 *   - duration: 歌曲时长（毫秒）
 *   - uri:      歌曲文件的内容 URI，用于 MediaPlayer 播放
 *
 * 【知识点：Parcelable 接口】
 * Android 中用于跨进程/跨组件传递数据的序列化接口。
 * 相比 Java 的 Serializable，Parcelable 性能更高（约10倍），
 * 因为它要求开发者手动实现序列化/反序列化逻辑，避免了反射开销。
 *
 * 为什么这里需要 Parcelable？
 * → 因为 Song 列表需要通过 Intent 从 MainActivity 传递给 MusicService，
 *   Intent 的 putParcelableArrayListExtra() 要求对象实现 Parcelable 接口。
 *
 * 实现步骤：
 *   1. 实现 Parcelable 接口
 *   2. 编写从 Parcel 读取数据的次构造函数
 *   3. 重写 writeToParcel() 将数据写入 Parcel
 *   4. 重写 describeContents()（通常返回 0 即可）
 *   5. 创建 CREATOR 伴生对象，提供createFromParcel() 和 newArray()
 */
package com.example.basemusic.data

import android.net.Uri
import android.os.Parcel
import android.os.Parcelable

/**
 * 歌曲数据类
 *
 * @param id       MediaStore 中的音频文件 ID
 * @param title    歌曲标题，显示在列表和播放器中
 * @param artist   艺术家名称
 * @param duration 歌曲总时长，单位为毫秒
 * @param uri      歌曲文件的内容 URI，通过 Uri.withAppendedPath() 构建
 */
data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val duration: Long,
    val uri: Uri
) : Parcelable {

    /**
     * 次构造函数：从 Parcel 中反序列化恢复对象
     *
     * 读取顺序必须与 writeToParcel() 中的写入顺序完全一致！
     * 这是 Parcelable 的核心约束——写入和读取的顺序必须匹配。
     *
     * @param parcel 包含序列化数据的 Parcel 对象
     */
    constructor(parcel: Parcel) : this(
        parcel.readLong(),                        // id: 读取 Long 类型
        parcel.readString() ?: "",                 // title: 读取 String，为空则用默认值
        parcel.readString() ?: "",                 // artist: 同上
        parcel.readLong(),                         // duration: 读取 Long 类型
        Uri.parse(parcel.readString() ?: "")       // uri: 先读字符串再解析为 Uri
    )

    /**
     * 将对象数据序列化写入 Parcel
     *
     * 写入顺序决定了构造函数中的读取顺序，二者必须严格对应。
     * Uri 不是 Parcelable，所以需要先转为字符串再写入。
     *
     * @param parcel 目标 Parcel 对象
     * @param flags  附加标志位，通常为 0
     */
    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeLong(id)
        parcel.writeString(title)
        parcel.writeString(artist)
        parcel.writeLong(duration)
        parcel.writeString(uri.toString())          // Uri → String 写入
    }

    /**
     * 描述内容类型
     * 返回 0 表示普通数据；仅当包含文件描述符时才返回 CONTAINS_FILE_DESCRIPTOR
     */
    override fun describeContents(): Int = 0

    /**
     * CREATOR 伴生对象：Parcelable 的工厂类
     *
     * Android 系统通过此对象来创建 Parcelable 实例。
     * 必须命名为 CREATOR 且实现 Parcelable.Creator 接口。
     *
     * - createFromParcel(): 从单个 Parcel 反序列化一个对象
     * - newArray():         创建指定大小的数组框架（用于批量反序列化）
     */
    companion object CREATOR : Parcelable.Creator<Song> {
        override fun createFromParcel(parcel: Parcel): Song = Song(parcel)
        override fun newArray(size: Int): Array<Song?> = arrayOfNulls(size)
    }
}
