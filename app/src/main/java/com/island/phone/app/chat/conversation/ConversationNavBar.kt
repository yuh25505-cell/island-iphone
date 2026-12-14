package com.island.phone.app.chat.conversation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.island.phone.IslandApplication
import com.island.phone.app.chat.conversation.reply.TypingHint
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.glass.fadingGlass
import com.island.phone.ui.glass.liquidGlass

// 对话页自己的导航栏（照苹果「信息」）：左右各一个玻璃圆形按钮（返回、⋯），和中间的大头像顶部对齐；
// 名字条往上叠住一点，头像压在它上面（对方在输入时名字后面换成「正在输入」，对方停下来想的时候先收起）；
// 点头像或名字条和「⋯」一样打开设置页；双击头像拍一拍（P9-1f）。
// 整条背后是渐变模糊，消息能从下面透出来；顶栏里的玻璃按钮和名字条只盖在这层渐变模糊上，不再自己去透消息
@Composable
fun ConversationNavBar(
    name: String,
    subtitle: String?,
    avatarPath: String,
    onBack: () -> Unit,
    onMore: () -> Unit,
    onPat: () -> Unit,
) {
    val colors = IslandTheme.colors
    val centerSource = remember { MutableInteractionSource() }
    val context = LocalContext.current
    val engine = remember { (context.applicationContext as IslandApplication).chatReplyEngine }
    val paused by TypingHint.paused.collectAsState()
    val shownSubtitle = if (engine.visibleId in paused) null else subtitle
    val more by rememberUpdatedState(onMore)
    val pat by rememberUpdatedState(onPat)
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().fadingGlass())
        Box(Modifier.statusBarsPadding().fillMaxWidth().height(114.dp)) {
            NavCircleButton(Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 12.dp), onBack) {
                val tint = colors.label
                Canvas(Modifier.size(width = 10.dp, height = 18.dp).offset(x = (-1.5).dp)) {
                    val stroke = 2.4.dp.toPx()
                    val w = size.width
                    val h = size.height
                    drawLine(tint, Offset(w * 0.9f, h * 0.04f), Offset(w * 0.1f, h * 0.5f), stroke, StrokeCap.Round)
                    drawLine(tint, Offset(w * 0.1f, h * 0.5f), Offset(w * 0.9f, h * 0.96f), stroke, StrokeCap.Round)
                }
            }
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp)
                    .clickable(interactionSource = centerSource, indication = null, onClick = onMore),
                verticalArrangement = Arrangement.spacedBy((-5).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .zIndex(1f)
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { more() }, onDoubleTap = { pat() })
                        },
                ) {
                    AvatarCircle(source = avatarPath, name = name, size = 60.dp)
                }
                Row(
                    Modifier
                        .liquidGlass(RoundedCornerShape(16.dp), seeThrough = false)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        text = name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 150.dp),
                        style = TextStyle(color = colors.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(Modifier.width(6.dp))
                    if (shownSubtitle != null) {
                        BasicText(
                            text = shownSubtitle,
                            maxLines = 1,
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp),
                        )
                    } else {
                        val chevron = colors.gray3
                        Canvas(Modifier.size(width = 6.dp, height = 10.dp)) {
                            val stroke = 1.8.dp.toPx()
                            val w = size.width
                            val h = size.height
                            drawLine(chevron, Offset(w * 0.1f, h * 0.04f), Offset(w * 0.9f, h * 0.5f), stroke, StrokeCap.Round)
                            drawLine(chevron, Offset(w * 0.9f, h * 0.5f), Offset(w * 0.1f, h * 0.96f), stroke, StrokeCap.Round)
                        }
                    }
                }
            }
            NavCircleButton(Modifier.align(Alignment.TopEnd).padding(end = 16.dp, top = 12.dp), onMore) {
                val tint = colors.label
                Canvas(Modifier.size(width = 24.4.dp, height = 4.8.dp)) {
                    val r = size.height / 2f
                    val step = (size.width - r * 2f) / 2f
                    for (i in 0..2) drawCircle(tint, radius = r, center = Offset(r + step * i, r))
                }
            }
        }
    }
}

// 导航栏两边的玻璃圆形按钮，按下变淡
@Composable
private fun NavCircleButton(modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .size(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .liquidGlass(CircleShape, seeThrough = false)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
