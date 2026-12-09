package com.island.phone.app.yunian.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.yunian.YUNIAN_EDGE
import com.island.phone.app.yunian.YunianPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.memory.MemorySummaryEntity
import com.island.phone.data.settings.YunianPrefsStore
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog

// 屿年的总结页（P8-4）：大标题「总结」、角色一行、这个角色的阶段总结列表。
// 每行：标题、覆盖的时间段，右边是「人工确认」标记；点一行进总结详情。只显示这个角色的总结
@Composable
fun MemorySummaryScreen(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember {
        MemorySummaryListState(app.database, YunianPrefsStore(context.applicationContext), scope)
    }
    val listState = rememberLazyListState()
    var roleDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { state.start() }

    Box(Modifier.fillMaxSize()) {
        YunianPage(title = "总结", listState = listState, onBack = onBack) {
            item(key = "title") {
                BasicText(
                    text = "总结",
                    modifier = Modifier.padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 2.dp, bottom = 16.dp),
                    style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
                )
            }
            if (state.loaded) {
                if (state.roles.isNotEmpty()) {
                    item(key = "role") {
                        Column {
                            SumCard { SumValueRow("角色", state.roleName, { roleDialog = true }) }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
                if (state.summaries.isEmpty()) {
                    item(key = "empty") { SumEmptyIcon() }
                } else {
                    items(state.summaries, key = { it.id }) { summary ->
                        SummaryRow(summary) { onOpen(summary.id) }
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = roleDialog,
            title = "角色",
            items = state.roles.map { role ->
                ChoiceItem(role.name, selected = role.id == state.selectedId) {
                    roleDialog = false
                    state.selectRole(role.id)
                }
            },
            cancelText = "取消",
            onDismiss = { roleDialog = false },
        )
    }
}

@Composable
private fun SummaryRow(summary: MemorySummaryEntity, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = summary.title.ifBlank { "未命名" },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = SummaryLabels.period(summary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                )
            }
            if (summary.confirmed) {
                Spacer(Modifier.width(10.dp))
                BasicText(
                    text = "人工确认",
                    maxLines = 1,
                    style = TextStyle(color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }
        Box(
            Modifier
                .padding(start = YUNIAN_EDGE)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.separator),
        )
    }
}
