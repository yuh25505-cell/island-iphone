package com.island.phone.app.preset

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.control.IosNavBackArrow
import com.island.phone.ui.control.IosNavEdge

// 预设 App 页面内容两边的留白。内容、大标题贴着这条线；导航栏里的返回箭头和右上角按钮用统一的 IosNavEdge，左右对称
val PresetEdge = 16.dp

// 预设 App 自己的页面外壳：浅灰底（夜间纯黑），大标题靠左，右上角是蓝色圆底的「＋」。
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
                IosNavBackArrow(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
            }
            if (trailing != null) {
                // 圆按钮的触摸框比圆大一圈，右边补一点，圆的右边缘正好落在导航栏的统一留白线上
                Box(Modifier.align(Alignment.CenterEnd).padding(end = IosNavEdge - 11.dp)) { trailing() }
            }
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
