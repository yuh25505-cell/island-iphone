package com.island.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.island.phone.core.theme.IslandTheme
import com.island.phone.core.theme.isDark
import com.island.phone.data.settings.SettingsStore
import com.island.phone.service.ReplyNotifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // 点消息通知进来时要打开的对话编号，0 表示没有
    private var openChatId by mutableStateOf(0L)

    // 从别的软件点「分享」选岛屿机进来的文字和标题，空表示没有
    private var shareText by mutableStateOf("")
    private var shareSubject by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = SettingsStore(applicationContext)
        val initialMode = runBlocking { store.themeMode.first() }

        // 只认新点进来的通知和分享；系统重建页面、从最近任务里打开时不再跳
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            takeChat(intent)
            takeShare(intent)
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val mode by store.themeMode.collectAsStateWithLifecycle(initialValue = initialMode)
            val dark = mode.isDark()

            DisposableEffect(dark) {
                val barStyle = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose { }
            }

            IslandTheme(mode) {
                IslandApp(
                    mode = mode,
                    onModeChange = { newMode ->
                        lifecycleScope.launch { store.setThemeMode(newMode) }
                    },
                    openChatId = openChatId,
                    onChatOpened = { openChatId = 0L },
                    shareText = shareText,
                    shareSubject = shareSubject,
                    onShareHandled = {
                        shareText = ""
                        shareSubject = ""
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeChat(intent)
        takeShare(intent)
    }

    private fun takeChat(intent: Intent) {
        val id = intent.getLongExtra(ReplyNotifier.EXTRA_CHAT_ID, 0L)
        if (id <= 0L) return
        openChatId = id
        intent.removeExtra(ReplyNotifier.EXTRA_CHAT_ID)
        // 点了其中一条进来，这个对话剩下的通知一起收掉
        ReplyNotifier.cancel(this, "chat:$id")
    }

    // 音乐软件点「分享」过来的文字：记下来，由界面弹「发给谁」；取走之后把这个动作清掉，免得重复处理
    private fun takeShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (text.isBlank()) return
        val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TITLE)?.toString()
            ?: ""
        shareText = text
        shareSubject = subject
        intent.action = null
    }
}
