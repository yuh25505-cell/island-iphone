package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.sticker.StickerPlusMenu
import com.island.phone.app.chat.sticker.StickerThumb
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.sticker.StickerRevision

private const val TAB_RECENT = -2L
private const val TAB_ALL = -1L
private const val RECENT_LIMIT = 30

// 表情面板（P9-1d）：上面一排横向分组标签（最近、全部、各个分组，长按分组直接改名）加最右边的「＋」（点开下拉菜单：导入文件、粘贴导入）；
// 中间五列宫格，每张下面显示名字，点一张直接发出去，长按一张出改名、移动分组、删除
@Composable
fun EmojiPanel(
    onPick: (StickerEntity) -> Unit,
    onImportFile: () -> Unit,
    onPasteImport: (groupId: Long) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (StickerEntity) -> Unit = {},
    onGroupLongPress: (StickerGroupEntity) -> Unit = {},
) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.stickerRepository
    val revision = StickerRevision.value.intValue
    var groups by remember { mutableStateOf<List<StickerGroupEntity>>(emptyList()) }
    var items by remember { mutableStateOf<List<StickerEntity>>(emptyList()) }
    var tab by rememberSaveable { mutableStateOf(TAB_RECENT) }
    var plusMenu by remember { mutableStateOf(false) }
    val pick by rememberUpdatedState(onPick)
    val long by rememberUpdatedState(onLongPress)
    val groupLong by rememberUpdatedState(onGroupLongPress)

    LaunchedEffect(revision) {
        groups = repo.groups()
        items = repo.all()
    }

    val active = if (tab > 0 && groups.none { it.id == tab }) TAB_ALL else tab
    val shown = when (active) {
        TAB_RECENT -> items.filter { it.lastUsedAt > 0 }.sortedByDescending { it.lastUsedAt }.take(RECENT_LIMIT)
        TAB_ALL -> items
        else -> items.filter { it.groupId == active }
    }

    Box(modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    item(key = "recent") {
                        PanelTab(stringResource(R.string.sticker_tab_recent), active == TAB_RECENT, { tab = TAB_RECENT })
                    }
                    item(key = "all") {
                        PanelTab(stringResource(R.string.sticker_tab_all), active == TAB_ALL, { tab = TAB_ALL })
                    }
                    items(groups, key = { it.id }) { g ->
                        PanelTab(g.name, active == g.id, { tab = g.id }, { groupLong(g) })
                    }
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            plusMenu = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val tint = colors.accent
                    Canvas(Modifier.size(18.dp)) {
                        val stroke = 2.dp.toPx()
                        drawLine(tint, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), stroke, StrokeCap.Round)
                        drawLine(tint, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), stroke, StrokeCap.Round)
                    }
                    if (plusMenu) {
                        StickerPlusMenu(
                            onDismiss = { plusMenu = false },
                            onImportFile = {
                                plusMenu = false
                                onImportFile()
                            },
                            onPasteImport = {
                                plusMenu = false
                                onPasteImport(if (active > 0) active else 0L)
                            },
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        InputGlyphIcon(InputGlyph.Smile, colors.secondaryLabel.copy(alpha = 0.35f), Modifier.size(56.dp))
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 12.dp),
                    ) {
                        items(shown, key = { it.id }) { sticker ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 3.dp, vertical = 3.dp)
                                    .pointerInput(sticker.id) {
                                        detectTapGestures(
                                            onTap = { pick(sticker) },
                                            onLongPress = { long(sticker) },
                                        )
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(3.dp)) {
                                    StickerThumb(
                                        path = remember(sticker.fileName) { repo.pathOf(sticker) },
                                        targetSize = 64.dp,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                BasicText(
                                    text = sticker.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = TextStyle(
                                        color = colors.secondaryLabel,
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelTab(text: String, active: Boolean, onClick: () -> Unit, onLongPress: (() -> Unit)? = null) {
    val colors = IslandTheme.colors
    val tap by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLongPress)
    Box(
        Modifier
            .height(40.dp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { tap() }, onLongPress = { long?.invoke() })
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = if (active) colors.accent else colors.secondaryLabel,
                fontSize = 15.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}
