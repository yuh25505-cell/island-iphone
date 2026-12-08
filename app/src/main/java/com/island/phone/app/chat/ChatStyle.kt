package com.island.phone.app.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

// 聊天 App 自己的版式零件（参照苹果「通讯录」「信息」），不再借用「设置」的行样式：
// · 通栏列表：一整条底色从左到右铺满，上下各一条细线，分隔线从头像文字左边开始（通讯录那种）
// · 卡片：左右留边的圆角卡，用在联系人详情里
// · 快捷按钮：联系人详情头像下面一排「上面图标、下面小字」的圆角方块

// 通栏列表上面的分组标题条（底是页面底色，字小、灰）
@Composable
fun ChatSectionBand(text: String) {
    BasicText(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
        style = TextStyle(
            color = IslandTheme.colors.secondaryLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        ),
    )
}

// 通栏列表：底色铺满左右，上下各一条细线
@Composable
fun ChatPlainList(content: @Composable ColumnScope.() -> Unit) {
    val colors = IslandTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
        Column(Modifier.fillMaxWidth().background(colors.groupedCard)) { content() }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
    }
}

// 通栏列表里的「载入更多」行：一行居中的蓝字
@Composable
fun ChatMoreRow(text: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(if (pressed) colors.groupedCardSecondary else colors.groupedCard)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = text, style = TextStyle(color = colors.accent, fontSize = 17.sp))
    }
}

// 左右留边的圆角卡片容器
@Composable
fun ChatCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(IslandTheme.colors.groupedCard),
    ) { content() }
}

// 卡片里的一行：左边小字标题，右边内容；divider 为真时下面画一条细线
@Composable
fun ChatCardRow(title: String, value: String, divider: Boolean) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(text = title, style = TextStyle(color = colors.label, fontSize = 17.sp))
            Spacer(Modifier.weight(1f))
            BasicText(
                text = value,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp),
                style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp, textAlign = TextAlign.End),
            )
        }
        if (divider) {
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

// 卡片里的一段长文字：默认只显示几行，点一下展开看全文
@Composable
fun ChatCardText(title: String, text: String) {
    val colors = IslandTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                expanded = !expanded
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        BasicText(
            text = title,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(4.dp))
        BasicText(
            text = text,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = colors.label, fontSize = 16.sp, lineHeight = 22.sp),
        )
    }
}

enum class ChatTileGlyph { EDIT, LINK, TRASH }

// 头像下面的快捷按钮：上面图标、下面小字的圆角方块；危险的用红色
@Composable
fun ChatTile(
    label: String,
    glyph: ChatTileGlyph,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = IslandTheme.colors
    val tint = if (destructive) colors.red else colors.accent
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Column(
        modifier
            .height(64.dp)
            .alpha(if (pressed) 0.5f else 1f)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.groupedCard)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(22.dp)) { drawTileGlyph(glyph, tint) }
        Spacer(Modifier.height(5.dp))
        BasicText(text = label, maxLines = 1, style = TextStyle(color = tint, fontSize = 12.sp))
    }
}

private fun DrawScope.drawTileGlyph(glyph: ChatTileGlyph, color: Color) {
    val w = size.width
    val h = size.height
    val stroke = 1.7.dp.toPx()
    val line = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (glyph) {
        ChatTileGlyph.EDIT -> {
            drawLine(color, Offset(w * 0.22f, h * 0.78f), Offset(w * 0.78f, h * 0.22f), stroke * 2.2f, StrokeCap.Round)
            drawLine(color, Offset(w * 0.12f, h * 0.92f), Offset(w * 0.5f, h * 0.92f), stroke, StrokeCap.Round)
        }
        ChatTileGlyph.LINK -> {
            drawCircle(color, radius = w * 0.17f, center = Offset(w * 0.22f, h * 0.5f), style = line)
            drawCircle(color, radius = w * 0.17f, center = Offset(w * 0.78f, h * 0.5f), style = line)
            drawLine(color, Offset(w * 0.39f, h * 0.5f), Offset(w * 0.61f, h * 0.5f), stroke, StrokeCap.Round)
        }
        ChatTileGlyph.TRASH -> {
            drawLine(color, Offset(w * 0.12f, h * 0.24f), Offset(w * 0.88f, h * 0.24f), stroke, StrokeCap.Round)
            val handle = Path().apply {
                moveTo(w * 0.38f, h * 0.24f)
                lineTo(w * 0.38f, h * 0.12f)
                lineTo(w * 0.62f, h * 0.12f)
                lineTo(w * 0.62f, h * 0.24f)
            }
            drawPath(path = handle, color = color, style = line)
            val body = Path().apply {
                moveTo(w * 0.22f, h * 0.24f)
                lineTo(w * 0.28f, h * 0.88f)
                lineTo(w * 0.72f, h * 0.88f)
                lineTo(w * 0.78f, h * 0.24f)
            }
            drawPath(path = body, color = color, style = line)
        }
    }
}
