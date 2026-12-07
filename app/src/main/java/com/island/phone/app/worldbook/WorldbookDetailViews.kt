package com.island.phone.app.worldbook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.chat.ChatSearchField
import com.island.phone.app.chat.ChatSectionHeader
import com.island.phone.app.preset.PresetScenes
import com.island.phone.app.settings.IosSwitch
import com.island.phone.app.settings.SettingsChevron
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger

private val ENTRY_ROW = 60.dp
private val CATEGORY_ROW = 52.dp
private val USAGE_ROW = 60.dp

// ---------- 条目 ----------

@Composable
fun EntriesView(
    state: WorldbookDetailState,
    names: Map<Long, String>,
    onEdit: (WorldbookEntryEntity) -> Unit,
    onNew: () -> Unit,
) {
    ChatSearchField(value = state.query, placeholder = "搜索", onChange = { state.search(it) })
    Spacer(Modifier.height(16.dp))
    if (state.query.isNotBlank()) {
        if (state.results.isNotEmpty()) {
            SettingsGroup {
                state.results.forEachIndexed { index, entry ->
                    Box(Modifier.fillMaxWidth().height(ENTRY_ROW)) {
                        EntryRow(
                            entry = entry,
                            names = names,
                            handle = null,
                            last = index == state.results.lastIndex,
                            onToggle = { on -> state.toggleEntry(entry, on) },
                            onTap = { onEdit(entry) },
                        )
                    }
                }
            }
        }
    } else if (state.totalEntries == 0) {
        if (state.loaded) WorldbookEmptyState(buttonText = "新建条目", onClick = onNew)
    } else {
        state.sections.filter { it.total > 0 }.forEach { section ->
            ChatSectionHeader(section.name.ifEmpty { "未分类" })
            val more = section.total > section.entries.size
            SettingsGroup {
                ReorderColumn(
                    items = section.entries,
                    keyOf = { it.id },
                    rowHeight = ENTRY_ROW,
                    onMove = { id, index -> state.moveEntry(id, section.categoryId, index) },
                ) { entry, index, handle ->
                    EntryRow(
                        entry = entry,
                        names = names,
                        handle = handle,
                        last = index == section.entries.lastIndex && !more,
                        onToggle = { on -> state.toggleEntry(entry, on) },
                        onTap = { onEdit(entry) },
                    )
                }
                if (more) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                state.showMore(section.categoryId)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = "显示更多（还有 ${section.total - section.entries.size} 条）",
                            style = TextStyle(color = IslandTheme.colors.accent, fontSize = 17.sp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    Spacer(Modifier.height(80.dp))
}

private fun scopeLabel(entry: WorldbookEntryEntity, names: Map<Long, String>): String = when (entry.scope) {
    WorldbookScope.CHARACTER -> {
        val ids = WorldbookIdList.parse(entry.bindIds)
        val first = ids.firstNotNullOfOrNull { names[it] } ?: "角色"
        when {
            ids.isEmpty() -> "未绑定"
            ids.size == 1 -> first
            else -> "${first}等${ids.size}个"
        }
    }
    WorldbookScope.GROUP -> "群聊"
    else -> "全局"
}

@Composable
private fun EntryRow(
    entry: WorldbookEntryEntity,
    names: Map<Long, String>,
    handle: Modifier?,
    last: Boolean,
    onToggle: (Boolean) -> Unit,
    onTap: () -> Unit,
) {
    val colors = IslandTheme.colors
    val tapNow by rememberUpdatedState(onTap)
    val scopeColor = when (entry.scope) {
        WorldbookScope.CHARACTER -> colors.teal
        WorldbookScope.GROUP -> colors.purple
        else -> colors.gray
    }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(entry.id) { detectTapGestures(onTap = { tapNow() }) },
    ) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (handle != null) {
                Box(
                    Modifier.width(48.dp).fillMaxHeight().then(handle),
                    contentAlignment = Alignment.Center,
                ) { ReorderGlyph() }
            } else {
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = entry.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = if (entry.enabled) colors.label else colors.tertiaryLabel,
                        fontSize = 16.sp,
                    ),
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WorldbookTag(scopeLabel(entry, names), scopeColor)
                    if (entry.triggerMode == WorldbookTrigger.KEYWORD) {
                        Spacer(Modifier.width(6.dp))
                        WorldbookTag("关键词", colors.orange)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            IosSwitch(checked = entry.enabled, onChange = onToggle)
            Spacer(Modifier.width(16.dp))
        }
        if (!last) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = if (handle != null) 48.dp else 16.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

// ---------- 分类 ----------

@Composable
fun CategoriesView(
    state: WorldbookDetailState,
    onTap: (WorldbookCategoryEntity) -> Unit,
    onNew: () -> Unit,
) {
    val colors = IslandTheme.colors
    if (state.categories.isNotEmpty()) {
        SettingsGroup {
            ReorderColumn(
                items = state.categories,
                keyOf = { it.id },
                rowHeight = CATEGORY_ROW,
                onMove = { id, index -> state.moveCategory(id, index) },
            ) { category, index, handle ->
                val count = state.sections.firstOrNull { it.categoryId == category.id }?.total ?: 0
                val tapNow by rememberUpdatedState({ onTap(category) })
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(category.id) { detectTapGestures(onTap = { tapNow() }) },
                ) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.width(48.dp).fillMaxHeight().then(handle),
                            contentAlignment = Alignment.Center,
                        ) { ReorderGlyph() }
                        BasicText(
                            text = category.name,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = colors.label, fontSize = 17.sp),
                        )
                        BasicText(
                            text = "$count 条",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp),
                        )
                        Spacer(Modifier.width(8.dp))
                        SettingsChevron()
                        Spacer(Modifier.width(16.dp))
                    }
                    if (index < state.categories.lastIndex) {
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 48.dp)
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(colors.separator),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.groupedCard)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onNew)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = "新建分类", style = TextStyle(color = colors.accent, fontSize = 17.sp))
    }
}

