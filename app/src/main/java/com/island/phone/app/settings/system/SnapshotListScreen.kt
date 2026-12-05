package com.island.phone.app.settings.system

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.app.settings.SettingsRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.settings.RequestLogStore
import com.island.phone.ui.dialog.IosConfirmDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun snapshotSceneLabel(scene: String): String = when (scene) {
    PresetScene.CHAT -> "聊天"
    PresetScene.MEET -> "相遇"
    PresetScene.DREAM -> "栖迟"
    PresetScene.MEMORY_SUMMARY -> "记忆总结"
    else -> scene
}

private class SnapshotRow(
    val requestId: String,
    val createdAt: Long,
    val scene: String,
    val character: String,
)

@Composable
fun SnapshotListScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current.applicationContext
    val app = context as IslandApplication
    val log = remember { RequestLogStore(context) }
    val scope = rememberCoroutineScope()
    val tick = rememberResumeTick()
    var cleared by remember { mutableStateOf(0) }
    var clearOn by remember { mutableStateOf(false) }
    val format = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.US) }

    val rows by produceState(initialValue = emptyList<SnapshotRow>(), tick, cleared) {
        value = withContext(Dispatchers.IO) {
            val entries = log.entries.first().associateBy { it.requestId }
            app.database.presetDao().recentSnapshots(PresetLimits.SNAPSHOT_KEEP).map {
                SnapshotRow(it.requestId, it.createdAt, it.scene, entries[it.requestId]?.characterName.orEmpty())
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "本次实际发送内容", largeTitle = false, backText = "开发者", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            if (rows.isEmpty()) {
                SettingsGroup {
                    SettingsActionRow(title = "暂无记录", enabled = false, divider = false) {}
                }
            } else {
                SettingsGroup {
                    rows.forEachIndexed { index, row ->
                        val label = listOf(snapshotSceneLabel(row.scene), row.character)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        SettingsRow(
                            title = format.format(Date(row.createdAt)),
                            value = label,
                            divider = index < rows.lastIndex,
                            onClick = { onOpen(row.requestId) },
                        )
                    }
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(title = "清空记录", color = colors.red, enabled = rows.isNotEmpty(), divider = false) {
                    clearOn = true
                }
            }
        }

        IosConfirmDialog(
            visible = clearOn,
            title = "清空记录",
            message = "",
            cancelText = "取消",
            confirmText = "清空",
            destructive = true,
            onConfirm = {
                clearOn = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        app.database.presetDao().clearSnapshots()
                        log.clear()
                    }
                    cleared += 1
                }
            },
            onDismiss = { clearOn = false },
        )
    }
}
