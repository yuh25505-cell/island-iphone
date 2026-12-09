package com.island.phone.app.yunian.memory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.yunian.YUNIAN_EDGE
import com.island.phone.app.yunian.YunianMoreButton
import com.island.phone.app.yunian.YunianPage
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.settings.YunianPrefsStore
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosMenu
import com.island.phone.ui.dialog.MenuGlyph
import com.island.phone.ui.dialog.MenuItem
import com.island.phone.ui.image.SourceImage
import kotlinx.coroutines.delay

// 屿年 App 的记忆总览：大标题「记忆」、角色选择条、四张统计卡、搜索框加筛选、按月份分段的时间轴。
// 一屏里只显示一个角色的记忆，没有「全部角色」。列表每页 40 条，滑到底自动接着读。
// 这是屿年的首页，没有返回键，靠系统自带的侧滑返回；右上角「⋯」是子页菜单。
// 点一行进记忆详情（onOpen）
@Composable
fun MemoryHomeScreen(
    onCreateCharacter: () -> Unit,
    onOpen: (Long) -> Unit,
    onOpenVector: () -> Unit,
    onOpenSummary: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDebug: () -> Unit,
) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember {
        MemoryListState(app.database, YunianPrefsStore(context.applicationContext), scope)
    }
    val listState = rememberLazyListState()
    var filterOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // 0 没开，1 选状态，2 选类型，3 选来源
    var pick by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { state.start() }
    LaunchedEffect(state.query) {
        if (state.ready) {
            delay(250)
            state.reload()
        }
    }

    val timeline = remember(state.records) { buildTimeline(state.records) }

    Box(Modifier.fillMaxSize()) {
        YunianPage(
            title = "记忆",
            listState = listState,
            onBack = null,
            trailing = { YunianMoreButton { menuOpen = true } },
        ) {
            item(key = "title") {
                BasicText(
                    text = "记忆",
                    modifier = Modifier.padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 2.dp, bottom = 16.dp),
                    style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
                )
            }
            if (state.rolesLoaded && state.roles.isEmpty()) {
                item(key = "no_roles") {
                    EmptyBlock(buttonText = "去创建角色", onButton = onCreateCharacter)
                }
            } else if (state.rolesLoaded) {
                item(key = "strip") {
                    Column {
                        RoleStrip(state.roles, state.selectedId) { state.selectRole(it) }
                        Spacer(Modifier.height(16.dp))
                    }
                }
                item(key = "stats") {
                    Column {
                        StatsRow(state.stats, state.card) { state.pickCard(it) }
                        Spacer(Modifier.height(14.dp))
                    }
                }
                item(key = "search") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            SearchField(state.query) { state.query = it }
                        }
                        Spacer(Modifier.width(10.dp))
                        FilterButton(active = state.hasFilter) { filterOpen = true }
                    }
                }
                if (state.records.isEmpty() && !state.loading) {
                    item(key = "empty") {
                        EmptyBlock(buttonText = null, onButton = {})
                    }
                }
                itemsIndexed(timeline, key = { _, entry -> entry.key }) { index, entry ->
                    if (index >= timeline.size - 6) {
                        LaunchedEffect(timeline.size) { state.loadMore() }
                    }
                    when (entry) {
                        is TimelineItem.Month -> BasicText(
                            text = entry.label,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 18.dp, bottom = 6.dp),
                            style = TextStyle(
                                color = colors.secondaryLabel,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        is TimelineItem.Row -> TimelineRow(
                            record = entry.record,
                            people = state.people,
                            onClick = { onOpen(entry.record.id) },
                        )
                    }
                }
            }
        }

        val statusPick = listOf<Int?>(
            null,
            MemoryStatus.ACTIVE,
            MemoryStatus.PENDING,
            MemoryStatus.DISPUTED,
            MemoryStatus.SUPERSEDED,
            MemoryStatus.ARCHIVED,
        )
        val typePick = listOf<Int?>(
            null,
            MemoryType.EVENT,
            MemoryType.SEMANTIC,
            MemoryType.COMMITMENT,
            MemoryType.MILESTONE,
            MemoryType.PREFERENCE,
            MemoryType.STATE,
        )

        val filterItems = buildList {
            add(
                ChoiceItem(
                    "状态：" + (state.statusFilter?.let { MemoryLabels.statusName(it) } ?: "全部"),
                    selected = state.statusFilter != null,
                ) {
                    filterOpen = false
                    pick = 1
                },
            )
            add(
                ChoiceItem(
                    "类型：" + (state.typeFilter?.let { MemoryLabels.typeName(it) } ?: "全部"),
                    selected = state.typeFilter != null,
                ) {
                    filterOpen = false
                    pick = 2
                },
            )
            add(
                ChoiceItem(
                    "来源：" + (state.sourceFilter?.let { MemoryLabels.sourceName(it) } ?: "全部"),
                    selected = state.sourceFilter != null,
                ) {
                    filterOpen = false
                    pick = 3
                },
            )
            if (state.hasFilter) {
                add(ChoiceItem("清除筛选", selected = false) {
                    filterOpen = false
                    state.clearFilters()
                })
            }
        }

        IosChoiceDialog(
            visible = filterOpen,
            title = "筛选",
            items = filterItems,
            cancelText = "取消",
            onDismiss = { filterOpen = false },
        )
        IosChoiceDialog(
            visible = pick == 1,
            title = "状态",
            items = statusPick.map { value ->
                ChoiceItem(
                    value?.let { MemoryLabels.statusName(it) } ?: "全部",
                    selected = value == state.statusFilter,
                ) {
                    pick = 0
                    state.setStatus(value)
                }
            },
            cancelText = "取消",
            onDismiss = { pick = 0 },
        )
        IosChoiceDialog(
            visible = pick == 2,
            title = "类型",
            items = typePick.map { value ->
                ChoiceItem(
                    value?.let { MemoryLabels.typeName(it) } ?: "全部",
                    selected = value == state.typeFilter,
                ) {
                    pick = 0
                    state.setType(value)
                }
            },
            cancelText = "取消",
            onDismiss = { pick = 0 },
        )
        IosChoiceDialog(
            visible = pick == 3,
            title = "来源",
            items = (listOf<String?>(null) + state.sources).map { value ->
                ChoiceItem(
                    value?.let { MemoryLabels.sourceName(it) } ?: "全部",
                    selected = value == state.sourceFilter,
                ) {
                    pick = 0
                    state.setSource(value)
                }
            },
            cancelText = "取消",
            onDismiss = { pick = 0 },
        )
        // 右上角「⋯」菜单：子页做一个加一个（目前有向量、总结、记忆设置、检索调试）
        IosMenu(
            visible = menuOpen,
            items = listOf(
                MenuItem("向量", MenuGlyph.RESET) { onOpenVector() },
                MenuItem("总结", MenuGlyph.COPY) { onOpenSummary() },
                MenuItem("记忆设置", MenuGlyph.RESET) { onOpenSettings() },
                MenuItem("检索调试", MenuGlyph.RESET) { onOpenDebug() },
            ),
            onDismiss = { menuOpen = false },
        )
    }
}

