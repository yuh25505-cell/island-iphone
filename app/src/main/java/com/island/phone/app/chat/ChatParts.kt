package com.island.phone.app.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// 聊天 App 里所有页面的外壳：导航栏（返回、标题、右上角按钮）加一块可滚动的内容区。
// backText 不为空就显示返回键，返回键只留一个箭头，不再显示「返回到哪里」的字。
// bottomInset 为假时不留底部系统导航条的位置（底部有标签栏的页面用，标签栏自己留）
@Composable
fun ChatPage(
    title: String,
    largeTitle: Boolean,
    backText: String? = null,
    onBack: () -> Unit = {},
    bottomInset: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IslandTheme.colors
    val scroll = rememberScrollState()
    val density = LocalDensity.current.density
    val progress = if (largeTitle) ((scroll.value / density - 34f) / 14f).coerceIn(0f, 1f) else 1f

    Box(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .then(if (bottomInset) Modifier.navigationBarsPadding() else Modifier),
        ) {
            Spacer(Modifier.height(44.dp))
            if (largeTitle) {
                BasicText(
                    text = title,
                    modifier = Modifier
                        .padding(start = 16.dp, top = 2.dp, bottom = 8.dp)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
                )
            }
            content()
            Spacer(Modifier.height(32.dp))
        }

        Box(
            Modifier
                .fillMaxWidth()
                .background(colors.groupedBackground.copy(alpha = progress))
                .statusBarsPadding()
                .height(44.dp),
        ) {
            if (largeTitle) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .alpha(progress)
                        .background(colors.separator),
                )
            }
            Box(Modifier.fillMaxSize().alpha(progress), contentAlignment = Alignment.Center) {
                BasicText(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 96.dp),
                    style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            if (backText != null) {
                ChatBackButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
            }
            if (trailing != null) {
                Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
            }
        }
    }
}

// 返回键：只有一个箭头，箭头尖离屏幕左边 16dp，和右上角按钮离右边的距离一样，两边对称；点击范围往右多留一点，好点
@Composable
private fun ChatBackButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(start = 16.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(width = 12.dp, height = 20.dp)) {
            val path = Path().apply {
                moveTo(size.width * 0.9f, size.height * 0.05f)
                lineTo(size.width * 0.1f, size.height * 0.5f)
                lineTo(size.width * 0.9f, size.height * 0.95f)
            }
            drawPath(
                path = path,
                color = colors.accent,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

// 导航栏右上角的文字按钮（保存、编辑）；不可用时变灰
@Composable
fun ChatNavText(text: String, enabled: Boolean = true, bold: Boolean = false, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .height(44.dp)
            .alpha(if (!enabled) 0.4f else if (pressed) 0.4f else 1f)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                color = colors.accent,
                fontSize = 17.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

// 右上角的「＋」：触摸框宽 52dp、图标宽 20dp，图标右边缘离屏幕右边正好 16dp
@Composable
fun ChatPlusButton(onClick: () -> Unit) {
    val color = IslandTheme.colors.accent
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(width = 52.dp, height = 44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = 2.2.dp.toPx()
            drawLine(color, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), stroke, StrokeCap.Round)
            drawLine(color, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), stroke, StrokeCap.Round)
        }
    }
}

@Composable
fun ChatSectionHeader(text: String) {
    BasicText(
        text = text,
        modifier = Modifier.padding(start = 32.dp, end = 16.dp, bottom = 6.dp),
        style = TextStyle(color = IslandTheme.colors.secondaryLabel, fontSize = 13.sp),
    )
}

@Composable
fun ChatSearchField(value: String, placeholder: String, onChange: (String) -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.fill)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            BasicText(text = placeholder, style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp))
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = colors.label, fontSize = 17.sp),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// 列表里左滑出「删除」的一行。点一下打开；已经左滑开着时，点一下是把它合上
@Composable
fun SwipeDeleteRow(
    deleteText: String,
    onDelete: () -> Unit,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = IslandTheme.colors
    val scope = rememberCoroutineScope()
    val maxPx = with(LocalDensity.current) { 80.dp.toPx() }
    val offset = remember { Animatable(0f) }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()

    Box(Modifier.fillMaxWidth()) {
        // 底下的红色删除按钮，高度跟着上面那一行走
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Box(
                Modifier
                    .width(80.dp)
                    .fillMaxHeight()
                    .background(colors.red)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        scope.launch { offset.animateTo(0f) }
                        onDelete()
                    },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = deleteText,
                    style = TextStyle(color = Color.White, fontSize = 17.sp),
                )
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

// 列表为空时：一个图标加一个按钮
@Composable
fun ChatEmptyState(buttonText: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val gray = colors.gray3
    Column(
        Modifier.fillMaxWidth().padding(top = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(64.dp)) {
            val stroke = 3.dp.toPx()
            drawCircle(
                color = gray,
                radius = size.width * 0.2f,
                center = Offset(size.width / 2f, size.height * 0.3f),
                style = Stroke(width = stroke),
            )
            drawArc(
                color = gray,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(size.width * 0.12f, size.height * 0.56f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.76f, size.height * 0.76f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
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
