/**
 * 歌曲列表适配器
 *
 * 该文件是 RecyclerView 的适配器，负责将歌曲数据绑定到列表项视图。
 *
 * 【知识点：RecyclerView.Adapter 工作原理】
 * Adapter 是 RecyclerView 的核心组件，采用"生产者-消费者"模式：
 *   - onCreateViewHolder(): 生产 ViewHolder（视图容器），只在需要新视图时调用
 *   - onBindViewHolder():   填充数据到 ViewHolder，滚动时频繁调用
 *   - getItemCount():       告知列表总项数
 *
 * 【知识点：ViewHolder 模式】
 * ViewHolder 持有列表项中所有视图的引用，避免每次绑定都调用 findViewById()。
 * RecyclerView 强制使用此模式，相比 ListView 的可选 ViewHolder 是一大改进。
 *
 * 【知识点：ViewBinding 在 Adapter 中的使用】
 * 传统方式：LayoutInflater.inflate() + findViewById()
 * ViewBinding 方式：ItemSongBinding.inflate() 直接获取类型安全的绑定对象
 * 优势：编译期检查、空安全、代码简洁
 *
 * 【知识点：列表项点击事件】
 * 通过构造函数传入 Lambda 回调 (Int) -> Unit，
 * 比 interface 实现更简洁，是 Kotlin 的惯用写法。
 */
package com.example.basemusic.adapter

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.basemusic.data.Song
import com.example.basemusic.databinding.ItemSongBinding
import java.util.Locale

/**
 * 歌曲列表适配器
 *
 * @param songs       歌曲数据列表
 * @param onSongClick 列表项点击回调，参数为点击位置索引
 */
class SongAdapter(
    private var songs: List<Song>,
    private val onSongClick: (Int) -> Unit
) : RecyclerView.Adapter<SongAdapter.SongViewHolder>() {

    // 当前正在播放的歌曲索引，-1 表示无播放
    private var currentPlayingIndex: Int = -1

    /**
     * ViewHolder：持有列表项的视图绑定对象
     *
     * 通过 binding 直接访问视图，无需 findViewById。
     * inner class 可以访问外部类的成员。
     */
    inner class SongViewHolder(val binding: ItemSongBinding) :
        RecyclerView.ViewHolder(binding.root)

    /**
     * 创建 ViewHolder
     *
     * 当 RecyclerView 需要新的列表项视图时调用。
     * 使用 ItemSongBinding.inflate() 替代传统的 LayoutInflater.inflate()，
     * 返回的 binding 对象包含了对所有子视图的类型安全引用。
     *
     * @param parent   父视图组（即 RecyclerView 本身）
     * @param viewType 视图类型（用于多类型列表，本项目只有一种类型）
     */
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongViewHolder {
        val binding = ItemSongBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return SongViewHolder(binding)
    }

    /**
     * 绑定数据到 ViewHolder
     *
     * 当列表项滚动到屏幕可见区域时调用。
     * 将 Song 对象的数据设置到对应的视图上。
     *
     * 注意：此方法会频繁调用，应避免耗时操作。
     *
     * @param holder   要绑定的 ViewHolder
     * @param position 列表项位置
     */
    override fun onBindViewHolder(holder: SongViewHolder, position: Int) {
        val song = songs[position]

        // 设置歌曲信息
        holder.binding.textSongTitle.text = song.title
        holder.binding.textSongArtist.text = song.artist
        holder.binding.textSongDuration.text = formatDuration(song.duration)

        // 设置列表项点击事件
        holder.binding.root.setOnClickListener {
            onSongClick(position)
        }

        // 当前播放的歌曲标题高亮显示（紫色）
        // 0xFFBB86FC 是 Material Design 的紫色强调色
        // 0xFFFFFFFF 是白色
        holder.binding.textSongTitle.setTextColor(
            if (position == currentPlayingIndex) 0xFFBB86FC.toInt()
            else 0xFFFFFFFF.toInt()
        )
    }

    /**
     * 返回列表项总数
     */
    override fun getItemCount(): Int = songs.size

    /**
     * 更新歌曲列表数据
     *
     * 【知识点：notifyDataSetChanged vs 局部更新】
     * notifyDataSetChanged() 通知整个列表刷新，简单但效率低。
     * 更优方案：DiffUtil（自动计算差异并局部更新）
     * 本项目为入门级，使用简单方案即可。
     *
     * @SuppressLint("NotifyDataSetChanged") 抑制 Lint 警告，
     * 提示应使用更高效的局部更新方法。
     */
    @SuppressLint("NotifyDataSetChanged")
    fun updateSongs(newSongs: List<Song>) {
        songs = newSongs
        notifyDataSetChanged()
    }

    /**
     * 设置当前播放的歌曲索引
     *
     * 使用 notifyItemChanged() 局部更新，只刷新变化的列表项，
     * 比 notifyDataSetChanged() 更高效，且自带默认动画效果。
     *
     * @param index 当前播放歌曲的索引，-1 表示无播放
     */
    fun setCurrentPlaying(index: Int) {
        val oldIndex = currentPlayingIndex
        currentPlayingIndex = index
        // 刷新旧位置（取消高亮）
        if (oldIndex >= 0) notifyItemChanged(oldIndex)
        // 刷新新位置（添加高亮）
        if (index >= 0) notifyItemChanged(index)
    }

    /**
     * 格式化时长
     *
     * 将毫秒转换为 "分:秒" 格式
     */
    private fun formatDuration(duration: Long): String {
        val seconds = (duration / 1000).toInt()
        val minutes = seconds / 60
        val remainingSeconds = seconds % 60
        return String.format(Locale.CHINA, "%d:%02d", minutes, remainingSeconds)
    }
}
