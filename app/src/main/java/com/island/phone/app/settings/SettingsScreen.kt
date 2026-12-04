package com.island.phone.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.settings.api.rememberApiKindConfigs
import com.island.phone.app.settings.api.shortText
import com.island.phone.core.theme.IslandTheme
import com.island.phone.core.theme.ThemeMode
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiKindConfig
import com.island.phone.data.settings.ApiStore
import com.island.phone.data.settings.SettingsStore
import com.island.phone.data.settings.SystemPrefsStore
import com.island.phone.system.restartApp
import com.island.phone.system.storage.StorageTools
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private fun kindValue(c: ApiKindConfig?): String =
    if (c == null || (c.baseUrl.isBlank() && c.apiKey.isBlank())) {
        "未设置"
    } else {
        shortText(c.model.ifBlank { "已设置" }, 12)
    }

// 日夜模式已经搬到外观 App，这里的 mode 和 onModeChange 先留着不用，避免改动调用处
@Suppress("UNUSED_PARAMETER")
@Composable
fun SettingsScreen(
    mode: ThemeMode,
    onModeChange: (ThemeMode) -> Unit,
    onOpenAccount: () -> Unit,
    onOpenPresets: () -> Unit,
    onOpenKind: (String) -> Unit,
    onOpenNotify: () -> Unit,
    onOpenBackground: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenDeveloper: () -> Unit,
) {
    val colors = IslandTheme.colors
    val context = LocalContext.current.applicationContext
    val store = remember { SettingsStore(context) }
    val apiStore = remember { ApiStore(context) }
    val prefsStore = remember { SystemPrefsStore(context) }
    val scope = rememberCoroutineScope()
    val name by store.userName.collectAsState(initial = remember { runBlocking { store.userName.first() } })
    val avatar by store.userAvatar.collectAsState(initial = remember { runBlocking { store.userAvatar.first() } })
    val autoRetry by prefsStore.autoRetry.collectAsState(initial = true)
    val configs by rememberApiKindConfigs(apiStore)
    var warnSheet by remember { mutableStateOf(false) }
    var confirmSheet by remember { mutableStateOf(false) }
    var doneAlert by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val shownName = settingsDisplayName(name)
    val kinds = ApiKind.values()

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "设置", largeTitle = true) {
            SettingsGroup {
                AccountCardRow(avatar = avatar, name = shownName, onClick = onOpenAccount)
            }
            SettingsGap()
            SettingsGroup {
                kinds.forEachIndexed { index, kind ->
                    SettingsRow(
                        title = kind.label,
                        value = kindValue(configs[kind]),
                        glyph = kind.settingsGlyph(),
                        tint = kind.settingsTint(),
                        divider = index < kinds.lastIndex,
                        onClick = { onOpenKind(kind.key) },
                    )
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsSwitchRow(title = "自动重试", checked = autoRetry, divider = false) { v ->
                    scope.launch { prefsStore.setAutoRetry(v) }
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(
                    title = "系统通知",
                    glyph = SettingsGlyph.BELL,
                    tint = colors.red,
                    onClick = onOpenNotify,
                )
                SettingsRow(
                    title = "角色后台活动",
                    glyph = SettingsGlyph.ACTIVITY,
                    tint = colors.green,
                    divider = false,
                    onClick = onOpenBackground,
                )
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(
                    title = "备份与迁移",
                    glyph = SettingsGlyph.BACKUP,
                    tint = colors.accent,
                    onClick = onOpenBackup,
                )
                SettingsRow(
                    title = "数据与存储",
                    glyph = SettingsGlyph.STORAGE,
                    tint = colors.gray,
                    divider = false,
                    onClick = onOpenStorage,
                )
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(
                    title = "开发者",
                    glyph = SettingsGlyph.GEAR,
                    tint = colors.gray,
                    divider = false,
                    onClick = onOpenDeveloper,
                )
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(
                    title = "清空数据",
                    color = colors.red,
                    enabled = !working,
                    glyph = SettingsGlyph.TRASH,
                    tint = colors.red,
                    onClick = { warnSheet = true },
                )
            }
        }

        IosActionSheet(
            visible = warnSheet,
            actions = listOf(
                SheetAction(title = "先去备份") {
                    warnSheet = false
                    onOpenBackup()
                },
                SheetAction(title = "继续清空", destructive = true) {
                    warnSheet = false
                    confirmSheet = true
                },
            ),
            cancelText = "取消",
            onDismiss = { warnSheet = false },
        )

        IosActionSheet(
            visible = confirmSheet,
            actions = listOf(
                SheetAction(title = "确认清空，无法恢复", destructive = true) {
                    confirmSheet = false
                    val app = context as IslandApplication
                    scope.launch {
                        working = true
                        StorageTools.clearAll(context, app.database)
                        working = false
                        doneAlert = true
                    }
                },
            ),
            cancelText = "取消",
            onDismiss = { confirmSheet = false },
        )

        IosAlertDialog(
            visible = doneAlert,
            title = "已清空",
            message = "",
            okText = "好",
            onDismiss = {
                doneAlert = false
                restartApp(context)
            },
        )
    }
}

@Composable
private fun AccountCardRow(avatar: String, name: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .height(88.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarCircle(source = avatar, name = name, size = 60.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = name,
                maxLines = 1,
                style = TextStyle(color = colors.label, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = "岛屿账户、个人主页等",
                maxLines = 1,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp),
            )
        }
        SettingsChevron()
    }
}
