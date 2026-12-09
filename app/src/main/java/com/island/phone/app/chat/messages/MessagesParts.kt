package com.island.phone.app.chat.messages

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.chat.ConversationRow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

// 「消息」标签自己的版式零件（参照苹果「信息」）：
// · 置顶宫格：三列圆形头像，头像下面是名字，有未读的头像右上角挂小红点
// · 会话行：最左边一个蓝色未读圆点，头像 50，名字粗体加右边灰色时间，下面两行预览
// · 左滑：置顶、删除两个按钮

private const val SWIPE_BUTTON_DP = 80

// 今天显示时分，昨天显示「昨天」，更早显示日期
fun formatConversationTime(millis: Long, yesterdayText: String): String {
    val zone = ZoneId.systemDefault()
    val moment = Instant.ofEpochMilli(millis).atZone(zone)
    val day = moment.toLocalDate()
    val today = LocalDate.now(zone)
    return when (day) {
        today -> "%02d:%02d".format(moment.hour, moment.minute)
        today.minusDays(1) -> yesterdayText
        else -> "${day.year}/${day.monthValue}/${day.dayOfMonth}"
    }
}

// 置顶宫格：三列，最多九个
@Composable
fun PinnedGrid(
    items: List<ConversationRow>,
    unknownName: String,
    onOpen: (ConversationRow) -> Unit,
    onLongPress: (ConversationRow) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
        items.chunked(3).forEach { rowItems ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                rowItems.forEach { item ->
                    PinnedCell(
                        row = item,
                        name = item.name ?: unknownName,
                        modifier = Modifier.weight(1f),
                        onOpen = { onOpen(item) },
                        onLongPress = { onLongPress(item) },
                    )
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PinnedCell(
    row: ConversationRow,
    name: String,
    modifier: Modifier,
    onOpen: () -> Unit,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    var pressed by remember { mutableStateOf(false) }
    Column(
        modifier
            .alpha(if (pressed) 0.5f else 1f)
            .pointerInput(row.conversation.id) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onLongPress = { onLongPress() },
                    onTap = { onOpen() },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            AvatarCircle(source = row.avatarPath.orEmpty(), name = name, size = 64.dp)
            if (row.conversation.unreadCount > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(colors.red),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            text = name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
            style = TextStyle(color = colors.label, fontSize = 13.sp, textAlign = TextAlign.Center),
        )
    }
}

// 一行会话的内容：分隔线从名字的左边开始，最后一行不画
private const val DIVIDER_START_DP = 86

@Composable
fun ConversationRowContent(row: ConversationRow, name: String, time: String, divider: Boolean) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                if (row.conversation.unreadCount > 0) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(colors.accent))
                }
            }
            AvatarCircle(source = row.avatarPath.orEmpty(), name = name, size = 50.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        text = time,
                        maxLines = 1,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp),
                    )
                }
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = row.conversation.lastPreview,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp, lineHeight = 20.sp),
                )
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = DIVIDER_START_DP.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

// 左滑露出「置顶」「删除」两个按钮的一行。点一下打开；已经左滑开着时，点一下是把它合上
@Composable
fun ConversationSwipeRow(
    pinText: String,
    deleteText: String,
    onPin: () -> Unit,
    onDelete: () -> Unit,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = IslandTheme.colors
    val scope = rememberCoroutineScope()
    val maxPx = with(LocalDensity.current) { (SWIPE_BUTTON_DP * 2).dp.toPx() }
    val offset = remember { Animatable(0f) }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()

    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
            SwipeButton(pinText, colors.accent) {
                scope.launch { offset.animateTo(0f) }
                onPin()
            }
            SwipeButton(deleteText, colors.red) {
                scope.launch { offset.animateTo(0f) }
                onDelete()
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(if (pressed) colors.groupedCardSecondary else colors.groupedCard)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch { offset.animateTo(if (offset.value < -maxPx / 2f) -maxPx else 0f) }
                        },
                        onDragCancel = {
                            scope.launch { offset.animateTo(if (offset.value < -maxPx / 2f) -maxPx else 0f) }
                        },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            scope.launch { offset.snapTo((offset.value + dx).coerceIn(-maxPx, 0f)) }
                        },
                    )
                }
                .clickable(interactionSource = source, indication = null) {
                    if (offset.value < -1f) {
                        scope.launch { offset.animateTo(0f) }
                    } else {
                        onClick()
                    }
                },
        ) {
            content()
        }
    }
}

@Composable
private fun SwipeButton(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .width(SWIPE_BUTTON_DP.dp)
            .fillMaxHeight()
            .background(color)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = text, style = TextStyle(color = Color.White, fontSize = 17.sp))
    }
}
