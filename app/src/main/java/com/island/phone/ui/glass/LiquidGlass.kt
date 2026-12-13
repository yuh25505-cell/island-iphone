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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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

@Composable
private fun Modifier.blurredBackdrop(tint: Color): Modifier {
    val backdrop = LocalGlassBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var position by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { position = it.positionInRoot() }
        .drawBehind {
            if (Build.VERSION.SDK_INT >= 31 && backdrop != null) {
                drawBlur(backdrop, blurLayer, position)
                drawRect(tint)
            } else {
                drawRect(tint.copy(alpha = 0.94f))
            }
        }
}

private fun DrawScope.drawBlur(backdrop: GlassBackdrop, blurLayer: GraphicsLayer, position: Offset) {
    val radius = 16.dp.toPx()
    blurLayer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
    blurLayer.record {
        translate(backdrop.origin.x - position.x, backdrop.origin.y - position.y) {
            drawLayer(backdrop.layer)
        }
    }
    drawLayer(blurLayer)
}

// 玻璃按钮、玻璃输入框：模糊 + 一层淡底色 + 上亮下暗的高光细边
@Composable
fun Modifier.liquidGlass(shape: Shape): Modifier {
    val colors = IslandTheme.colors
    val dark = colors.background.luminance() < 0.5f
    val edge = if (dark) {
        listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f))
    } else {
        listOf(colors.separator.copy(alpha = 0.25f), colors.separator)
    }
    return clip(shape)
        .blurredBackdrop(colors.background.copy(alpha = 0.62f))
        .border(0.8.dp, Brush.verticalGradient(edge), shape)
}

// 顶栏的渐变模糊：越往下越淡，直到完全透明
@Composable
fun Modifier.fadingGlass(): Modifier {
    val base = IslandTheme.colors.background
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent),
                blendMode = BlendMode.DstIn,
            )
        }
        .clipToBounds()
        .blurredBackdrop(base.copy(alpha = 0.65f))
}
