package com.island.phone.app.yunian.memory

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.yunian.YUNIAN_EDGE
import com.island.phone.app.yunian.YunianPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.settings.MemoryDepthNumbers
import com.island.phone.data.settings.MemorySettingsStore
import com.island.phone.data.settings.MemorySummaryPrefsStore
import com.island.phone.data.settings.YunianPrefsStore
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.IosToast

// 屿年的记忆设置页（P8-7）：大标题「记忆设置」、角色一行，下面分组：自动总结（两个数字）、记忆深度（五个数字）、
// 向量记忆（跳到向量页）、总结补充（三种总结各一段文字）、世界书、接口、预设（后三个只是跳转）。
// 所有数字都由自己填，没填显示「未设置」，不给默认值；每个角色各存各的
@Composable
fun MemorySettingsScreen(
    onBack: () -> Unit,
    onOpenVector: () -> Unit,
    onOpenMount: () -> Unit,
    onOpenApi: () -> Unit,
    onOpenPreset: () -> Unit,
) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember {
        MemorySettingsState(
            db = app.database,
            yunian = YunianPrefsStore(context.applicationContext),
            summaryPrefs = MemorySummaryPrefsStore(context.applicationContext),
            store = MemorySettingsStore(context.applicationContext),
            scope = scope,
        )
    }
    val listState = rememberLazyListState()
    // 0 没开，1 选角色，2 自动总结数字，3 记忆深度数字，4、5、6 编辑三种总结的补充
    var dialog by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { state.start() }

    val depth = state.depth

    Box(Modifier.fillMaxSize()) {
        YunianPage(title = "记忆设置", listState = listState, onBack = onBack) {
            item(key = "title") {
                BasicText(
                    text = "记忆设置",
                    modifier = Modifier.padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 2.dp, bottom = 16.dp),
                    style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
                )
            }
            if (state.loaded) {
                if (state.roles.isNotEmpty()) {
                    item(key = "role") {
                        SumCard { SumValueRow("角色", state.roleName, { dialog = 1 }) }
                    }
                    item(key = "trigger") {
                        Column {
                            SumSectionTitle("自动总结")
                            SumCard {
                                SumValueRow("多少条总结一次", numText(state.triggerCount, "条"), { dialog = 2 })
                                SumLine()
                                SumValueRow("多久没消息就总结", numText(state.triggerIdle, "分钟"), { dialog = 2 })
                            }
                        }
                    }
                    item(key = "depth") {
                        Column {
                            SumSectionTitle("记忆深度")
                            SumCard {
                                SumValueRow("每次最多注入", numText(depth.topK, "条"), { dialog = 3 })
                                SumLine()
                                SumValueRow("向量一批读", numText(depth.vectorBatch, "条"), { dialog = 3 })
                                SumLine()
                                SumValueRow("关键词最多看", numText(depth.keywordCandidates, "条"), { dialog = 3 })
                                SumLine()
                                SumValueRow("沿关联多带", numText(depth.expandLimit, "条"), { dialog = 3 })
                                SumLine()
                                SumValueRow("看前几条是否太像", numText(depth.diversityHead, "条"), { dialog = 3 })
                            }
                        }
                    }
                    item(key = "supplement") {
                        Column {
                            SumSectionTitle("总结补充")
                            SumCard {
                                MemorySettingsState.TASKS.forEachIndexed { index, task ->
                                    if (index > 0) SumLine()
                                    SumValueRow(
                                        task.second,
                                        if (state.supplements[task.first].isNullOrBlank()) "未设置" else "已填写",
                                        { dialog = 4 + index },
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "jumps") {
                    Column {
                        Spacer(Modifier.height(24.dp))
                        SumCard {
                            SumValueRow("向量记忆", "", onOpenVector)
                            SumLine()
                            SumValueRow("世界书", "", onOpenMount)
                            SumLine()
                            SumValueRow("接口", "", onOpenApi)
                            SumLine()
                            SumValueRow("预设", "", onOpenPreset)
                        }
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = dialog == 1,
            title = "角色",
            items = state.roles.map { role ->
                ChoiceItem(role.name, selected = role.id == state.selectedId) {
                    dialog = 0
                    state.selectRole(role.id)
                }
            },
            cancelText = "取消",
            onDismiss = { dialog = 0 },
        )
        IosFormDialog(
            visible = dialog == 2,
            title = "自动总结（条、分钟）",
            fields = listOf(
                FormField("多少条总结一次", maxLength = 5, number = true),
                FormField("多久没消息就总结", maxLength = 6, number = true),
            ),
            values = listOf(
                state.triggerCount?.toString().orEmpty(),
                state.triggerIdle?.toString().orEmpty(),
            ),
            saveText = "保存",
            cancelText = "取消",
            onSave = { values ->
                dialog = 0
                state.saveTrigger(
                    values.getOrNull(0)?.trim()?.toIntOrNull(),
                    values.getOrNull(1)?.trim()?.toIntOrNull(),
                )
            },
            onDismiss = { dialog = 0 },
        )
        IosFormDialog(
            visible = dialog == 3,
            title = "记忆深度（条）",
            fields = listOf(
                FormField("每次最多注入", maxLength = 4, number = true),
                FormField("向量一批读", maxLength = 5, number = true),
                FormField("关键词最多看", maxLength = 5, number = true),
                FormField("沿关联多带", maxLength = 3, number = true),
                FormField("看前几条是否太像", maxLength = 3, number = true),
            ),
            values = listOf(
                depth.topK?.toString().orEmpty(),
                depth.vectorBatch?.toString().orEmpty(),
                depth.keywordCandidates?.toString().orEmpty(),
                depth.expandLimit?.toString().orEmpty(),
                depth.diversityHead?.toString().orEmpty(),
            ),
            saveText = "保存",
            cancelText = "取消",
            onSave = { values ->
                dialog = 0
                state.saveDepth(
                    MemoryDepthNumbers(
                        topK = values.getOrNull(0)?.trim()?.toIntOrNull(),
                        vectorBatch = values.getOrNull(1)?.trim()?.toIntOrNull(),
                        keywordCandidates = values.getOrNull(2)?.trim()?.toIntOrNull(),
                        expandLimit = values.getOrNull(3)?.trim()?.toIntOrNull(),
                        diversityHead = values.getOrNull(4)?.trim()?.toIntOrNull(),
                    ),
                )
            },
            onDismiss = { dialog = 0 },
        )
        val task = MemorySettingsState.TASKS.getOrNull(dialog - 4)
        IosLongTextDialog(
            visible = dialog >= 4 && task != null,
            title = task?.second.orEmpty(),
            text = task?.let { state.supplements[it.first] }.orEmpty(),
            maxLength = Int.MAX_VALUE,
            saveText = "保存",
            cancelText = "取消",
            resetText = "清除",
            onSave = { text ->
                dialog = 0
                task?.let { state.saveSupplement(it.first, text) }
            },
            onReset = {
                dialog = 0
                task?.let { state.saveSupplement(it.first, "") }
            },
            onDismiss = { dialog = 0 },
        )
        IosToast(
            visible = state.message != null,
            text = state.message.orEmpty(),
            onDismiss = { state.message = null },
        )
    }
}

private fun numText(value: Int?, unit: String): String = value?.let { "$it $unit" } ?: "未设置"
