package com.island.phone.app.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

// 聊天 App 首页底部标签栏，照苹果的样子：上面一个图标，下面一行小字。
// 选中的图标是实心加主题色，没选中的是灰色线条。
// 以后加标签，往 ChatTabBar 里加一项、再在 drawTabIcon 里加一种图标即可。
private const val ICON_CONTACTS = 0
private const val ICON_ME = 1
private const val ICON_MESSAGES = 2

// 三个标签从左到右：消息(0)、联系人(1)、我(2)
@Composable
fun ChatTabBar(
    selected: Int,
    messagesText: String,
    contactsText: String,
    meText: String,
    onSelect: (Int) -> Unit,
) {
    val colors = IslandTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.groupedCard)
            .navigationBarsPadding()
            .height(49.dp),
    ) {
        ChatTabItem(messagesText, ICON_MESSAGES, selected == 0, Modifier.weight(1f)) { onSelect(0) }
        ChatTabItem(contactsText, ICON_CONTACTS, selected == 1, Modifier.weight(1f)) { onSelect(1) }
        ChatTabItem(meText, ICON_ME, selected == 2, Modifier.weight(1f)) { onSelect(2) }
    }
}

@Composable
private fun ChatTabItem(text: String, icon: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val tint = if (selected) colors.accent else colors.gray
    val cut = colors.groupedCard
    Column(
        modifier
            .fillMaxHeight()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(28.dp)) {
            drawTabIcon(icon, selected, tint, cut)
        }
        Spacer(Modifier.height(1.dp))
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = tint, fontSize = 10.sp, fontWeight = FontWeight.Medium),
        )
    }
}

private fun DrawScope.drawTabIcon(icon: Int, selected: Boolean, tint: Color, cut: Color) {
    when (icon) {
        ICON_CONTACTS -> drawContactsIcon(selected, tint, cut)
        ICON_MESSAGES -> drawMessagesIcon(selected, tint)
        else -> drawMeIcon(selected, tint, cut)
    }
}

private fun circlePath(cx: Float, cy: Float, r: Float): Path =
    Path().apply { addOval(Rect(Offset(cx, cy), r)) }

// 消息：一个带小尾巴的对话气泡，选中是实心，没选中是线条
private fun DrawScope.drawMessagesIcon(selected: Boolean, tint: Color) {
    val u = size.width / 28f
    val line = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val body = Path().apply { addOval(Rect(2.6f * u, 3.4f * u, 25.4f * u, 21.2f * u)) }
    val tail = Path().apply {
        moveTo(8.6f * u, 18.2f * u)
        lineTo(5f * u, 25.4f * u)
        lineTo(13.4f * u, 20.6f * u)
        close()
    }
    val bubble = Path.combine(PathOperation.Union, body, tail)
    if (selected) drawPath(bubble, tint) else drawPath(bubble, tint, style = line)
}

// 通讯录：两个人，前面一个后面一个，前面的人外面留一圈空隙
private fun DrawScope.drawContactsIcon(selected: Boolean, tint: Color, cut: Color) {
    val u = size.width / 28f
    val line = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val gap = Stroke(width = 3.8f * u, join = StrokeJoin.Round)

    val backHead = circlePath(20.2f * u, 9.8f * u, 3.9f * u)
    val backBody = Path().apply {
        moveTo(14.4f * u, 23.4f * u)
        cubicTo(14.4f * u, 18.2f * u, 16.9f * u, 15.5f * u, 20.2f * u, 15.5f * u)
        cubicTo(23.5f * u, 15.5f * u, 26f * u, 18.2f * u, 26f * u, 23.4f * u)
        close()
    }
    val frontHead = circlePath(10f * u, 10f * u, 4.6f * u)
    val frontBody = Path().apply {
        moveTo(2.2f * u, 23.4f * u)
        cubicTo(2.2f * u, 18.4f * u, 5.6f * u, 15.9f * u, 10f * u, 15.9f * u)
        cubicTo(14.4f * u, 15.9f * u, 17.8f * u, 18.4f * u, 17.8f * u, 23.4f * u)
        close()
    }

    fun paint(shape: Path) {
        if (selected) drawPath(shape, tint) else drawPath(shape, tint, style = line)
    }

    paint(backHead)
    paint(backBody)
    // 先把前面那个人和他外面一圈空隙用底栏颜色盖掉，再画他本人
    drawPath(frontHead, cut)
    drawPath(frontHead, cut, style = gap)
    drawPath(frontBody, cut)
    drawPath(frontBody, cut, style = gap)
    paint(frontHead)
    paint(frontBody)
}

// 我：圆圈里一个人头和肩膀
private fun DrawScope.drawMeIcon(selected: Boolean, tint: Color, cut: Color) {
    val u = size.width / 28f
    val line = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val ring = circlePath(14f * u, 14f * u, if (selected) 12f * u else 11.05f * u)
    val head = circlePath(14f * u, 11f * u, 3.7f * u)
    val shoulders = Path().apply {
        moveTo(4.5f * u, 28f * u)
        cubicTo(4.5f * u, 20f * u, 8.8f * u, 16.6f * u, 14f * u, 16.6f * u)
        cubicTo(19.2f * u, 16.6f * u, 23.5f * u, 20f * u, 23.5f * u, 28f * u)
        close()
    }
    if (selected) {
        drawPath(ring, tint)
        drawPath(head, cut)
        clipPath(ring) { drawPath(shoulders, cut) }
    } else {
        drawPath(ring, tint, style = line)
        drawPath(head, tint, style = line)
        clipPath(ring) { drawPath(shoulders, tint, style = line) }
    }
}
