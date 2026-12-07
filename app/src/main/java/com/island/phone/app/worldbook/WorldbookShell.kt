package com.island.phone.app.worldbook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

// 世界书 App 页面两边的留白。返回箭头、右上角按钮、内容都贴着这条线，左右才对称
private val EDGE = 20.dp

// 世界书 App 自己的页面外壳，参照苹果「图书」：白底（夜间纯黑），大标题靠左，右上角是带圆底的「⋯」。
// largeTitle 为真时标题大字显示在内容最上面，往上滑才缩到导航栏；fadeTitleAfter 不为空时，导航栏标题等内容滑过这么多 dp 才出现。
// onBack 为空就没有返回键（靠系统自带的侧滑返回）
@Composable
fun WorldbookPage(
    title: String,
    largeTitle: Boolean,
    onBack: (() -> Unit)? = null,
    fadeTitleAfter: Float? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IslandTheme.colors
    val scroll = rememberScrollState()
    val density = LocalDensity.current.density
    val scrolled = scroll.value / density
    val progress = when {
        largeTitle -> ((scrolled - 34f) / 14f).coerceIn(0f, 1f)
        fadeTitleAfter != null -> ((scrolled - fadeTitleAfter) / 14f).coerceIn(0f, 1f)
        else -> 1f
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(44.dp))
            if (largeTitle) {
                BasicText(
                    text = title,
                    modifier = Modifier.padding(start = EDGE, end = EDGE, top = 2.dp, bottom = 16.dp),
                    style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
                )
            }
            content()
            Spacer(Modifier.height(32.dp))
        }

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
                WorldbookBackButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
            }
            if (trailing != null) {
                // 圆按钮的触摸框比圆大一圈，右边补 9dp，圆的右边缘正好落在留白线上
                Box(Modifier.align(Alignment.CenterEnd).padding(end = EDGE - 11.dp)) { trailing() }
            }
        }
    }
}

@Composable
private fun WorldbookBackButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(start = EDGE, end = 24.dp),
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

// 导航栏右上角：圆底里放三个点（图书里的样子）
@Composable
fun WorldbookRoundDots(onClick: () -> Unit) {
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

// 封面下面的小「⋯」
@Composable
fun WorldbookMiniDots(onClick: () -> Unit) {
    val color = IslandTheme.colors.secondaryLabel
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(36.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 16.dp, height = 4.dp)) {
            val r = 1.6.dp.toPx()
            drawCircle(color, r, Offset(r, size.height / 2f))
            drawCircle(color, r, Offset(size.width / 2f, size.height / 2f))
            drawCircle(color, r, Offset(size.width - r, size.height / 2f))
        }
    }
}

// 一本书的封面颜色：按编号从苹果系统色里轮着取，同一本书永远同一个色
@Composable
fun bookColor(seed: Long): Color {
    val c = IslandTheme.colors
    val list = listOf(c.accent, c.orange, c.green, c.purple, c.pink, c.indigo, c.teal, c.red)
    return list[seed.mod(list.size.toLong()).toInt()]
}

// 书的封面：竖版、渐变底、左边一条书脊、衬线书名；停用的书整体变淡。compact 是详情页顶上的小封面
@Composable
fun WorldbookCover(
    name: String,
    color: Color,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(if (compact) 5.dp else 7.dp)
    val spine = if (compact) 5.dp else 8.dp
    Box(
        modifier
            .aspectRatio(0.68f)
            .shadow(if (compact) 3.dp else 5.dp, shape)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.72f)))),
    ) {
        Box(Modifier.fillMaxHeight().width(spine).background(Color.Black.copy(alpha = 0.14f)))
        Box(Modifier.padding(start = spine).fillMaxHeight().width(1.dp).background(Color.White.copy(alpha = 0.3f)))
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = spine + (if (compact) 6.dp else 12.dp), end = if (compact) 8.dp else 14.dp)
                .padding(vertical = if (compact) 10.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                text = name,
                maxLines = if (compact) 3 else 4,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = Color.White,
                    fontSize = if (compact) 13.sp else 18.sp,
                    lineHeight = if (compact) 17.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    textAlign = TextAlign.Center,
                ),
            )
            Spacer(Modifier.weight(1f))
            BookGlyph(color = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(if (compact) 16.dp else 26.dp))
        }
        if (dimmed) {
            Box(Modifier.fillMaxSize().background(IslandTheme.colors.background.copy(alpha = 0.6f)))
        }
    }
}

// 胶囊按钮（详情页的「新建条目」）
@Composable
fun WorldbookPill(text: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .height(32.dp)
            .alpha(if (pressed) 0.6f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.accent)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}
