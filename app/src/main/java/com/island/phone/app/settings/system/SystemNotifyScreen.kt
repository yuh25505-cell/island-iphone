package com.island.phone.app.settings.system

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.app.settings.SettingsRow
import com.island.phone.app.settings.SettingsSwitchRow
import com.island.phone.data.settings.RingtoneStore
import com.island.phone.data.settings.SystemPrefsStore
import com.island.phone.service.BatteryGuard
import com.island.phone.service.KeepAliveService
import com.island.phone.service.NotifyTestResult
import com.island.phone.service.ReplyNotifier
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.launch

@Composable
fun SystemNotifyScreen(onBack: () -> Unit, onOpenRingtone: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SystemPrefsStore(context.applicationContext) }
    val ringStore = remember { RingtoneStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val on by store.notifyDone.collectAsState(initial = true)
    val keepAlive by store.keepAlive.collectAsState(initial = true)
    val ringtones by ringStore.ringtones.collectAsState(initial = emptyList())
    val selectedId by ringStore.selectedId.collectAsState(initial = "")
    val tick = rememberResumeTick()
    val allowed = remember(tick) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    val unrestricted = remember(tick) { BatteryGuard.isUnrestricted(context) }
    val ringName = ringtones.firstOrNull { it.id == selectedId }?.name ?: "系统默认"
    val ringShown = if (ringName.length > 10) ringName.take(10) + "…" else ringName

    var toastOn by remember { mutableStateOf(false) }
    var alertOn by remember { mutableStateOf(false) }
    var alertTitle by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "系统通知", largeTitle = false, backText = "设置", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SettingsSwitchRow(title = "回复完成通知", checked = on) { v ->
                    scope.launch { store.setNotifyDone(v) }
                }
                SettingsRow(
                    title = "系统通知权限",
                    value = if (allowed) "已开启" else "已关闭",
                    onClick = {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                    },
                )
                SettingsRow(
                    title = "横幅弹出",
                    value = "去设置",
                    divider = false,
                    onClick = { ReplyNotifier.openBannerSettings(context.applicationContext) },
                )
            }
            SettingsGap()
            SettingsGroup {
                SettingsSwitchRow(title = "静音保活", checked = keepAlive) { v ->
                    scope.launch {
                        store.setKeepAlive(v)
                        KeepAliveService.sync(context)
                    }
                }
                SettingsRow(
                    title = "允许后台一直运行",
                    value = if (unrestricted) "已开启" else "去设置",
                    divider = false,
                    onClick = { BatteryGuard.request(context) },
                )
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(title = "消息铃声", value = ringShown, divider = false, onClick = onOpenRingtone)
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(title = "发送测试消息") {
                    when (ReplyNotifier.sendTest(context.applicationContext)) {
                        NotifyTestResult.SENT -> toastOn = true
                        NotifyTestResult.NO_PERMISSION -> {
                            alertTitle = "还没有通知权限，收不到消息"
                            alertOn = true
                        }
                        NotifyTestResult.CHANNEL_OFF -> {
                            alertTitle = "这类通知被关掉了，收不到消息"
                            alertOn = true
                        }
                    }
                }
            }
        }

        IosAlertDialog(
            visible = alertOn,
            title = alertTitle,
            message = "",
            okText = "好",
            onDismiss = { alertOn = false },
        )

        IosToast(visible = toastOn, text = "已发送，请查看通知栏", onDismiss = { toastOn = false })
    }
}
