package com.island.phone.app.worldbook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.island.phone.core.theme.IslandTheme
import kotlin.math.roundToInt

// 书的图标：一本竖着的书
@Composable
fun BookGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.7.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.2f, h * 0.12f),
            size = Size(w * 0.6f, h * 0.76f),
            cornerRadius = CornerRadius(w * 0.08f),
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(color, Offset(w * 0.34f, h * 0.12f), Offset(w * 0.34f, h * 0.88f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.46f, h * 0.34f), Offset(w * 0.68f, h * 0.34f), stroke, StrokeCap.Round)
    }
}

@Composable
fun WorldbookTile(modifier: Modifier = Modifier) {
    val colors = IslandTheme.colors
    Box(
        modifier
            .size(36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.orange),
        contentAlignment = Alignment.Center,
    ) {
        BookGlyph(color = Color.White, modifier = Modifier.size(22.dp))
    }
}

// 空的时候：一个图标，有按钮文字时再加一个按钮
@Composable
fun WorldbookEmptyState(buttonText: String?, onClick: () -> Unit = {}) {
    val colors = IslandTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(top = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BookGlyph(color = colors.gray3, modifier = Modifier.size(64.dp))
        if (buttonText != null) {
            Spacer(Modifier.height(24.dp))
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            Box(
                Modifier
                    .alpha(if (pressed) 0.6f else 1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.accent)
                    .clickable(interactionSource = source, indication = null, onClick = onClick)
                    .padding(horizontal = 28.dp, vertical = 11.dp),
            ) {
                BasicText(
                    text = buttonText,
                    style = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
fun WorldbookTag(text: String, color: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        BasicText(text = text, maxLines = 1, style = TextStyle(color = color, fontSize = 11.sp))
    }
}

// 导航栏右上角的「⋯」
@Composable
fun MoreDotsButton(onClick: () -> Unit) {
    val color = IslandTheme.colors.accent
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 20.dp, height = 4.dp)) {
            val r = 2.dp.toPx()
            drawCircle(color, r, Offset(r, size.height / 2f))
            drawCircle(color, r, Offset(size.width / 2f, size.height / 2f))
            drawCircle(color, r, Offset(size.width - r, size.height / 2f))
        }
    }
}

// 右下角的圆形「＋」
@Composable
fun WorldbookFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .size(56.dp)
            .alpha(if (pressed) 0.7f else 1f)
            .shadow(4.dp, CircleShape)
            .background(colors.accent, CircleShape)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val stroke = 2.4.dp.toPx()
            drawLine(Color.White, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), stroke, StrokeCap.Round)
            drawLine(Color.White, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), stroke, StrokeCap.Round)
        }
    }
}

// 拖动柄上的三道线
@Composable
fun ReorderGlyph() {
    val color = IslandTheme.colors.gray2
    Canvas(Modifier.size(width = 18.dp, height = 12.dp)) {
        val stroke = 2.dp.toPx()
        listOf(0.1f, 0.5f, 0.9f).forEach { y ->
            drawLine(color, Offset(0f, size.height * y), Offset(size.width, size.height * y), stroke, StrokeCap.Round)
        }
    }
}

private class ReorderState {
    var id by mutableStateOf<Long?>(null)
    var from by mutableIntStateOf(0)
    var pointer by mutableFloatStateOf(0f)
}

// 一列固定行高的可拖动列表：长按行里的 handle 拖动，松手后调用 onMove(被拖的编号, 拿掉它之后应该排第几个)。
// 只能在这一列里换位置；其余行按固定高度让位
@Composable
fun <T> ReorderColumn(
    items: List<T>,
    keyOf: (T) -> Long,
    rowHeight: Dp,
    onMove: (Long, Int) -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable (T, Int, Modifier) -> Unit,
) {
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    val drag = remember { ReorderState() }
    val itemsNow by rememberUpdatedState(items)
    val moveNow by rememberUpdatedState(onMove)

    fun target(): Int {
        val last = (itemsNow.size - 1).coerceAtLeast(0)
        return (drag.from + (drag.pointer / rowPx).roundToInt()).coerceIn(0, last)
    }

    fun shift(index: Int, id: Long): Float {
        val dragId = drag.id ?: return 0f
        if (dragId == id) return drag.pointer
        val to = target()
        return when {
            drag.from < to && index > drag.from && index <= to -> -rowPx
            to < drag.from && index >= to && index < drag.from -> rowPx
            else -> 0f
        }
    }

    fun finish() {
        val id = drag.id ?: return
        val to = target()
        val from = drag.from
        drag.id = null
        drag.pointer = 0f
        if (to != from) moveNow(id, to)
    }

    Column(modifier) {
        items.forEachIndexed { index, item ->
            val id = keyOf(item)
            key(id) {
                val handle = Modifier.pointerInput(id, index) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            drag.id = id
                            drag.from = index
                            drag.pointer = 0f
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            drag.pointer += amount.y
                        },
                        onDragEnd = { finish() },
                        onDragCancel = { finish() },
                    )
                }
                Box(
                    Modifier
                        .zIndex(if (drag.id == id) 1f else 0f)
                        .graphicsLayer { translationY = shift(index, id) }
                        .fillMaxWidth()
                        .height(rowHeight),
                ) {
                    row(item, index, handle)
                }
            }
        }
    }
}
