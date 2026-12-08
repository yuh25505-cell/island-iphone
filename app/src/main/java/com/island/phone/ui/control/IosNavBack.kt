package com.island.phone.ui.control

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.island.phone.core.theme.IslandTheme

// 所有 App 导航栏两边的统一留白：返回箭头的尖、右上角按钮的外边缘，都离屏幕边 22dp，左右对称。
// 以后想调松一点或紧一点，只改这一个数
val IosNavEdge = 22.dp

// 箭头画布左边空出的一小截（箭头的尖不是贴着画布左边画的），算留白时要扣掉，箭头尖才刚好离屏幕边 IosNavEdge
private val ArrowGlyphInset = 1.2.dp

// 统一的返回箭头：只有一个蓝色箭头，没有文字；点击范围往右多留一点，好点。
// 聊天 App、预设 App 等所有有返回键的页面都用这一个，不再各写各的
@Composable
fun IosNavBackArrow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(start = IosNavEdge - ArrowGlyphInset, end = 24.dp),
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
