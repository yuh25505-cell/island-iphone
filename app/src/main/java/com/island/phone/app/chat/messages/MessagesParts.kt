package com.island.phone.app.chat.messages

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.chat.ConversationRow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 「消息」标签自己的版式零件（参照苹果「信息」）：
// · 置顶宫格：三列圆形头像，头像下面是名字，有未读的头像右上角挂小红点
// · 会话行：最左边一个蓝色未读圆点，头像 50，名字粗体加右边灰色时间，下面一行预览
// · 左滑：置顶、删除两个按钮

private const val SWIPE_BUTTON_DP = 80

// 松手时每秒滑过这么多（dp）以上，就按手指甩的方向直接全开或合上，不看停在哪
private const val SWIPE_FLING_DP = 400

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
                    maxLines = 1,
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

// 记着松手后正在滑的那一段动画，手指再按下来时要立刻叫停
private class SwipeSettle {
    var job: Job? = null
}

// 左滑露出「置顶」「删除」两个按钮的一行。点一下打开；已经左滑开着时，点一下是把它合上。
// 手指按着时位置直接跟手（一个数字，手指动一下就变一下）；松手后按手指甩的速度顺着滑到全开或合上；
// 两个按钮贴在这一行的右边缘，跟着一起滑出来；整行范围内（包括按钮上）往右拖也能合上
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
    val density = LocalDensity.current
    val maxPx = with(density) { (SWIPE_BUTTON_DP * 2).dp.toPx() }
    val flingPx = with(density) { SWIPE_FLING_DP.dp.toPx() }
    var offsetPx by remember { mutableStateOf(0f) }
    val settle = remember { SwipeSettle() }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()

    fun slideTo(target: Float, velocity: Float) {
        settle.job?.cancel()
        settle.job = scope.launch {
            animate(
                initialValue = offsetPx,
                targetValue = target,
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 450f),
            ) { value, _ -> offsetPx = value.coerceIn(-maxPx, 0f) }
        }
    }

    val dragState = rememberDraggableState { delta ->
        offsetPx = (offsetPx + delta).coerceIn(-maxPx, 0f)
    }

    Box(
        Modifier
            .fillMaxWidth()
            .clipToBounds()
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStarted = { settle.job?.cancel() },
                onDragStopped = { velocity ->
                    val open = when {
                        velocity <= -flingPx -> true
                        velocity >= flingPx -> false
                        else -> offsetPx < -maxPx / 2f
                    }
                    slideTo(if (open) -maxPx else 0f, velocity)
                },
            ),
    ) {
        Row(
            Modifier
                .matchParentSize()
                .graphicsLayer { translationX = maxPx + offsetPx },
            horizontalArrangement = Arrangement.End,
        ) {
            SwipeButton(pinText, colors.accent) {
                slideTo(0f, 0f)
                onPin()
            }
            SwipeButton(deleteText, colors.red) {
                slideTo(0f, 0f)
                onDelete()
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offsetPx }
                .background(if (pressed) colors.groupedCardSecondary else colors.groupedCard)
                .clickable(interactionSource = source, indication = null) {
                    if (offsetPx < -1f) {
                        slideTo(0f, 0f)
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
