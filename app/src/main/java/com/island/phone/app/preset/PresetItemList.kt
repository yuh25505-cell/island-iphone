package com.island.phone.app.preset

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val ROW_HEIGHT: Dp = 60.dp

// 列表顶上「条目」标题行的高度；第一条条目从这里开始，拖动的计算要用到
private val LIST_TOP: Dp = 44.dp

// 拖动时的临时状态：拖的是哪一条、从第几个开始、手指移动了多少、自动滚动补了多少
private class PresetDragState {
    var id by mutableStateOf<Long?>(null)
    var from by mutableIntStateOf(0)
    var pointer by mutableFloatStateOf(0f)
    var scroll by mutableFloatStateOf(0f)
    val translation: Float get() = pointer + scroll

    fun start(itemId: Long, index: Int) {
        id = itemId
        from = index
        pointer = 0f
        scroll = 0f
    }

    fun clear() {
        id = null
        pointer = 0f
        scroll = 0f
    }
}

// 条目视图（参照苹果「提醒事项」的列表页）：顶上一行「条目」和「已开启 X / N」；下面一张圆角卡片，一条一行：
// 左边是圆圈（开启是蓝底白勾，关闭是空圈，点圆圈切换），中间是名称和「类型 · 字数」，右边是拖动手柄。
// 长按右边的手柄拖动，松手立刻写入新顺序；点一行编辑；最下面是「新增条目」。
// 每一行高度固定，拖动时其余行按固定高度让位；拖到靠近上下边缘会自动滚动
@Composable
fun PresetItemListView(
    items: List<PresetItemEntity>,
    onToggle: (PresetItemEntity, Boolean) -> Unit,
    onTap: (PresetItemEntity) -> Unit,
    onMove: (Long, Int) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IslandTheme.colors
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val rowPx = with(density) { ROW_HEIGHT.toPx() }
    val topPx = with(density) { LIST_TOP.toPx() }
    val drag = remember { PresetDragState() }
    var viewport by remember { mutableIntStateOf(0) }
    val itemsNow by rememberUpdatedState(items)
    val moveNow by rememberUpdatedState(onMove)

    fun targetIndex(): Int {
        val last = (itemsNow.size - 1).coerceAtLeast(0)
        return (drag.from + (drag.translation / rowPx).roundToInt()).coerceIn(0, last)
    }

    fun translationOf(index: Int, itemId: Long): Float {
        val dragId = drag.id ?: return 0f
        if (dragId == itemId) return drag.translation
        val target = targetIndex()
        return when {
            drag.from < target && index > drag.from && index <= target -> -rowPx
            target < drag.from && index >= target && index < drag.from -> rowPx
            else -> 0f
        }
    }

    fun finish() {
        val dragId = drag.id ?: return
        val target = targetIndex()
        val from = drag.from
        drag.clear()
        if (target != from) moveNow(dragId, target)
    }

    // 拖到靠近上下边缘时自动滚动，滚动的距离补进拖动的位置，手指一直按在同一行上
    LaunchedEffect(drag.id) {
        if (drag.id == null) return@LaunchedEffect
        while (true) {
            val top = topPx + drag.from * rowPx + drag.translation - scroll.value
            val bottom = top + rowPx
            val edge = rowPx
            val speed = when {
                top < edge -> -(((edge - top) / edge).coerceIn(0f, 1f) * 28f)
                bottom > viewport - edge -> ((bottom - (viewport - edge)) / edge).coerceIn(0f, 1f) * 28f
                else -> 0f
            }
            if (speed != 0f) drag.scroll += scroll.scrollBy(speed)
            delay(16)
        }
    }

    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { viewport = it.height }
                .verticalScroll(scroll),
        ) {
            Box(Modifier.fillMaxWidth().height(LIST_TOP)) {
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    BasicText(
                        text = "条目",
                        style = TextStyle(color = colors.label, fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    )
                    Spacer(Modifier.weight(1f))
                    BasicText(
                        text = "已开启 ${items.count { it.enabled }} / ${items.size}",
                        maxLines = 1,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                    )
                }
            }
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.groupedCard),
            ) {
                items.forEachIndexed { index, item ->
                    key(item.id) {
                        PresetItemRow(
                            item = item,
                            index = index,
                            last = index == items.lastIndex,
                            drag = drag,
                            translationOf = ::translationOf,
                            onFinish = ::finish,
                            onToggle = { on -> onToggle(item, on) },
                            onTap = { onTap(item) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.groupedCard)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onAdd)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp).background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(12.dp)) {
                        val w = 2.dp.toPx()
                        drawLine(Color.White, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), w, StrokeCap.Round)
                        drawLine(Color.White, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), w, StrokeCap.Round)
                    }
                }
                Spacer(Modifier.width(12.dp))
                BasicText(text = "新增条目", style = TextStyle(color = colors.accent, fontSize = 17.sp))
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun PresetItemRow(
    item: PresetItemEntity,
    index: Int,
    last: Boolean,
    drag: PresetDragState,
    translationOf: (Int, Long) -> Float,
    onFinish: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onTap: () -> Unit,
) {
    val colors = IslandTheme.colors
    val tapNow by rememberUpdatedState(onTap)
    val finishNow by rememberUpdatedState(onFinish)
    val tag = tagLabel(item.itemTag)
    val count = if (item.contentSource == PresetItemSource.WORLDBOOK_SLOT) "" else "${item.body.length} 字"
    val sub = if (count.isEmpty()) tag else "$tag · $count"

    Box(
        Modifier
            .zIndex(if (drag.id == item.id) 1f else 0f)
            .graphicsLayer { translationY = translationOf(index, item.id) }
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .background(colors.groupedCard)
            .pointerInput(item.id) { detectTapGestures(onTap = { tapNow() }) },
    ) {
        Row(Modifier.fillMaxWidth().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            PresetCheck(on = item.enabled, onChange = onToggle)
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = item.displayName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = if (item.enabled) colors.label else colors.tertiaryLabel,
                        fontSize = 17.sp,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                )
            }
            Box(
                Modifier
                    .width(52.dp)
                    .fillMaxHeight()
                    .pointerInput(item.id, index) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { drag.start(item.id, index) },
                            onDrag = { change, amount ->
                                change.consume()
                                drag.pointer += amount.y
                            },
                            onDragEnd = { finishNow() },
                            onDragCancel = { finishNow() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(width = 18.dp, height = 12.dp)) {
                    val stroke = 2.dp.toPx()
                    listOf(0.1f, 0.5f, 0.9f).forEach { y ->
                        drawLine(colors.gray2, Offset(0f, size.height * y), Offset(size.width, size.height * y), stroke, StrokeCap.Round)
                    }
                }
            }
        }
        if (!last) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 48.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

// 条目类型的小字，只是帮助理解，不影响排序
private fun tagLabel(tag: Int): String = when (tag) {
    PresetItemTag.READ -> "读取"
    PresetItemTag.WORLDBOOK -> "世界书"
    PresetItemTag.TASK -> "任务"
    PresetItemTag.CUSTOM -> "自定义"
    else -> "通用"
}

// 左边的开关圆圈（参照提醒事项的完成圆圈）：开启是系统蓝底白色勾，关闭是灰色空圈
@Composable
private fun PresetCheck(on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .width(52.dp)
            .fillMaxHeight()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onChange(!on) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .then(
                    if (on) {
                        Modifier.background(colors.accent)
                    } else {
                        Modifier.border(1.5.dp, colors.gray3, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (on) {
                Canvas(Modifier.size(12.dp)) {
                    val p = Path().apply {
                        moveTo(size.width * 0.05f, size.height * 0.55f)
                        lineTo(size.width * 0.38f, size.height * 0.9f)
                        lineTo(size.width * 0.95f, size.height * 0.1f)
                    }
                    drawPath(
                        p,
                        Color.White,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
        }
    }
}
