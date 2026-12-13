package com.island.phone.ui.glass

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.island.phone.core.theme.IslandTheme

// 苹果 26 风格的液态玻璃：先把后面的内容录下来，玻璃控件再把自己背后那一块模糊后画出来。
// 安卓 12 以下系统做不了实时模糊，退回成几乎不透明的底色
class GlassBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

val LocalGlassBackdrop = compositionLocalOf<GlassBackdrop?> { null }

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

// 放在会被透出来的内容上
fun Modifier.glassSource(backdrop: GlassBackdrop, background: Color): Modifier =
    onGloballyPositioned { backdrop.origin = it.positionInRoot() }
        .drawWithContent {
            backdrop.layer.record {
                drawRect(background)
                this@drawWithContent.drawContent()
            }
            drawLayer(backdrop.layer)
        }

private fun DrawScope.drawBlur(
    backdrop: GlassBackdrop,
    blurLayer: GraphicsLayer,
    position: Offset,
    blur: Dp,
) {
    val radius = blur.toPx()
    blurLayer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
    blurLayer.record {
        translate(backdrop.origin.x - position.x, backdrop.origin.y - position.y) {
            drawLayer(backdrop.layer)
        }
    }
    drawLayer(blurLayer)
}

// 玻璃按钮、玻璃输入框：轻模糊（能看出后面是什么）+ 一层淡底色 + 高光细边。
// seeThrough = false 用在顶栏里的按钮：顶栏背后已经是渐变模糊，按钮不再自己去透消息，只在渐变模糊上盖一层玻璃底色
@Composable
fun Modifier.liquidGlass(shape: Shape, seeThrough: Boolean = true): Modifier {
    val colors = IslandTheme.colors
    val dark = colors.background.luminance() < 0.5f
    val edge = if (dark) {
        listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f))
    } else {
        listOf(colors.separator.copy(alpha = 0.25f), colors.separator)
    }
    val tintAlpha = when {
        !seeThrough -> if (dark) 0.5f else 0.45f
        else -> if (dark) 0.4f else 0.34f
    }
    val tint = colors.background.copy(alpha = tintAlpha)
    val backdrop = LocalGlassBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var position by remember { mutableStateOf(Offset.Zero) }
    return clip(shape)
        .onGloballyPositioned { position = it.positionInRoot() }
        .drawBehind {
            if (!seeThrough) {
                drawRect(tint)
            } else if (Build.VERSION.SDK_INT >= 31 && backdrop != null) {
                drawBlur(backdrop, blurLayer, position, 1.5.dp)
                drawRect(tint)
            } else {
                drawRect(tint.copy(alpha = 0.94f))
            }
        }
        .border(0.8.dp, Brush.verticalGradient(edge), shape)
}

// 顶栏的渐变模糊：三层模糊叠起来，越靠上越糊，往下一点点变清楚，中间没有分界线
@Composable
fun Modifier.fadingGlass(): Modifier {
    val colors = IslandTheme.colors
    val base = colors.background
    val backdrop = LocalGlassBackdrop.current
    val soft = rememberGraphicsLayer()
    val middle = rememberGraphicsLayer()
    val strong = rememberGraphicsLayer()
    var position by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { position = it.positionInRoot() }
        .clipToBounds()
        .drawBehind {
            val blurOn = Build.VERSION.SDK_INT >= 31 && backdrop != null
            if (Build.VERSION.SDK_INT >= 31 && backdrop != null) {
                drawFadingBlur(backdrop, soft, position, 1.dp, 1f)
                drawFadingBlur(backdrop, middle, position, 2.5.dp, 0.8f)
                drawFadingBlur(backdrop, strong, position, 5.dp, 0.6f)
            }
            val alphas = if (blurOn) {
                floatArrayOf(0.9f, 0.76f, 0.46f, 0.2f, 0.05f)
            } else {
                floatArrayOf(0.97f, 0.93f, 0.75f, 0.4f, 0.1f)
            }
            drawRect(
                Brush.verticalGradient(
                    0f to base.copy(alpha = alphas[0]),
                    0.3f to base.copy(alpha = alphas[1]),
                    0.55f to base.copy(alpha = alphas[2]),
                    0.75f to base.copy(alpha = alphas[3]),
                    0.9f to base.copy(alpha = alphas[4]),
                    1f to base.copy(alpha = 0f),
                ),
            )
        }
}

// 画一层模糊，再用渐变把下边柔和地擦掉；end 是这一层在顶栏高度的几成处完全消失
private fun DrawScope.drawFadingBlur(
    backdrop: GlassBackdrop,
    layer: GraphicsLayer,
    position: Offset,
    blur: Dp,
    end: Float,
) {
    val canvas = drawContext.canvas
    canvas.saveLayer(size.toRect(), Paint())
    drawBlur(backdrop, layer, position, blur)
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.Black,
            0.35f to Color.Black,
            0.57f to Color.Black.copy(alpha = 0.75f),
            0.74f to Color.Black.copy(alpha = 0.4f),
            0.88f to Color.Black.copy(alpha = 0.12f),
            1f to Color.Transparent,
            startY = 0f,
            endY = size.height * end,
        ),
        blendMode = BlendMode.DstIn,
    )
    canvas.restore()
}
