package com.island.phone.app.yunian.memory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.yunian.YUNIAN_EDGE
import com.island.phone.core.theme.IslandTheme

// 屿年「总结」两个页面（列表、详情）共用的小零件：圆角分组卡、分隔线、左名右值的一行、居中文字按钮、小节标题、空状态图标。
// 颜色全部取自当前主题，日间、夜间、跟随系统都自动适配

@Composable
internal fun SumCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = YUNIAN_EDGE)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.secondaryBackground),
        content = content,
    )
}

@Composable
internal fun SumLine() {
    val colors = IslandTheme.colors
    Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
}

// 左边名字、右边内容；传了点击就是能点的一行，右边多一个小箭头
@Composable
internal fun SumValueRow(label: String, value: String, onClick: (() -> Unit)?) {
    val colors = IslandTheme.colors
    val chevron = colors.gray2
    val rowModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    Row(
        Modifier.fillMaxWidth().then(rowModifier).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = label, style = TextStyle(color = colors.label, fontSize = 16.sp))
        Spacer(Modifier.width(16.dp))
        BasicText(
            text = value,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
            style = TextStyle(color = colors.secondaryLabel, fontSize = 16.sp, textAlign = TextAlign.End),
        )
        if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.size(width = 7.dp, height = 12.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.1f, size.height * 0.05f)
                    lineTo(size.width * 0.9f, size.height * 0.5f)
                    lineTo(size.width * 0.1f, size.height * 0.95f)
                }
                drawPath(
                    path = path,
                    color = chevron,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
internal fun SumActionRow(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = text, style = TextStyle(color = color, fontSize = 17.sp))
    }
}

@Composable
internal fun SumSectionTitle(text: String) {
    val colors = IslandTheme.colors
    BasicText(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = YUNIAN_EDGE + 16.dp, end = YUNIAN_EDGE + 16.dp, top = 24.dp, bottom = 6.dp),
        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    )
}

// 空的时候只放一个图标：一张带横线的纸
@Composable
internal fun SumEmptyIcon() {
    val ring = IslandTheme.colors.gray2
    Column(
        Modifier.fillMaxWidth().padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(56.dp)) {
            val stroke = 3.dp.toPx()
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = ring,
                topLeft = Offset(w * 0.2f, h * 0.1f),
                size = Size(w * 0.6f, h * 0.8f),
                cornerRadius = CornerRadius(w * 0.08f),
                style = Stroke(width = stroke),
            )
            drawLine(ring, Offset(w * 0.34f, h * 0.34f), Offset(w * 0.66f, h * 0.34f), stroke, StrokeCap.Round)
            drawLine(ring, Offset(w * 0.34f, h * 0.5f), Offset(w * 0.66f, h * 0.5f), stroke, StrokeCap.Round)
            drawLine(ring, Offset(w * 0.34f, h * 0.66f), Offset(w * 0.54f, h * 0.66f), stroke, StrokeCap.Round)
        }
    }
}
