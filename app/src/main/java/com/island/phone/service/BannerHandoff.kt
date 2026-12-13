package com.island.phone.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.Context

// 弹下一条消息横幅之前，把上一条还挂在屏幕上的横幅收掉：撤下来，再原样静悄悄放回通知栏。
// 这样消息可以跟着打字节奏一条条弹，横幅不会叠在一起、也不会把旧的又轮流弹回来
object BannerHandoff {
    // 这么久以内发出的通知，横幅可能还没收回去
    private const val BANNER_MS = 6000L

    @SuppressLint("MissingPermission")
    fun quiet(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val now = System.currentTimeMillis()
        runCatching {
            manager.activeNotifications
                // 编号小于 0 的是已经静悄悄放回去过的，不用再处理
                .filter { it.tag?.startsWith("chat:") == true && it.id > 0 && now - it.postTime < BANNER_MS }
                .forEach { card ->
                    val silent = Notification.Builder.recoverBuilder(context, card.notification)
                        .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                        .setOnlyAlertOnce(true)
                        .build()
                    manager.cancel(card.tag, card.id)
                    manager.notify(card.tag, -card.id, silent)
                }
        }
    }
}
