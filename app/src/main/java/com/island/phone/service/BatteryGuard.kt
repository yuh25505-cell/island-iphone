package com.island.phone.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

// 「允许后台一直运行」：手机的省电功能会在你刷别的软件时把岛屿机的网络和计算冻住，
// 回复要等点回软件才继续。加入电池白名单后，系统不再对岛屿机限电
object BatteryGuard {
    fun isUnrestricted(context: Context): Boolean =
        runCatching {
            context.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)

    // 先弹系统自带的「允许一直在后台运行」确认框；这台手机不支持就依次退到电池优化列表、软件详情页
    fun request(context: Context) {
        val pkg = context.packageName
        val target = Uri.parse("package:$pkg")
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(target)
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val detail = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(target)
        for (intent in listOf(direct, list, detail)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }
}
