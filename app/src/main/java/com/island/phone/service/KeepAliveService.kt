package com.island.phone.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.island.phone.MainActivity
import com.island.phone.R
import com.island.phone.data.settings.SystemPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// 静音保活：一直循环播放一段 30 秒的完全静音音频，让系统一直当软件在「播放媒体」，挂后台不容易被杀。
// 不申请音频焦点，所以和别的软件同时响：刷视频、听语音、放视频、发语音都不受影响。
class KeepAliveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchdog: Job? = null
    private var track: AudioTrack? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ensureChannel()
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } catch (e: Exception) {
            // 系统这会儿不允许当前台服务，就不保活，等下次打开软件再试
            stopSelf()
            return START_NOT_STICKY
        }
        startSilence()
        // 每隔一个循环检查一次，被系统停掉了就接着放
        if (watchdog?.isActive != true) {
            watchdog = scope.launch {
                while (true) {
                    delay(LOOP_SECONDS * 1000L)
                    startSilence()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        watchdog?.cancel()
        scope.cancel()
        stopSilence()
        super.onDestroy()
    }

    @Synchronized
    private fun startSilence() {
        val current = track
        if (current != null && current.playState == AudioTrack.PLAYSTATE_PLAYING) return
        stopSilence()
        try {
            val frames = SAMPLE_RATE * LOOP_SECONDS
            val bytes = frames * 2
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val created = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            created.write(ByteArray(bytes), 0, bytes)
            created.setLoopPoints(0, frames, -1)
            created.play()
            track = created
        } catch (e: Exception) {
            track = null
        }
    }

    @Synchronized
    private fun stopSilence() {
        track?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        track = null
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.keepalive_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun buildNotification() =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_island)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.keepalive_text))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

    companion object {
        private const val CHANNEL_ID = "keep_alive"
        private const val NOTIFICATION_ID = 1003
        private const val SAMPLE_RATE = 8000
        private const val LOOP_SECONDS = 30

        // 按设置里的开关启动或停掉静音保活。打开软件时、改开关时都调用一次
        fun sync(context: Context) {
            val app = context.applicationContext
            CoroutineScope(Dispatchers.Default).launch {
                val on = runCatching { SystemPrefsStore(app).keepAlive.first() }.getOrDefault(true)
                val intent = Intent(app, KeepAliveService::class.java)
                try {
                    if (on) ContextCompat.startForegroundService(app, intent) else app.stopService(intent)
                } catch (e: Exception) {
                    // 系统不允许时跳过，下次再试
                }
            }
        }
    }
}
