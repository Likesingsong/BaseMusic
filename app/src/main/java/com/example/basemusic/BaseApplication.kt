/**
 * 应用程序入口类
 *
 * 该文件继承自 Application，是整个应用的入口点。
 * 在 AndroidManifest.xml 中通过 android:name=".BaseApplication" 声明。
 *
 * 【知识点：Application 类】
 * Application 是 Android 应用的基类，在整个应用生命周期中只有一个实例。
 * 它是最早被创建的组件，也是最晚被销毁的。
 *
 * 常见用途：
 *   - 全局初始化（如日志库、图片加载库、数据库等）
 *   - 提供全局 Context（通过 applicationContext）
 *   - 管理应用级别的状态和资源
 *
 * 当前为空实现，预留扩展空间。未来可在此初始化：
 *   - 全局异常处理
 *   - 日志框架
 *   - 图片加载库配置
 *   - 数据库实例
 */
package com.example.basemusic

import android.app.Application

class BaseApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 全局初始化代码可在此添加
    }
}
