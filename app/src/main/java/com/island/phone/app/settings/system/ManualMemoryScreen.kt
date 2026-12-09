package com.island.phone.app.settings.system

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.memory.summarize.SummarizeResult
import com.island.phone.ai.memory.write.WriteOutcome
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.app.settings.SettingsRow
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// 开发者里的「手动提交一段原文」：选一个角色，粘贴一段文字，点提交，
// 走总结、校验、去重、写入这一整条线，最后显示这次的处理回执。不推进任何聊天水位
@Composable
fun ManualMemoryScreen(onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as IslandApplication
    val scope = rememberCoroutineScope()

    var roles by remember { mutableStateOf<List<CharacterEntity>>(emptyList()) }
    var chosenId by remember { mutableStateOf(0L) }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pickOn by remember { mutableStateOf(false) }
    var textOn by remember { mutableStateOf(false) }
    var resultOn by remember { mutableStateOf(false) }
    var resultTitle by remember { mutableStateOf("") }
    var resultText by remember { mutableStateOf("") }
    var toastOn by remember { mutableStateOf(false) }
    var toastText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val list = app.database.characterDao().allRoles()
        roles = list
        if (chosenId == 0L) list.firstOrNull()?.let { chosenId = it.id }
    }

    val chosenName = roles.firstOrNull { it.id == chosenId }?.name ?: "未选择"
    val textLabel = if (text.isBlank()) "未填写" else text.length.toString() + " 字"

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "手动提交原文", largeTitle = false, backText = "开发者", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SettingsRow(title = "角色", value = chosenName, divider = true) {
                    if (roles.isEmpty()) {
                        toastText = "还没有角色"
                        toastOn = true
                    } else {
                        pickOn = true
                    }
                }
                SettingsRow(title = "原文", value = textLabel, divider = false) { textOn = true }
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(
                    title = if (busy) "处理中" else "提交",
                    enabled = !busy && chosenId != 0L && text.isNotBlank(),
                    divider = false,
                ) {
                    busy = true
                    val ownerId = chosenId
                    val body = text
                    scope.launch {
                        val (title, message) = submit(app, ownerId, body)
                        resultTitle = title
                        resultText = message
                        resultOn = true
                        busy = false
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = pickOn,
            title = "选择角色",
            items = roles.map { role ->
                ChoiceItem(title = role.name, selected = role.id == chosenId) {
                    chosenId = role.id
                    pickOn = false
                }
            },
            cancelText = "取消",
            onDismiss = { pickOn = false },
        )

        IosLongTextDialog(
            visible = textOn,
            title = "原文",
            text = text,
            maxLength = Int.MAX_VALUE,
            saveText = "完成",
            cancelText = "取消",
            resetText = null,
            onSave = {
                text = it
                textOn = false
            },
            onReset = {},
            onDismiss = { textOn = false },
        )

        IosAlertDialog(
            visible = resultOn,
            title = resultTitle,
            message = resultText,
            okText = "好",
            onDismiss = { resultOn = false },
        )

        IosToast(visible = toastOn, text = toastText, onDismiss = { toastOn = false })
    }
}

// 一整条线走完，返回（标题，说明）。任何一步没成功都如实写出来，不假装成功
private suspend fun submit(app: IslandApplication, ownerId: Long, body: String): Pair<String, String> {
    val now = System.currentTimeMillis()
    val input = MemoryInput(
        sourceApp = "chat",
        scene = "chat",
        taskKey = "chat_summary",
        ownerScope = MemoryOwnerScope.CHARACTER,
        ownerId = ownerId,
        sourceKey = "manual:" + ownerId,
        fromRecordId = 0L,
        toRecordId = 0L,
        startTime = now,
        endTime = now,
        manualText = body,
    )
    return try {
        when (val result = app.memorySummarizer.summarize(input)) {
            is SummarizeResult.Candidates -> when (val written = app.memoryWriter.write(result.taskId)) {
                is WriteOutcome.Written -> "已写入" to written.receipt.describe()
                is WriteOutcome.Failed -> "没写成" to written.message
                is WriteOutcome.NotApplicable -> "没写成" to written.message
            }
            is SummarizeResult.NothingToRemember -> "没有要记的" to "这段文字里没有值得记住的内容"
            is SummarizeResult.Rejected -> "没有收下" to result.detail
            is SummarizeResult.Failed -> "没成功" to result.message
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "出错了" to (e.message ?: e.javaClass.simpleName)
    }
}
