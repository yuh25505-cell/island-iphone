package com.island.phone.app.settings.system

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.island.phone.ai.prompt.reconcile.PromptReconciler
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.app.settings.SettingsRow
import com.island.phone.app.settings.SettingsSwitchRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.settings.PromptStore
import com.island.phone.data.settings.SystemPrefsStore
import com.island.phone.net.RawReplySaver
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DeveloperScreen(onBack: () -> Unit, onOpenSnapshots: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current.applicationContext
    val store = remember { SystemPrefsStore(context) }
    val scope = rememberCoroutineScope()
    val on by store.saveRawReplies.collectAsState(initial = false)
    val snapOn by store.savePromptSnapshots.collectAsState(initial = false)
    val tick = rememberResumeTick()
    var cleared by remember { mutableStateOf(0) }
    val count = remember(tick, cleared, on) { RawReplySaver.count(context) }
    var clearOn by remember { mutableStateOf(false) }
    var toastOn by remember { mutableStateOf(false) }
    var toastText by remember { mutableStateOf("") }
    var reconciling by remember { mutableStateOf(false) }
    var reportOn by remember { mutableStateOf(false) }
    var reportText by remember { mutableStateOf("") }

    val export = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = RawReplySaver.exportZip(context, uri)
                toastText = if (ok) "已导出" else "导出失败"
                toastOn = true
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "开发者", largeTitle = false, backText = "设置", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SettingsSwitchRow(title = "保存模型原始回复", checked = on, divider = false) { v ->
                    scope.launch { store.setSaveRawReplies(v) }
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(title = "导出保存的回复", enabled = count > 0, divider = true) {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                    export.launch("island-replies-$stamp.zip")
                }
                SettingsActionRow(title = "清空保存的回复", color = colors.red, enabled = count > 0) {
                    clearOn = true
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsSwitchRow(title = "保存发送内容", checked = snapOn, divider = true) { v ->
                    scope.launch { store.setSavePromptSnapshots(v) }
                }
                SettingsRow(title = "本次实际发送内容", divider = false, onClick = onOpenSnapshots)
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(title = "对账", enabled = !reconciling, divider = false) {
                    reconciling = true
                    scope.launch {
                        val text = withContext(Dispatchers.Default) {
                            runCatching {
                                val presets = PromptStore(context).presets.first()
                                PromptReconciler.run(presets).message()
                            }.getOrElse { "对账没有做成" }
                        }
                        reportText = text
                        reportOn = true
                        reconciling = false
                    }
                }
            }
        }

        IosConfirmDialog(
            visible = clearOn,
            title = "清空保存的回复",
            message = "",
            cancelText = "取消",
            confirmText = "清空",
            destructive = true,
            onConfirm = {
                clearOn = false
                scope.launch {
                    RawReplySaver.clear(context)
                    cleared += 1
                }
            },
            onDismiss = { clearOn = false },
        )

        IosAlertDialog(
            visible = reportOn,
            title = "对账结果",
            message = reportText,
            okText = "好",
            onDismiss = { reportOn = false },
            align = TextAlign.Start,
        )

        IosToast(visible = toastOn, text = toastText, onDismiss = { toastOn = false })
    }
}
