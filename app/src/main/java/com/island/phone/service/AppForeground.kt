package com.island.phone.service

import android.app.Activity
import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle

class AppForeground(private val application: Application) : Application.ActivityLifecycleCallbacks {

    @Volatile
    private var startedCount = 0

    val isForeground: Boolean get() = startedCount > 0

    init {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        startedCount++
        ReplyTrace.log(application, "软件到前台 ${netInfo()}")
        // 打开软件时按设置启动静音保活（已经在跑就什么都不会变）
        KeepAliveService.sync(application)
    }

    override fun onActivityStopped(activity: Activity) {
        if (startedCount > 0) startedCount--
        if (startedCount == 0) ReplyTrace.log(application, "软件到后台 ${netInfo()}")
    }

    // 当前网络和系统「省流量」对岛屿机的限制，后台联网被拦住时从这里能看出来
    private fun netInfo(): String = runCatching {
        val cm = application.getSystemService(ConnectivityManager::class.java)
        val limit = when (cm.restrictBackgroundStatus) {
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED -> "省流量未开"
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED -> "省流量已开但岛屿机已放行"
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED -> "省流量已开且岛屿机后台被限制"
            else -> "省流量状态未知"
        }
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val kind = when {
            caps == null -> "无网络"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
            else -> "其他网络"
        }
        "网络=$kind 按流量计费=${cm.isActiveNetworkMetered} $limit"
    }.getOrDefault("网络信息读取失败")

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
