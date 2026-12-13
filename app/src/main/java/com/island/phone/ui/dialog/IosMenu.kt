package com.island.phone.ui.dialog

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

enum class MenuGlyph { PEN, COPY, SHARE, TRASH, RESET, PERSON, PLUS }

@Immutable
data class MenuItem(
    val title: String,
    val glyph: MenuGlyph,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

// 苹果样式的菜单：圆角 14，宽 250，行高 44，图标在右侧，危险项红色。从右上角弹出。下拉菜单没有阴影，只靠一圈细线和底色分出边
@Composable
fun IosMenu(
    visible: Boolean,
    items: List<MenuItem>,
    onDismiss: () -> Unit,
) {
    val colors = IslandTheme.colors
    BackHandler(enabled = visible, onBack = onDismiss)

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 48.dp, end = 12.dp),
            enter = fadeIn(tween(180)) + scaleIn(
                tween(200),
                initialScale = 0.8f,
                transformOrigin = TransformOrigin(1f, 0f),
            ),
            exit = fadeOut(tween(120)) + scaleOut(
                tween(120),
                targetScale = 0.9f,
                transformOrigin = TransformOrigin(1f, 0f),
            ),
        ) {
            Column(
                Modifier
                    .width(250.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.tertiaryBackground)
                    .border(0.5.dp, colors.separator, RoundedCornerShape(14.dp)),
            ) {
                items.forEachIndexed { index, item ->
                    if (index > 0) {
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                    }
                    MenuRow(item) {
                        onDismiss()
                        item.onClick()
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val color = if (item.destructive) colors.red else colors.label
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = item.title,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            style = TextStyle(color = color, fontSize = 17.sp),
        )
        Canvas(Modifier.size(20.dp)) { drawMenuGlyph(item.glyph, color) }
    }
}

private fun DrawScope.drawMenuGlyph(glyph: MenuGlyph, color: Color) {
    val w = size.width
    val h = size.height
    val stroke = 1.6.dp.toPx()
    val line = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (glyph) {
        MenuGlyph.PEN -> {
            drawLine(color, Offset(w * 0.2f, h * 0.8f), Offset(w * 0.8f, h * 0.2f), stroke * 2.2f, StrokeCap.Round)
            drawLine(color, Offset(w * 0.12f, h * 0.92f), Offset(w * 0.5f, h * 0.92f), stroke, StrokeCap.Round)
        }
        MenuGlyph.COPY -> {
            drawRoundRect(
                color = color,
                topLeft = Offset(w * 0.32f, h * 0.32f),
                size = Size(w * 0.58f, h * 0.58f),
                cornerRadius = CornerRadius(w * 0.1f),
                style = line,
            )
            val back = Path().apply {
                moveTo(w * 0.62f, h * 0.14f)
                lineTo(w * 0.14f, h * 0.14f)
                lineTo(w * 0.14f, h * 0.62f)
            }
            drawPath(path = back, color = color, style = line)
        }
        MenuGlyph.SHARE -> {
            val tray = Path().apply {
                moveTo(w * 0.15f, h * 0.58f)
                lineTo(w * 0.15f, h * 0.88f)
                lineTo(w * 0.85f, h * 0.88f)
                lineTo(w * 0.85f, h * 0.58f)
            }
            drawPath(path = tray, color = color, style = line)
            drawLine(color, Offset(w * 0.5f, h * 0.7f), Offset(w * 0.5f, h * 0.12f), stroke, StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.3f, h * 0.32f)
                lineTo(w * 0.5f, h * 0.12f)
                lineTo(w * 0.7f, h * 0.32f)
            }
            drawPath(path = head, color = color, style = line)
        }
        MenuGlyph.TRASH -> {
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
        MenuGlyph.RESET -> {
            drawArc(
                color = color,
                startAngle = -50f,
                sweepAngle = 290f,
                useCenter = false,
                topLeft = Offset(w * 0.14f, h * 0.14f),
                size = Size(w * 0.72f, h * 0.72f),
                style = line,
            )
            val head = Path().apply {
                moveTo(w * 0.8f, h * 0.06f)
                lineTo(w * 0.8f, h * 0.3f)
                lineTo(w * 0.56f, h * 0.3f)
            }
            drawPath(path = head, color = color, style = line)
        }
        // 人像：一个圆脑袋加一道肩膀
        MenuGlyph.PERSON -> {
            drawCircle(color = color, radius = w * 0.17f, center = Offset(w * 0.5f, h * 0.3f), style = line)
            val shoulders = Path().apply {
                moveTo(w * 0.16f, h * 0.9f)
                cubicTo(w * 0.16f, h * 0.6f, w * 0.84f, h * 0.6f, w * 0.84f, h * 0.9f)
            }
            drawPath(path = shoulders, color = color, style = line)
        }
        MenuGlyph.PLUS -> {
            drawLine(color, Offset(w * 0.5f, h * 0.14f), Offset(w * 0.5f, h * 0.86f), stroke, StrokeCap.Round)
            drawLine(color, Offset(w * 0.14f, h * 0.5f), Offset(w * 0.86f, h * 0.5f), stroke, StrokeCap.Round)
        }
    }
}
