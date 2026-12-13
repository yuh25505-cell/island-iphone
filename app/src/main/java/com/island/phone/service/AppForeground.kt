package com.island.phone.service

import android.app.Activity
import android.app.Application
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
        ReplyTrace.log(application, "软件到前台")
        // 打开软件时按设置启动静音保活（已经在跑就什么都不会变）
        KeepAliveService.sync(application)
    }

    override fun onActivityStopped(activity: Activity) {
        if (startedCount > 0) startedCount--
        if (startedCount == 0) ReplyTrace.log(application, "软件到后台")
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
