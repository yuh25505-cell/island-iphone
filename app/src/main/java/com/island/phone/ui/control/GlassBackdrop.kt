package com.island.phone.ui.control

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize

// 毛玻璃条（私聊页专用）：加在「消息列表那一层」上，把列表内容录下来，在顶部和底部两条区域里再画一份模糊的。
// 模糊的强度从屏幕边缘往里慢慢变淡（渐变模糊），再盖一层底色渐变保证文字看得清。
// 安卓 12（接口 31）以上才有真模糊，再老的系统只保留底色渐变。
// top：顶部条的高度（像素，从屏幕最上面算起）；bottom：底部条的高度；bottomInset：底部条下面还要留出多少像素（面板、键盘占的地方）
@Composable
fun Modifier.glassBackdrop(
    top: () -> Float,
    bottom: () -> Float,
    bottomInset: () -> Float,
    tint: Color,
    blurRadius: Dp = 22.dp,
): Modifier {
    val radiusPx = with(LocalDensity.current) { blurRadius.toPx() }
    val source = rememberGraphicsLayer()
    val topLayer = rememberGraphicsLayer()
    val bottomLayer = rememberGraphicsLayer()
    val blurOn = Build.VERSION.SDK_INT >= 31
    SideEffect {
        if (blurOn) {
            for (layer in listOf(topLayer, bottomLayer)) {
                layer.renderEffect = BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
                layer.compositingStrategy = CompositingStrategy.Offscreen
                layer.clip = true
            }
        }
    }
    return this.drawWithContent {
        source.record(this, layoutDirection, IntSize(size.width.toInt(), size.height.toInt())) {
            this@drawWithContent.drawContent()
        }
        drawLayer(source)
        val t = top()
        if (t > 1f) drawGlassBand(source, topLayer, 0f, t, true, tint, blurOn)
        val b = bottom()
        if (b > 1f) drawGlassBand(source, bottomLayer, size.height - bottomInset() - b, b, false, tint, blurOn)
    }
}

private fun DrawScope.drawGlassBand(
    source: GraphicsLayer,
    band: GraphicsLayer,
    y: Float,
    height: Float,
    strongAtTop: Boolean,
    tint: Color,
    blurOn: Boolean,
) {
    val w = size.width.toInt()
    val h = height.toInt()
    if (w <= 0 || h <= 0) return
    if (blurOn) {
        band.record(this, layoutDirection, IntSize(w, h)) {
            translate(left = 0f, top = -y) { drawLayer(source) }
            drawRect(
                brush = Brush.verticalGradient(
                    colors = if (strongAtTop) listOf(Color.Black, Color.Transparent) else listOf(Color.Transparent, Color.Black),
                    startY = 0f,
                    endY = h.toFloat(),
                ),
                blendMode = BlendMode.DstIn,
            )
        }
        translate(left = 0f, top = y) { drawLayer(band) }
    }
    val strong = tint.copy(alpha = if (blurOn) 0.72f else 0.94f)
    val none = tint.copy(alpha = 0f)
    drawRect(
        brush = Brush.verticalGradient(
            colors = if (strongAtTop) listOf(strong, none) else listOf(none, strong),
            startY = y,
            endY = y + height,
        ),
        topLeft = Offset(0f, y),
        size = Size(size.width, height),
    )
}