@Composable
private fun RoleStrip(roles: List<CharacterEntity>, selectedId: Long?, onSelect: (Long) -> Unit) {
    val colors = IslandTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = YUNIAN_EDGE),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        roles.forEach { role ->
            key(role.id) {
                val selected = role.id == selectedId
                Column(
                    Modifier
                        .width(64.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(role.id) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(60.dp)
                            .border(2.dp, if (selected) colors.accent else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        MemoryAvatar(role.name, role.avatarPath, 50.dp)
                    }
                    Spacer(Modifier.height(5.dp))
                    BasicText(
                        text = role.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                        style = TextStyle(
                            color = if (selected) colors.label else colors.secondaryLabel,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                        ),
                    )
                }
            }
        }
    }
}

// 头像：底下先铺名字第一个字，有图片就盖在上面
@Composable
private fun MemoryAvatar(name: String, path: String?, size: Dp) {
    val colors = IslandTheme.colors
    Box(
        Modifier.size(size).clip(CircleShape).background(colors.fill),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = initialOf(name),
            maxLines = 1,
            style = TextStyle(
                color = colors.secondaryLabel,
                fontSize = (size.value * 0.4f).sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        if (!path.isNullOrBlank()) {
            SourceImage(source = path, modifier = Modifier.fillMaxSize())
        }
    }
}

private fun initialOf(name: String): String {
    val text = name.trim()
    if (text.isEmpty()) return "?"
    return String(Character.toChars(text.codePointAt(0))).uppercase()
}

@Composable
private fun StatsRow(stats: MemoryStats, card: MemoryCard, onPick: (MemoryCard) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            StatCard(stats.total, "总数", card == MemoryCard.ALL) { onPick(MemoryCard.ALL) }
        }
        Box(Modifier.weight(1f)) {
            StatCard(stats.today, "今天新增", card == MemoryCard.TODAY) { onPick(MemoryCard.TODAY) }
        }
        Box(Modifier.weight(1f)) {
            StatCard(stats.pending, "待确认", card == MemoryCard.PENDING) { onPick(MemoryCard.PENDING) }
        }
        Box(Modifier.weight(1f)) {
            StatCard(stats.noVector, "向量待处理", card == MemoryCard.NO_VECTOR) { onPick(MemoryCard.NO_VECTOR) }
        }
    }
}

