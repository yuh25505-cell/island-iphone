package com.island.phone.app.settings.system

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.system.storage.StorageSizes
import com.island.phone.system.storage.StorageTools
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StorageScreen(onBack: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var sizes by remember { mutableStateOf<StorageSizes?>(null) }
    var backupSheet by remember { mutableStateOf(false) }
    var toastOn by remember { mutableStateOf(false) }
    var toastText by remember { mutableStateOf("已清理") }

    LaunchedEffect(refresh) {
        sizes = withContext(Dispatchers.IO) { StorageTools.measure(context) }
    }

    fun show(bytes: Long?): String = if (bytes == null) "…" else StorageTools.formatSize(bytes)

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "数据与存储", largeTitle = false, backText = "设置", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                ValueRow("聊天数据", show(sizes?.data), true)
                ValueRow("图片与文件", show(sizes?.media), true)
                ValueRow("自动备份", show(sizes?.backups), true)
                ValueRow("缓存", show(sizes?.cache), false)
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(title = "清理缓存", divider = true) {
                    scope.launch {
                        withContext(Dispatchers.IO) { StorageTools.clearCache(context) }
                        refresh += 1
                        toastText = "已清理"
                        toastOn = true
                    }
                }
                SettingsActionRow(title = "清理自动备份", color = colors.red) { backupSheet = true }
            }
        }

        IosActionSheet(
            visible = backupSheet,
            actions = listOf(
                SheetAction(title = "清理自动备份", destructive = true) {
                    backupSheet = false
                    scope.launch {
                        withContext(Dispatchers.IO) { StorageTools.clearAutoBackups(context) }
                        refresh += 1
                        toastText = "已清理"
                        toastOn = true
                    }
                },
            ),
            cancelText = "取消",
            onDismiss = { backupSheet = false },
        )

        IosToast(visible = toastOn, text = toastText, onDismiss = { toastOn = false })
    }
}

@Composable
private fun ValueRow(title: String, value: String, divider: Boolean) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = title,
                modifier = Modifier.weight(1f),
                style = TextStyle(color = colors.label, fontSize = 17.sp),
            )
            BasicText(
                text = value,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp),
            )
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}
