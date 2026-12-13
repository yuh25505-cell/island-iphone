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
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.island.phone.IslandApplication
import com.island.phone.MainActivity
import com.island.phone.R
import com.island.phone.data.files.ImageSourceLoader
import com.island.phone.data.files.RingtoneFiles
import com.island.phone.data.settings.RingtoneStore
import com.island.phone.data.settings.SystemPrefsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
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

    // 每条消息通知自己单独一组。手机发现同一个软件挂着 4 条以上没分组的通知，会自动把它们折成一堆，
    // 折起来以后后来的通知就不再弹出来了，所以每条都给一个不重复的组名，系统就不会替我们折叠
    private const val MESSAGE_GROUP_PREFIX = "island.msg."

    // 通知头像画布的边长（像素）
    private const val AVATAR_PX = 256

    // 圆角正方形画布的比例、圆角占边长的比例。
    // 有些手机会把左边这个位置再切成圆的，四周留一圈透明，圆角正方形就不会被切掉
    private const val AVATAR_SCALE = 0.82f
    private const val AVATAR_CORNER = 0.24f

    // 通知等头像最多等这么久（毫秒）。头像是网络图片、一时下不下来时，
    // 先用文字头像把通知弹出去，不让消息卡在下载上；图片在后台继续下，下一条就有了
    private const val AVATAR_WAIT_MS = 1500L

    private val avatarScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
    // 左边是角色人设里设置的头像（圆角正方形），右边只有时间，点进去看这个对话
    @SuppressLint("MissingPermission")
    suspend fun notifyMessage(context: Context, taskId: String, title: String, text: String) {
        val line = text.replace(Regex("\\s+"), " ").trim().take(100)
        if (line.isEmpty()) return
        ensureChannels(context)
        if (!enabled(context)) return
        val avatar = squareAvatar(avatarOf(context, taskId), title)
        val tone = doneTone(context)
        val id = nextId.incrementAndGet()
        val notification = buildMessage(
            context,
            if (tone != null) CHANNEL_DONE_CUSTOM else CHANNEL_DONE,
            taskId,
            id,
            title,
            line,
            avatar,
        )
        trimOld(context)
        NotificationManagerCompat.from(context).notify(taskId, id, notification)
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

    // 角色的头像；没设置头像、图片读不出来、或者一时下不下来就返回空。
    // 读图在独立的后台任务里做，这里只等 AVATAR_WAIT_MS，等不到不耗著通知
    private suspend fun avatarOf(context: Context, taskId: String): Bitmap? {
        val chatId = chatIdOf(taskId) ?: return null
        val app = context.applicationContext as? IslandApplication ?: return null
        val loading = avatarScope.async {
            try {
                val source = app.chatMessageRepository.header(chatId)?.avatarPath.orEmpty()
                if (source.isBlank()) null else ImageSourceLoader.load(app, source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        return withTimeoutOrNull(AVATAR_WAIT_MS) { loading.await() }
    }

    // 从中间裁成圆角正方形；没有头像时画一个灰底、名字第一个字的圆角正方形
    private fun squareAvatar(source: Bitmap?, name: String): Bitmap {
        val output = Bitmap.createBitmap(AVATAR_PX, AVATAR_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val side = AVATAR_PX * AVATAR_SCALE
        val start = (AVATAR_PX - side) / 2f
        val box = RectF(start, start, start + side, start + side)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (source == null) paint.color = Color.rgb(142, 142, 147)
        canvas.drawRoundRect(box, side * AVATAR_CORNER, side * AVATAR_CORNER, paint)
        if (source != null) {
            val edge = minOf(source.width, source.height)
            val left = (source.width - edge) / 2
            val top = (source.height - edge) / 2
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(source, Rect(left, top, left + edge, top + edge), box, paint)
        } else {
            paint.color = Color.WHITE
            paint.textSize = side * 0.45f
            paint.textAlign = Paint.Align.CENTER
            val baseline = AVATAR_PX / 2f - (paint.ascent() + paint.descent()) / 2f
            canvas.drawText(name.take(1), AVATAR_PX / 2f, baseline, paint)
        }
        return output
    }

    // 用系统的「聊天消息」样式，头像才会放在左边软件图标的位置。不设右边的大图，右边就只有时间。
    // 每条通知一个不重复的组名且不发组摘要：系统不会把它们自动折成一堆，每一条都会单独弹出来
    private fun buildMessage(
        context: Context,
        channelId: String,
        taskId: String,
        id: Int,
        title: String,
        text: String,
        avatar: Bitmap,
    ): Notification {
        val now = System.currentTimeMillis()
        val me = Person.Builder().setName(context.getString(R.string.app_name)).build()
        val sender = Person.Builder()
            .setName(title)
            .setKey(taskId)
            .setIcon(IconCompat.createWithBitmap(avatar))
            .build()
        val style = NotificationCompat.MessagingStyle(me).addMessage(text, now, sender)
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_island)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setGroup(MESSAGE_GROUP_PREFIX + id)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            .setOnlyAlertOnce(false)
            .setWhen(now)
            .setShowWhen(true)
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
