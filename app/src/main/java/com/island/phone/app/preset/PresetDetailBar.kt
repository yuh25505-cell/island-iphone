package com.island.phone.app.preset

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.control.IosNavBackArrow
import com.island.phone.ui.control.IosNavEdge

// 预设详情页顶上那条导航栏（参照快捷指令的编辑页）：
// 左边返回箭头、右边圆底「⋯」，都离屏幕边缘 IosNavEdge，左右对称；中间是预设名字，点一下改名
@Composable
fun PresetDetailBar(
    title: String,
    onBack: () -> Unit,
    onTitleClick: () -> Unit,
    onDots: () -> Unit,
) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth().height(44.dp)) {
        IosNavBackArrow(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
        BasicText(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 96.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTitleClick),
            style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
        )
        Box(Modifier.align(Alignment.CenterEnd).padding(end = IosNavEdge - 11.dp)) {
            DetailRoundDots(onClick = onDots)
        }
    }
}

@Composable
private fun DetailRoundDots(onClick: () -> Unit) {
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
                .background(colors.fill, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(width = 14.dp, height = 4.dp)) {
                val r = 1.6.dp.toPx()
                drawCircle(colors.accent, r, Offset(r, size.height / 2f))
                drawCircle(colors.accent, r, Offset(size.width / 2f, size.height / 2f))
                drawCircle(colors.accent, r, Offset(size.width - r, size.height / 2f))
            }
        }
    }
}
