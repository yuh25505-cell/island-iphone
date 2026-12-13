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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.island.phone.IslandApplication
import com.island.phone.MainActivity
import com.island.phone.R
import com.island.phone.data.files.ImageSourceLoader
import com.island.phone.data.files.RingtoneFiles
import com.island.phone.data.settings.RingtoneStore
import com.island.phone.data.settings.SystemPrefsStore
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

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

    // 安卓限制一个软件最多同时挂 50 条通知，超了新的会发不出来，所以消息通知快满时先收掉最早的
    private const val MAX_MESSAGE_CARDS = 40

    // 通知里头像的最大边长（像素）
    private const val AVATAR_PX = 256

    // 每条消息一个新编号，这样一条消息就是一张单独的通知
    private val nextId = AtomicInteger((System.currentTimeMillis() % 1_000_000_000L).toInt())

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

    // 聊天里对方发来的一条消息：一条消息就是一张单独的通知（像微信、QQ），
    // 上面带角色人设里设置的头像，点进去看这个对话
    @SuppressLint("MissingPermission")
    suspend fun notifyMessage(context: Context, taskId: String, title: String, text: String) {
        val line = text.replace(Regex("\\s+"), " ").trim().take(100)
        if (line.isEmpty()) return
        ensureChannels(context)
        if (!enabled(context)) return
        val avatar = avatarOf(context, taskId)
        val tone = doneTone(context)
        val notification = buildMessage(
            context,
            if (tone != null) CHANNEL_DONE_CUSTOM else CHANNEL_DONE,
            taskId,
            title,
            line,
            avatar,
        )
        trimOld(context)
        NotificationManagerCompat.from(context).notify(taskId, nextId.incrementAndGet(), notification)
        if (tone != null) RingtonePlayer.notifyTone(context, tone)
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

    // 把这个会话的通知全部收掉（一条消息一张，所以要一张张找出来）
    fun cancel(context: Context, taskId: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        runCatching { manager.activeNotifications }.getOrNull()
            ?.filter { it.tag == taskId }
            ?.forEach { manager.cancel(it.tag, it.id) }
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

    private fun trimOld(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val cards = runCatching { manager.activeNotifications }.getOrNull()
            ?.filter { it.tag?.startsWith(CHAT_TASK_PREFIX) == true }
            ?: return
        if (cards.size < MAX_MESSAGE_CARDS) return
        cards.sortedBy { it.postTime }
            .take(cards.size - MAX_MESSAGE_CARDS + 1)
            .forEach { manager.cancel(it.tag, it.id) }
    }

    // 角色的头像；没设置头像或图片读不出来就返回空，通知照常发
    private suspend fun avatarOf(context: Context, taskId: String): Bitmap? {
        val chatId = chatIdOf(taskId) ?: return null
        val app = context.applicationContext as? IslandApplication ?: return null
        return try {
            val source = app.chatMessageRepository.header(chatId)?.avatarPath.orEmpty()
            if (source.isBlank()) null else ImageSourceLoader.load(app, source)?.let { circle(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // 从中间裁成圆形，和软件里的头像一个样子
    private fun circle(source: Bitmap): Bitmap {
        val edge = minOf(source.width, source.height)
        val size = minOf(edge, AVATAR_PX)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val left = (source.width - edge) / 2
        val top = (source.height - edge) / 2
        canvas.drawBitmap(source, Rect(left, top, left + edge, top + edge), Rect(0, 0, size, size), paint)
        return output
    }

    private fun buildMessage(
        context: Context,
        channelId: String,
        taskId: String,
        title: String,
        text: String,
        avatar: Bitmap?,
    ): Notification =
        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_island)
            .setLargeIcon(avatar)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, taskId))
            .build()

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

    private fun chatIdOf(taskId: String): Long? =
        if (taskId.startsWith(CHAT_TASK_PREFIX)) {
            taskId.removePrefix(CHAT_TASK_PREFIX).toLongOrNull()
        } else {
            null
        }

    // 带会话任务编号时，点通知直接进那个对话；每个会话用自己的请求号，互相不覆盖
    private fun openAppIntent(context: Context, taskId: String = ""): PendingIntent {
        val chatId = chatIdOf(taskId)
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
