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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetScene

// 预设 App 页面两边的留白。返回箭头、右上角按钮、内容都贴着这条线，左右才对称
val PresetEdge = 16.dp

// 预设 App 自己的页面外壳，参照苹果「快捷指令」：浅灰底（夜间纯黑），大标题靠左，右上角是蓝色圆底的「＋」。
// 往上滑，大标题缩成导航栏中间的小标题。onBack 为空就没有返回键（靠系统自带的侧滑返回）
@Composable
fun PresetPage(
    title: String,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IslandTheme.colors
    val scroll = rememberScrollState()
    val density = LocalDensity.current.density
    val progress = (((scroll.value / density) - 34f) / 14f).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(44.dp))
            BasicText(
                text = title,
                modifier = Modifier.padding(start = PresetEdge, end = PresetEdge, top = 2.dp, bottom = 12.dp),
                style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
            )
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
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .alpha(progress)
                    .background(colors.separator),
            )
            Box(Modifier.fillMaxSize().alpha(progress), contentAlignment = Alignment.Center) {
                BasicText(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 96.dp),
                    style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            if (onBack != null) {
                PresetBackButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
            }
            if (trailing != null) {
                // 圆按钮的触摸框比圆大一圈，右边补 5dp，圆的右边缘正好落在留白线上
                Box(Modifier.align(Alignment.CenterEnd).padding(end = PresetEdge - 11.dp)) { trailing() }
            }
        }
    }
}

@Composable
private fun PresetBackButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(start = PresetEdge, end = 24.dp),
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

// 导航栏右上角：蓝色圆底里一个白色「＋」
@Composable
fun PresetPlusButton(onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(52.dp, 44.dp)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .alpha(if (pressed) 0.5f else 1f)
                .background(colors.accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(14.dp)) {
                val w = 2.dp.toPx()
                drawLine(Color.White, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), w, StrokeCap.Round)
                drawLine(Color.White, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), w, StrokeCap.Round)
            }
        }
    }
}

// 分组标题：场景名
@Composable
fun PresetSectionTitle(text: String) {
    BasicText(
        text = text,
        modifier = Modifier.padding(start = PresetEdge, end = PresetEdge, top = 8.dp, bottom = 10.dp),
        style = TextStyle(color = IslandTheme.colors.label, fontSize = 20.sp, fontWeight = FontWeight.Bold),
    )
}

@Composable
private fun sceneColor(scene: String): Color {
    val c = IslandTheme.colors
    return when (scene) {
        PresetScene.CHAT -> c.green
        PresetScene.MEET -> c.pink
        PresetScene.MEMORY_SUMMARY -> c.orange
        else -> c.indigo
    }
}

// 一套预设的方块（参照快捷指令）：场景色渐变底，左上角场景图标，右上角「⋯」，左下角名称，名称下面是条目数。
// 点一下进详情，长按或点「⋯」出操作表
@Composable
fun PresetTile(
    data: PresetCardData,
    onTap: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = data.profile
    val color = sceneColor(profile.scene)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(120),
        label = "presetTile",
    )
    val tapNow by rememberUpdatedState(onTap)
    val menuNow by rememberUpdatedState(onMenu)
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier
            .height(104.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.82f))))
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
        Column(Modifier.fillMaxSize().padding(start = 14.dp, top = 10.dp, bottom = 12.dp, end = 2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(24.dp)) { drawSceneGlyph(profile.scene) }
                Spacer(Modifier.weight(1f))
                PresetTileDots(onClick = onMenu)
            }
            Spacer(Modifier.weight(1f))
            BasicText(
                text = profile.name,
                modifier = Modifier.padding(end = 12.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = "${data.itemCount} 个条目",
                    maxLines = 1,
                    style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp),
                )
                if (profile.inUse) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.28f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        BasicText(
                            text = "使用中",
                            maxLines = 1,
                            style = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetTileDots(onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(36.dp)
            .alpha(if (pressed) 0.5f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 16.dp, height = 4.dp)) {
            val r = 1.6.dp.toPx()
            drawCircle(Color.White, r, Offset(r, size.height / 2f))
            drawCircle(Color.White, r, Offset(size.width / 2f, size.height / 2f))
            drawCircle(Color.White, r, Offset(size.width - r, size.height / 2f))
        }
    }
}

// 四个场景各画一个白色线条图标：聊天是气泡，相遇是两个相叠的圆，总结是三条横线，栖迟是月牙
private fun DrawScope.drawSceneGlyph(scene: String) {
    val w = size.width
    val h = size.height
    val line = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (scene) {
        PresetScene.CHAT -> {
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(w * 0.08f, h * 0.14f),
                size = Size(w * 0.84f, h * 0.58f),
                cornerRadius = CornerRadius(w * 0.22f),
                style = line,
            )
            val tail = Path().apply {
                moveTo(w * 0.3f, h * 0.72f)
                lineTo(w * 0.24f, h * 0.9f)
                lineTo(w * 0.46f, h * 0.72f)
            }
            drawPath(tail, Color.White, style = line)
        }
        PresetScene.MEET -> {
            drawCircle(Color.White, w * 0.27f, Offset(w * 0.36f, h * 0.5f), style = line)
            drawCircle(Color.White, w * 0.27f, Offset(w * 0.64f, h * 0.5f), style = line)
        }
        PresetScene.MEMORY_SUMMARY -> {
            listOf(0.26f, 0.5f, 0.74f).forEachIndexed { i, y ->
                val end = if (i == 2) 0.6f else 0.88f
                drawLine(Color.White, Offset(w * 0.12f, h * y), Offset(w * end, h * y), 1.8.dp.toPx(), StrokeCap.Round)
            }
        }
        else -> {
            drawArc(
                color = Color.White,
                startAngle = 50f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = Offset(w * 0.1f, h * 0.12f),
                size = Size(w * 0.72f, h * 0.76f),
                style = line,
            )
            drawCircle(Color.White, w * 0.07f, Offset(w * 0.8f, h * 0.24f))
        }
    }
}
