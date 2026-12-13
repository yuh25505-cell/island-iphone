package com.island.phone.app.settings.system

import android.content.Context
import android.content.Intent
import android.os.PowerManager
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
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.app.settings.SettingsRow
import com.island.phone.app.settings.SettingsSwitchRow
import com.island.phone.data.settings.BgFreq
import com.island.phone.data.settings.SystemPrefsStore
import com.island.phone.service.KeepAliveService
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch

@Composable
fun BackgroundActivityScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SystemPrefsStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val enabled by store.bgActive.collectAsState(initial = false)
    val freq by store.bgFreq.collectAsState(initial = BgFreq.MID)
    val keepAlive by store.keepAlive.collectAsState(initial = true)
    var freqSheet by remember { mutableStateOf(false) }
    val tick = rememberResumeTick()
    val ignoring = remember(tick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "角色后台活动", largeTitle = false, backText = "设置", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SettingsSwitchRow(title = "角色后台活动", checked = enabled, divider = enabled) { v ->
                    scope.launch { store.setBgActive(v) }
                }
                if (enabled) {
                    SettingsRow(
                        title = "活动频率",
                        value = freq.label,
                        divider = false,
                        onClick = { freqSheet = true },
                    )
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsSwitchRow(title = "静音保活", checked = keepAlive, divider = false) { v ->
                    scope.launch {
                        store.setKeepAlive(v)
                        KeepAliveService.sync(context)
                    }
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(
                    title = "电池优化",
                    value = if (ignoring) "已允许后台运行" else "未允许",
                    divider = false,
                    onClick = {
                        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { context.startActivity(intent) }
                    },
                )
            }
        }

        IosActionSheet(
            visible = freqSheet,
            actions = BgFreq.values().map { f ->
                SheetAction(title = f.label, selected = f == freq) {
                    freqSheet = false
                    scope.launch { store.setBgFreq(f) }
                }
            },
            cancelText = "取消",
            onDismiss = { freqSheet = false },
        )
    }
}
