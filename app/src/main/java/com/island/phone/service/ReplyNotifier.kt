package com.island.phone.service

import android.annotation.SuppressLint
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.island.phone.MainActivity
import com.island.phone.R
import com.island.phone.data.files.RingtoneFiles
import com.island.phone.data.settings.RingtoneStore
import com.island.phone.data.settings.SystemPrefsStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

enum class NotifyTestResult { SENT, NO_PERMISSION, CHANNEL_OFF }

object ReplyNotifier {
    const val RUNNING_ID = 1001
    const val EXTRA_CHAT_ID = "island.open_chat_id"
    private const val CHAT_TASK_PREFIX = "chat:"
    private const val TEST_ID = 1002
    private const val CHANNEL_RUNNING = "reply_running"

    // 消息通知要像微信、QQ 那样从屏幕上方弹出来，渠道重要程度必须是「高」。
    // 系统不让软件事后改渠道的重要程度，所以换了新编号，旧的两个在 ensureChannels 里删掉
    private const val CHANNEL_DONE = "reply_done_v2"
    private const val CHANNEL_DONE_CUSTOM = "reply_done_custom_v2"
    private const val LEGACY_DONE = "reply_done"
    private const val LEGACY_DONE_CUSTOM = "reply_done_custom"

    // 每个会话的通知里最多保留几条，超过这个时间的旧消息不再带着
    private const val MAX_LINES = 8
    private const val LINE_LIFETIME_MS = 10 * 60 * 1000L

    private class Line(val text: String, val time: Long)

