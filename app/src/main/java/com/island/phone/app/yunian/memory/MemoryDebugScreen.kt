package com.island.phone.app.yunian.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.island.phone.data.db.memory.RecallRequestRow
import com.island.phone.data.settings.YunianPrefsStore
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog

// 屿年的检索调试页（P8-6）：大标题「检索调试」、角色一行、这个角色的记忆被检索过的每一次（最近的在前）。
// 每行：时间、场景（老回执没有就不显示）、注入几条、一共查到几条；点一行进这一次的详情。只显示这个角色的
@Composable
fun MemoryDebugScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember {
        MemoryDebugListState(app.database, YunianPrefsStore(context.applicationContext), scope)
    }
    val listState = rememberLazyListState()
    var roleDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { state.start() }

    Box(Modifier.fillMaxSize()) {
        YunianPage(title = "检索调试", listState = listState, onBack = onBack) {
            item(key = "title") {
                BasicText(
                    text = "检索调试",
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
                if (state.requests.isEmpty()) {
                    item(key = "empty") { SumEmptyIcon() }
                } else {
                    items(state.requests, key = { it.requestId }) { row ->
                        RequestRow(row) { onOpen(row.requestId) }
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
private fun RequestRow(row: RecallRequestRow, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val scene = DebugLabels.scene(row.sceneId)
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE, vertical = 11.dp)) {
            BasicText(
                text = DebugLabels.time(row.lastAt),
                maxLines = 1,
                style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = (if (scene.isEmpty()) "" else "$scene · ") + "注入 ${row.pickedCount} 条 · 查到 ${row.totalCount} 条",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
            )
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

// 一次检索的详情页（P8-6）：先列这一次的场景和查询词（老回执没有就不显示），
// 再按名次列出查到的每条记忆，分「注入了」「被挡下」两组；每行：这条记忆的一句话、第几名、得分、原因
@Composable
fun MemoryDebugDetailScreen(requestId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(requestId) { MemoryDebugDetailState(app.database, requestId, scope) }
    val listState = rememberLazyListState()

    LaunchedEffect(requestId) { state.start() }

    val time = state.time
    YunianPage(title = "检索详情", listState = listState, onBack = onBack) {
        item(key = "title") {
            BasicText(
                text = if (time != null) DebugLabels.time(time) else "检索详情",
                modifier = Modifier.padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 2.dp, bottom = 16.dp),
                style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
            )
        }
        if (state.loaded) {
            if (state.sceneName.isNotEmpty() || state.queryText.isNotEmpty()) {
                item(key = "meta") {
                    SumCard {
                        if (state.sceneName.isNotEmpty()) SumValueRow("场景", state.sceneName, null)
                        if (state.sceneName.isNotEmpty() && state.queryText.isNotEmpty()) SumLine()
                        if (state.queryText.isNotEmpty()) QueryTextRow(state.queryText)
                    }
                }
            }
            if (state.picked.isEmpty() && state.blocked.isEmpty()) {
                item(key = "empty") { SumEmptyIcon() }
            }
            if (state.picked.isNotEmpty()) {
                item(key = "picked_title") { SumSectionTitle("注入了") }
                items(state.picked, key = { "p${it.receipt.id}" }) { line -> DebugLineRow(line) }
            }
            if (state.blocked.isNotEmpty()) {
                item(key = "blocked_title") { SumSectionTitle("被挡下") }
                items(state.blocked, key = { "b${it.receipt.id}" }) { line -> DebugLineRow(line) }
            }
        }
    }
}

// 查询词可能很长，所以单独做一行，名字在上、整段文字在下，不截断成一行
@Composable
private fun QueryTextRow(text: String) {
    val colors = IslandTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp)) {
        BasicText(text = "查询词", style = TextStyle(color = colors.label, fontSize = 16.sp))
        Spacer(Modifier.height(4.dp))
        BasicText(text = text, style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp))
    }
}

@Composable
private fun DebugLineRow(line: DebugLine) {
    val colors = IslandTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE, vertical = 11.dp)) {
            BasicText(
                text = line.text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.label, fontSize = 16.sp),
            )
            Spacer(Modifier.height(4.dp))
            val reason = line.receipt.reason.trim()
            BasicText(
                text = "第 ${line.receipt.rankNo} 名 · 得分 ${DebugLabels.score(line.receipt.score)}" +
                    if (reason.isEmpty()) "" else " · $reason",
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
            )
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
