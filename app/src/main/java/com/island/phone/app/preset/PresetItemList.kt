package com.island.phone.app.preset

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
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
import com.island.phone.core.theme.IslandColors
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val ROW_HEIGHT: Dp = 60.dp
private val LIST_TOP: Dp = 8.dp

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

// 条目视图：一条长列表，长按左边的拖动柄拖动，松手立刻写入新顺序；点一行编辑；右边开关；末尾「新增条目」。
// 每一行高度固定，拖动时其余行按固定高度让位；拖到靠近上下边缘会自动滚动
@Composable
fun PresetItemListView(
    items: List<PresetItemEntity>,
    issueCount: Int,
    onIssues: () -> Unit,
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
        if (issueCount > 0) {
            Row(
                Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 4.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.groupedCard)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onIssues)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "体检提示 $issueCount 条",
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = colors.orange, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                )
                BasicText(text = "查看", style = TextStyle(color = colors.accent, fontSize = 15.sp))
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { viewport = it.height }
                .verticalScroll(scroll),
        ) {
            Spacer(Modifier.height(LIST_TOP))
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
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
            Box(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.groupedCard)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onAdd)
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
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
    val tag = tagOf(item.itemTag, colors)
    val count = if (item.contentSource == PresetItemSource.WORLDBOOK_SLOT) "" else "${item.body.length} 字"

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
            Box(
                Modifier
                    .width(48.dp)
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
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = item.displayName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = if (item.enabled) colors.label else colors.tertiaryLabel,
                        fontSize = 16.sp,
                    ),
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(tag.second.copy(alpha = 0.16f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        BasicText(text = tag.first, maxLines = 1, style = TextStyle(color = tag.second, fontSize = 11.sp))
                    }
                    if (count.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            text = count,
                            maxLines = 1,
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            PresetSwitch(on = item.enabled, onChange = onToggle)
            Spacer(Modifier.width(16.dp))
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

// 条目类型的小标：文字和颜色，只是帮助理解，不影响排序
private fun tagOf(tag: Int, colors: IslandColors): Pair<String, Color> = when (tag) {
    PresetItemTag.READ -> "读取" to colors.teal
    PresetItemTag.WORLDBOOK -> "世界书" to colors.purple
    PresetItemTag.TASK -> "任务" to colors.orange
    PresetItemTag.CUSTOM -> "自定义" to colors.accent
    else -> "通用" to colors.gray
}

// 苹果样式的开关：51 × 31，打开是绿色
@Composable
private fun PresetSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    val colors = IslandTheme.colors
    val knob by animateDpAsState(if (on) 20.dp else 0.dp, tween(200), label = "presetSwitch")
    Box(
        Modifier
            .width(51.dp)
            .height(31.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) colors.green else colors.fill)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onChange(!on) }
            .padding(2.dp),
    ) {
        Box(
            Modifier
                .offset(x = knob)
                .size(27.dp)
                .shadow(2.dp, CircleShape)
                .background(Color.White, CircleShape),
        )
    }
}