    private val history = ConcurrentHashMap<Int, ArrayList<Line>>()

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_RUNNING,
                context.getString(R.string.reply_channel_running),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        manager.deleteNotificationChannel(LEGACY_DONE)
        manager.deleteNotificationChannel(LEGACY_DONE_CUSTOM)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DONE,
                context.getString(R.string.reply_channel_done),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        // 选了自己导入的铃声时用这个渠道：系统不出声，由岛屿机自己播放选中的铃声
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DONE_CUSTOM,
                context.getString(R.string.reply_channel_done_custom),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { setSound(null, null) },
        )
    }

    fun buildRunning(context: Context, count: Int = 1): Notification =
        NotificationCompat.Builder(context, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_stat_island)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(
                if (count > 1) {
                    context.getString(R.string.reply_running_count, count)
                } else {
                    context.getString(R.string.reply_running_text)
                },
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openAppIntent(context))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    fun notifyDone(context: Context, taskId: String, title: String, text: String) {
        val preview = text.replace(Regex("\\s+"), " ").trim().take(100)
        post(context, taskId, title, preview)
    }

    fun notifyFailed(context: Context, taskId: String, title: String) {
        post(context, taskId, title, context.getString(R.string.reply_failed_text))
    }

    // 聊天里对方发来的一条消息：每条都单独弹一次通知（像微信、QQ）。
    // 同一个会话的通知合在一张卡里，新消息一条条叠上去，点进去再看完整内容
    fun notifyMessage(context: Context, taskId: String, title: String, text: String) {
        val line = text.replace(Regex("\\s+"), " ").trim().take(100)
        if (line.isEmpty()) return
        val id = taskId.hashCode()
        val now = System.currentTimeMillis()
        val lines = synchronized(history) {
            val list = history.getOrPut(id) { ArrayList() }
            list.removeAll { now - it.time > LINE_LIFETIME_MS }
            list.add(Line(line, now))
            while (list.size > MAX_LINES) list.removeAt(0)
            ArrayList(list)
        }
        postMessages(context, taskId, title, lines)
    }

    // 是不是真的会弹通知：设置里开着、系统放行了（给调用的人决定要不要按条稍等一下）
    fun enabled(context: Context): Boolean {
        if (!SystemPrefsStore.notifyDoneEnabled(context)) return false
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // 打开系统里「消息通知」这一类的设置页，在那里开横幅（悬浮）弹出
    fun openBannerSettings(context: Context) {
        ensureChannels(context)
        val channelId = if (doneTone(context) != null) CHANNEL_DONE_CUSTOM else CHANNEL_DONE
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun cancel(context: Context, taskId: String) {
        history.remove(taskId.hashCode())
        NotificationManagerCompat.from(context).cancel(taskId.hashCode())
    }

    // 设置里的「发送测试消息」。不看「回复完成通知」开关，只检查系统有没有放行
    @SuppressLint("MissingPermission")
    fun sendTest(context: Context): NotifyTestResult {
        ensureChannels(context)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return NotifyTestResult.NO_PERMISSION
        }
        val compat = NotificationManagerCompat.from(context)
        if (!compat.areNotificationsEnabled()) return NotifyTestResult.NO_PERMISSION
        val tone = doneTone(context)
        val channelId = if (tone != null) CHANNEL_DONE_CUSTOM else CHANNEL_DONE
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) {
            return NotifyTestResult.CHANNEL_OFF
        }
        compat.notify(
            TEST_ID,
            buildDone(
                context,
                channelId,
                context.getString(R.string.app_name),
                context.getString(R.string.reply_test_text),
            ),
        )
        if (tone != null) RingtonePlayer.notifyTone(context, tone)
        return NotifyTestResult.SENT
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, taskId: String, title: String, text: String) {
        ensureChannels(context)
        if (!SystemPrefsStore.notifyDoneEnabled(context)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val compat = NotificationManagerCompat.from(context)
        if (!compat.areNotificationsEnabled()) return
        val tone = doneTone(context)
        val notification = buildDone(
            context,
            if (tone != null) CHANNEL_DONE_CUSTOM else CHANNEL_DONE,
            title,
            text,
        )
        compat.notify(taskId.hashCode(), notification)
        if (tone != null) RingtonePlayer.notifyTone(context, tone)
    }

    @SuppressLint("MissingPermission")
    private fun postMessages(context: Context, taskId: String, title: String, lines: List<Line>) {
        ensureChannels(context)
        if (!enabled(context)) return
        val id = taskId.hashCode()
        val tone = doneTone(context)
        val notification = buildMessages(
            context,
            if (tone != null) CHANNEL_DONE_CUSTOM else CHANNEL_DONE,
            taskId,
            title,
            lines,
        )
        val compat = NotificationManagerCompat.from(context)
        // 只更新同一张卡时，不少手机不会再弹第二次，所以先收掉再发，让每条都重新弹出来
        if (lines.size > 1) compat.cancel(id)
        compat.notify(id, notification)
        if (tone != null) RingtonePlayer.notifyTone(context, tone)
    }

    private fun buildMessages(
        context: Context,
        channelId: String,
        taskId: String,
        title: String,
        lines: List<Line>,
    ): Notification {
        val me = Person.Builder().setName(context.getString(R.string.app_name)).build()
        val sender = Person.Builder().setName(title).build()
        val style = NotificationCompat.MessagingStyle(me)
        lines.forEach { style.addMessage(it.text, it.time, sender) }
        val last = lines.last()
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_island)
            .setContentTitle(title)
            .setContentText(last.text)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(last.time)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, taskId))
            .build()
    }

    private fun buildDone(context: Context, channelId: String, title: String, text: String): Notification =
        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_island)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(System.currentTimeMillis())
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()

    // 选了自己导入的铃声，并且文件还在，才返回文件；否则用系统默认
    private fun doneTone(context: Context): File? {
        val picked = RingtoneStore.selectedRingtone(context) ?: return null
        return RingtoneFiles.fileOf(context, picked.fileName).takeIf { it.exists() }
    }

    // 带会话任务编号时，点通知直接进那个对话；每个会话用自己的请求号，互相不覆盖
    private fun openAppIntent(context: Context, taskId: String = ""): PendingIntent {
        val chatId = if (taskId.startsWith(CHAT_TASK_PREFIX)) {
            taskId.removePrefix(CHAT_TASK_PREFIX).toLongOrNull()
        } else {
            null
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (chatId != null) putExtra(EXTRA_CHAT_ID, chatId)
        }
        return PendingIntent.getActivity(
            context,
            if (chatId != null) taskId.hashCode() else 0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
