package com.island.phone.app.yunian

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

// 屿年页面两边的留白，返回箭头、内容都贴着这条线
val YUNIAN_EDGE = 20.dp

// 屿年 App 自己的页面外壳：白底（夜间纯黑），整页是一条可以滑动的长列表。
// 大标题是列表的第一项，往上滑过一点后，标题才缩到顶上的导航栏里。
// onBack 为空就没有返回键（靠系统自带的侧滑返回）
@Composable
fun YunianPage(
    title: String,
    listState: LazyListState,
    onBack: (() -> Unit)?,
    trailing: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val colors = IslandTheme.colors
    val density = LocalDensity.current.density
    val progress by remember(listState) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (((listState.firstVisibleItemScrollOffset / density) - 34f) / 14f).coerceIn(0f, 1f)
            }
        }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(colors.background)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = top + 44.dp, bottom = bottom + 32.dp),
            content = content,
        )

        Box(
            Modifier
                .fillMaxWidth()
                .background(colors.background.copy(alpha = progress))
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
                YunianBackButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
            }
            if (trailing != null) {
                Box(Modifier.align(Alignment.CenterEnd).padding(end = YUNIAN_EDGE - 11.dp)) { trailing() }
            }
        }
    }
}

// 右上角带圆底的「⋯」按钮，点了弹出右上角菜单
@Composable
fun YunianMoreButton(onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dot = colors.accent
    Box(Modifier.padding(horizontal = 11.dp).height(44.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(30.dp)
                .alpha(if (pressed) 0.4f else 1f)
                .clip(CircleShape)
                .background(colors.fill)
                .clickable(interactionSource = source, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                val radius = 1.7.dp.toPx()
                val y = size.height * 0.5f
                drawCircle(dot, radius, Offset(size.width * 0.16f, y))
                drawCircle(dot, radius, Offset(size.width * 0.5f, y))
                drawCircle(dot, radius, Offset(size.width * 0.84f, y))
            }
        }
    }
}

@Composable
private fun YunianBackButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(start = YUNIAN_EDGE, end = 24.dp),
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
