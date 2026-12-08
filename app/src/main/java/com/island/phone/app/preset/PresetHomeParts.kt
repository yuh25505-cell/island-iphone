package com.island.phone.app.preset

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetScene

// 预设 App 首页自己的零件，参照苹果「提醒事项」：
// 上面四张场景小卡（圆形图标、右上角大数字、左下角场景名），点一张只看这个场景，再点一下取消；
// 下面是「我的预设」圆角列表，一套预设一行。整页只用一种颜色（系统蓝）：图标是淡蓝底加蓝色图案，选中的卡片整张变蓝

@Composable
private fun SceneBadge(scene: String, size: Dp, selected: Boolean) {
    val colors = IslandTheme.colors
    val fill = if (selected) Color.White else colors.accent.copy(alpha = 0.14f)
    val mark = if (selected) colors.accent else colors.accent
    Box(
        Modifier.size(size).background(fill, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.56f)) { drawSceneMark(scene, mark) }
    }
}

// 场景小卡。没选中：白底（夜间深灰底）；选中：整张变系统蓝，字变白
@Composable
fun PresetSceneCard(
    scene: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IslandTheme.colors
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(120),
        label = "presetSceneCard",
    )
    val tapNow by rememberUpdatedState(onClick)
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier
            .height(88.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(if (selected) colors.accent else colors.groupedCard)
            .pointerInput(scene) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { tapNow() },
                )
            },
    ) {
        Column(Modifier.fillMaxSize().padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SceneBadge(scene = scene, size = 32.dp, selected = selected)
                Spacer(Modifier.weight(1f))
                BasicText(
                    text = count.toString(),
                    maxLines = 1,
                    style = TextStyle(
                        color = if (selected) Color.White else colors.label,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
            Spacer(Modifier.weight(1f))
            BasicText(
                text = PresetScenes.label(scene),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = if (selected) Color.White else colors.secondaryLabel,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}

// 「我的预设」列表里的一行。点一下进详情，长按或点「⋯」出操作表
@Composable
fun PresetListRow(
    data: PresetCardData,
    divider: Boolean,
    onTap: () -> Unit,
    onMenu: () -> Unit,
) {
    val colors = IslandTheme.colors
    val profile = data.profile
    var pressed by remember { mutableStateOf(false) }
    val tapNow by rememberUpdatedState(onTap)
    val menuNow by rememberUpdatedState(onMenu)
    val chevron = colors.tertiaryLabel

    Box(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.fill else Color.Transparent)
            .pointerInput(profile.id) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { tapNow() },
                    onLongPress = { menuNow() },
                )
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SceneBadge(profile.scene, 34.dp, false)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = profile.name,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.label, fontSize = 17.sp),
                    )
                    if (profile.official) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.fill)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            BasicText(
                                text = "官方",
                                maxLines = 1,
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 11.sp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(1.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = "${data.itemCount} 个条目",
                        maxLines = 1,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                    )
                    if (profile.inUse) {
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            text = "使用中",
                            maxLines = 1,
                            style = TextStyle(
                                color = colors.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                }
            }
            RowDots(onClick = onMenu)
            Canvas(Modifier.size(width = 8.dp, height = 13.dp)) {
                val w = 2.dp.toPx()
                val p = Path().apply {
                    moveTo(w / 2f, w / 2f)
                    lineTo(size.width - w / 2f, size.height / 2f)
                    lineTo(w / 2f, size.height - w / 2f)
                }
                drawPath(p, chevron, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 62.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

@Composable
private fun RowDots(onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dot = colors.secondaryLabel
    Box(
        Modifier
            .size(40.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 16.dp, height = 4.dp)) {
            val r = 1.6.dp.toPx()
            drawCircle(dot, r, Offset(r, size.height / 2f))
            drawCircle(dot, r, Offset(size.width / 2f, size.height / 2f))
            drawCircle(dot, r, Offset(size.width - r, size.height / 2f))
        }
    }
}

// 四个场景的实心图标（参照苹果自己的符号风格）：聊天是实心气泡，相遇是两个人，栖迟是实心月亮，总结是三行文字
private fun DrawScope.drawSceneMark(scene: String, color: Color) {
    val w = size.width
    val h = size.height
    when (scene) {
        PresetScene.CHAT -> {
            drawRoundRect(
                color = color,
                topLeft = Offset(w * 0.04f, h * 0.08f),
                size = Size(w * 0.92f, h * 0.66f),
                cornerRadius = CornerRadius(w * 0.3f),
            )
            val tail = Path().apply {
                moveTo(w * 0.24f, h * 0.62f)
                lineTo(w * 0.16f, h * 0.94f)
                lineTo(w * 0.52f, h * 0.68f)
                close()
            }
            drawPath(tail, color)
        }
        PresetScene.MEET -> {
            drawCircle(color.copy(alpha = 0.6f), w * 0.15f, Offset(w * 0.68f, h * 0.3f))
            drawArc(
                color = color.copy(alpha = 0.6f),
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.46f, h * 0.52f),
                size = Size(w * 0.44f, h * 0.44f),
            )
            drawCircle(color, w * 0.17f, Offset(w * 0.36f, h * 0.3f))
            drawArc(
                color = color,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(w * 0.08f, h * 0.52f),
                size = Size(w * 0.56f, h * 0.5f),
            )
        }
        PresetScene.MEMORY_SUMMARY -> {
            val stroke = 2.4.dp.toPx()
            listOf(0.22f, 0.5f, 0.78f).forEachIndexed { i, y ->
                val end = if (i == 2) 0.62f else 0.92f
                drawLine(color, Offset(w * 0.08f, h * y), Offset(w * end, h * y), stroke, StrokeCap.Round)
            }
        }
        else -> {
            val full = Path().apply { addOval(Rect(Offset(w * 0.5f, h * 0.5f), w * 0.44f)) }
            val cut = Path().apply { addOval(Rect(Offset(w * 0.7f, h * 0.36f), w * 0.36f)) }
            drawPath(Path.combine(PathOperation.Difference, full, cut), color)
        }
    }
}
