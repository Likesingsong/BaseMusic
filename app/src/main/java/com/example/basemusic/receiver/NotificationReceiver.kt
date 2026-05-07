/**
 * 通知栏控制广播接收器
 *
 * 该文件接收通知栏按钮的点击事件，并将命令转发给 MusicService。
 *
 * 【知识点：BroadcastReceiver】
 * BroadcastReceiver 是 Android 四大组件之一，用于接收和响应广播消息。
 *
 * 本项目中的广播通信链路：
 *   通知栏按钮 → PendingIntent → 系统发送广播 → NotificationReceiver 接收
 *   → startForegroundService() → MusicService.onStartCommand() 处理命令
 *
 * 【知识点：为什么需要 NotificationReceiver？】
 * 通知栏的按钮点击由系统进程处理，通过 PendingIntent 发送广播。
 * MusicService 虽然也注册了接收器，但通知的 PendingIntent 只能发送广播，
 * 不能直接调用 Service 的方法。因此需要一个 BroadcastReceiver 作为中转。
 *
 * 另一种方案：使用 PendingIntent.getService() 直接启动 Service，
 * 但在某些 Android 版本上行为不一致，使用广播更可靠。
 *
 * 【知识点：setPackage 限制广播范围】
 * 发送广播时调用 intent.setPackage(packageName) 可以限制广播只发送给
 * 同一应用的接收器，提高安全性并减少不必要的广播分发。
 * MusicService 注册接收器时也设置了 RECEIVER_NOT_EXPORTED，
 * 两者配合确保只有本应用内的广播通信。
 */
package com.example.basemusic.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.basemusic.service.MusicService

/**
 * 通知栏控制按钮的广播接收器
 *
 * 接收通知栏中上一首、播放/暂停、下一首、停止按钮的点击广播，
 * 将相同的 Action 转发给 MusicService 执行。
 */
class NotificationReceiver : BroadcastReceiver() {

    /**
     * 接收到广播时调用
     *
     * 工作流程：
     *   1. 从接收到的 Intent 中获取 Action（如 ACTION_PLAY_PAUSE）
     *   2. 创建新的 Intent 指向 MusicService，设置相同的 Action
     *   3. 使用 startForegroundService() 启动服务
     *
     * 【知识点：startForegroundService vs startService】
     * Android 8.0+ 要求前台服务使用 startForegroundService() 启动，
     * 它会在服务未运行时创建服务，并要求服务在 5 秒内调用 startForeground()。
     *
     * @param context 上下文
     * @param intent  接收到的广播 Intent，包含通知栏按钮的 Action
     */
    override fun onReceive(context: Context, intent: Intent) {
        // 将通知栏按钮的 Action 原样转发给 MusicService
        val serviceIntent = Intent(context, MusicService::class.java).apply {
            action = intent.action
        }
        // 根据 Android 版本选择启动方式
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
    }
}
