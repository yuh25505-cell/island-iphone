package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.sticker.StickerThumb
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.sticker.StickerRevision
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val TAB_RECENT = -2L
private const val TAB_ALL = -1L
private const val RECENT_LIMIT = 30

// 表情面板（P9-1d）：上面一排横向分组标签（最近、全部、各个分组）加最右边的「＋」；
// 中间五列宫格，点一张直接发出去，长按一张出改名、移动分组、删除；左下角一个设置图标进管理页
@Composable
fun EmojiPanel(
    onPick: (StickerEntity) -> Unit,
    onAdd: (groupId: Long) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (StickerEntity) -> Unit = {},
) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.stickerRepository
    val revision = StickerRevision.value.intValue
    var groups by remember { mutableStateOf<List<StickerGroupEntity>>(emptyList()) }
    var items by remember { mutableStateOf<List<StickerEntity>>(emptyList()) }
    var tab by rememberSaveable { mutableStateOf(TAB_RECENT) }
    val pick by rememberUpdatedState(onPick)
    val long by rememberUpdatedState(onLongPress)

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
                        PanelTab(stringResource(R.string.sticker_tab_recent), active == TAB_RECENT) { tab = TAB_RECENT }
                    }
                    item(key = "all") {
                        PanelTab(stringResource(R.string.sticker_tab_all), active == TAB_ALL) { tab = TAB_ALL }
                    }
                    items(groups, key = { it.id }) { g ->
                        PanelTab(g.name, active == g.id) { tab = g.id }
                    }
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            onAdd(if (active > 0) active else 0L)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val tint = colors.accent
                    Canvas(Modifier.size(18.dp)) {
                        val stroke = 2.dp.toPx()
                        drawLine(tint, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), stroke, StrokeCap.Round)
                        drawLine(tint, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), stroke, StrokeCap.Round)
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
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 52.dp),
                    ) {
                        items(shown, key = { it.id }) { sticker ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .padding(4.dp)
                                    .pointerInput(sticker.id) {
                                        detectTapGestures(
                                            onTap = { pick(sticker) },
                                            onLongPress = { long(sticker) },
                                        )
                                    },
                            ) {
                                StickerThumb(
                                    path = remember(sticker.fileName) { repo.pathOf(sticker) },
                                    targetSize = 64.dp,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = 10.dp)
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.secondaryBackground)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onManage),
            contentAlignment = Alignment.Center,
        ) {
            GearGlyph(colors.secondaryLabel, Modifier.size(20.dp))
        }
    }
}

@Composable
private fun PanelTab(text: String, active: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .height(40.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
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

// 设置图标：一个小圆环加八个齿
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGear(color: Color) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val stroke = 1.8.dp.toPx()
    drawCircle(color, radius = size.width * 0.2f, center = c, style = Stroke(width = stroke))
    for (i in 0 until 8) {
        val angle = i * PI / 4.0
        val dx = cos(angle).toFloat()
        val dy = sin(angle).toFloat()
        drawLine(
            color,
            Offset(c.x + dx * size.width * 0.32f, c.y + dy * size.width * 0.32f),
            Offset(c.x + dx * size.width * 0.46f, c.y + dy * size.width * 0.46f),
            stroke * 1.4f,
            StrokeCap.Round,
        )
    }
    drawCircle(color, radius = size.width * 0.3f, center = c, style = Stroke(width = stroke))
}

@Composable
private fun GearGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier) { drawGear(color) }
}