@Composable
private fun StatCard(number: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.secondaryBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            text = number.toString(),
            maxLines = 1,
            style = TextStyle(
                color = if (selected) colors.accent else colors.label,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
        Spacer(Modifier.height(2.dp))
        BasicText(
            text = label,
            maxLines = 1,
            style = TextStyle(
                color = if (selected) colors.accent else colors.secondaryLabel,
                fontSize = 11.sp,
            ),
        )
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val colors = IslandTheme.colors
    val iconColor = colors.secondaryLabel
    Row(
        Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.secondaryBackground)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val stroke = 1.8.dp.toPx()
            drawCircle(
                color = iconColor,
                radius = size.width * 0.33f,
                center = Offset(size.width * 0.42f, size.height * 0.42f),
                style = Stroke(width = stroke),
            )
            drawLine(
                color = iconColor,
                start = Offset(size.width * 0.66f, size.height * 0.66f),
                end = Offset(size.width * 0.92f, size.height * 0.92f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                BasicText(text = "搜索", style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp))
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.label, fontSize = 17.sp),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun FilterButton(active: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) colors.accent else colors.secondaryBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = "筛选",
            maxLines = 1,
            style = TextStyle(
                color = if (active) Color.White else colors.accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

// 一行一条记忆：一句摘要、涉及的人的头像、类型·来源·时间，右边是状态标记（待确认、有争议、已被更新）
@Composable
private fun TimelineRow(
    record: MemoryRecordEntity,
    people: Map<String, MemoryPerson>,
    onClick: () -> Unit,
) {
    val colors = IslandTheme.colors
    val faces = remember(record.peopleIds, people) {
        MemoryListCodec.decode(record.peopleIds).mapNotNull { people[it] }.take(3)
    }
    val markText = when (record.status) {
        MemoryStatus.PENDING -> "待确认"
        MemoryStatus.DISPUTED -> "有争议"
        MemoryStatus.SUPERSEDED -> "已被更新"
        MemoryStatus.ARCHIVED -> "已归档"
        else -> null
    }
    val markColor = when (record.status) {
        MemoryStatus.PENDING -> colors.orange
        MemoryStatus.DISPUTED -> colors.red
        else -> colors.secondaryLabel
    }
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
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = record.summary.ifBlank { record.content },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 16.sp),
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    faces.forEach { person ->
                        MemoryAvatar(person.name, person.avatar, 20.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                    if (faces.isNotEmpty()) Spacer(Modifier.width(2.dp))
                    BasicText(
                        text = MemoryLabels.typeName(record.memoryType) + " · " +
                            MemoryLabels.sourceName(record.sourceApp) + " · " +
                            MemoryLabels.timeText(record),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                    )
                }
            }
            if (markText != null) {
                Spacer(Modifier.width(10.dp))
                BasicText(
                    text = markText,
                    maxLines = 1,
                    style = TextStyle(color = markColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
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

// 空的时候只显示一个图标，需要的话再加一个按钮
@Composable
private fun EmptyBlock(buttonText: String?, onButton: () -> Unit) {
    val colors = IslandTheme.colors
    val ring = colors.gray2
    Column(
        Modifier.fillMaxWidth().padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(56.dp)) {
            val stroke = 3.dp.toPx()
            drawCircle(color = ring, radius = size.width * 0.42f, style = Stroke(width = stroke))
            drawLine(
                color = ring,
                start = Offset(size.width * 0.5f, size.height * 0.28f),
                end = Offset(size.width * 0.5f, size.height * 0.52f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = ring,
                start = Offset(size.width * 0.5f, size.height * 0.52f),
                end = Offset(size.width * 0.66f, size.height * 0.62f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        if (buttonText != null) {
            Spacer(Modifier.height(20.dp))
            Box(
                Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.accent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onButton,
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = buttonText,
                    maxLines = 1,
                    style = TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}