// ---------- 使用情况 ----------

@Composable
fun UsageView(
    state: WorldbookDetailState,
    names: Map<Long, String>,
    onTap: (WorldbookMountEntity) -> Unit,
) {
    val colors = IslandTheme.colors
    if (state.usage.isEmpty()) {
        if (state.loaded) WorldbookEmptyState(buttonText = null)
        return
    }
    SettingsGroup {
        state.usage.forEachIndexed { index, mount ->
            val owner = when (mount.ownerType) {
                MountOwner.SCENE -> "通用"
                MountOwner.CHARACTER -> names[mount.ownerId] ?: "角色"
                MountOwner.GROUP -> "群聊"
                else -> "我的人设"
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(USAGE_ROW)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        onTap(mount)
                    },
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            text = "${PresetScenes.label(mount.scene)} · $owner",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = colors.label, fontSize = 17.sp),
                        )
                        Spacer(Modifier.height(2.dp))
                        BasicText(
                            text = WorldbookSlots.label(mount.slot),
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                        )
                    }
                    BasicText(
                        text = if (mount.enabled) "开" else "关",
                        style = TextStyle(
                            color = if (mount.enabled) colors.green else colors.secondaryLabel,
                            fontSize = 15.sp,
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    SettingsChevron()
                }
                if (index < state.usage.lastIndex) {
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
    }
}

// 四个挂载位置的名字
object WorldbookSlots {
    fun label(slot: Int): String = when (slot) {
        com.island.phone.data.db.preset.PresetWorldbookSlot.HIGHEST -> "最高"
        com.island.phone.data.db.preset.PresetWorldbookSlot.BEFORE -> "前"
        com.island.phone.data.db.preset.PresetWorldbookSlot.MIDDLE -> "中"
        com.island.phone.data.db.preset.PresetWorldbookSlot.AFTER -> "后"
        else -> ""
    }
}
