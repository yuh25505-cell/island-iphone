package com.island.phone.app.chat.conversation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.R
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// 对话页的气泡零件（照苹果「信息」）：我的蓝色在右，对方浅灰在左；一串连续消息只有最后一条带尾巴和头像。
// 气泡做成独立组件，后面查岗、一起听直接拿来用

private val TAIL_WIDTH = 6.dp
private const val AVATAR_DP = 30

// 气泡形状：圆角 18 的长条，要尾巴时在下角多出一个弯钩
class ChatBubbleShape(private val mine: Boolean, private val tail: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val d = density.density
        val w = size.width
        val h = size.height
        val tw = TAIL_WIDTH.value * d
        val radius = minOf(18f * d, h / 2f)
        val body = Path().apply {
            val left = if (mine) 0f else tw
            val right = if (mine) w - tw else w
            addRoundRect(RoundRect(left, 0f, right, h, CornerRadius(radius, radius)))
        }
        if (!tail || h < 24f * d) return Outline.Generic(body)
        val edge = w - tw
        fun x(v: Float) = if (mine) v else w - v
        val hook = Path().apply {
            moveTo(x(edge - 12f * d), h - 16f * d)
            lineTo(x(edge), h - 16f * d)
            cubicTo(x(edge), h - 8f * d, x(edge + 2f * d), h - 2f * d, x(w), h)
            cubicTo(x(edge - 3f * d), h, x(edge - 9f * d), h - 0.5f * d, x(edge - 12f * d), h - 3f * d)
            close()
        }
        val merged = Path().apply { op(body, hook, PathOperation.Union) }
        return Outline.Generic(merged)
    }
}

// 气泡里引用块显示的内容：作者加被引用的那一句
class ChatQuoteView(val author: String, val text: String)

// 一行消息：对方的左边带头像位（只有一串的最后一条真的画头像），气泡内容由调用的人传进来
@Composable
fun ChatMessageRow(
    mine: Boolean,
    showAvatar: Boolean,
    topGap: Dp,
    avatarPath: String,
    name: String,
    bubble: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = topGap),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!mine) {
            if (showAvatar) {
                AvatarCircle(source = avatarPath, name = name, size = AVATAR_DP.dp)
            } else {
                Spacer(Modifier.width(AVATAR_DP.dp))
            }
            Spacer(Modifier.width(2.dp))
        }
        bubble()
    }
}

@Composable
fun ChatTextBubble(
    text: String,
    mine: Boolean,
    tail: Boolean,
    maxWidth: Dp,
    flash: Boolean,
    quote: ChatQuoteView?,
    onQuoteClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val density = LocalDensity.current
    val background = if (mine) colors.accent else colors.gray5
    val foreground = if (mine) Color.White else colors.label
    val shape = remember(mine, tail) { ChatBubbleShape(mine, tail) }
    val longPress by rememberUpdatedState(onLongPress)
    val quoteClick by rememberUpdatedState(onQuoteClick)
    val flashAlpha by animateFloatAsState(if (flash) 0.35f else 0f, tween(300), label = "bubbleFlash")
    var quoteHeightPx by remember { mutableStateOf(0) }
    val topPadPx = with(density) { 8.dp.toPx() }
    val hasQuote = quote != null
    Box(
        Modifier
            .widthIn(max = maxWidth)
            .background(background, shape)
            .background((if (mine) Color.White else colors.accent).copy(alpha = flashAlpha), shape)
            .pointerInput(hasQuote) {
                detectTapGestures(
                    onLongPress = { longPress() },
                    onTap = { offset ->
                        if (hasQuote && offset.y <= topPadPx + quoteHeightPx) quoteClick()
                    },
                )
            }
            .padding(
                start = if (mine) 12.dp else 12.dp + TAIL_WIDTH,
                end = if (mine) 12.dp + TAIL_WIDTH else 12.dp,
                top = 8.dp,
                bottom = 8.dp,
            ),
    ) {
        Column {
            if (quote != null) {
                val quoteShape = RoundedCornerShape(8.dp)
                Column(
                    Modifier
                        .onSizeChanged { quoteHeightPx = it.height }
                        .clip(quoteShape)
                        .background(if (mine) Color.White.copy(alpha = 0.22f) else colors.label.copy(alpha = 0.08f))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    BasicText(
                        text = quote.author,
                        maxLines = 1,
                        style = TextStyle(
                            color = if (mine) Color.White else colors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    BasicText(
                        text = quote.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = if (mine) Color.White.copy(alpha = 0.85f) else colors.secondaryLabel,
                            fontSize = 13.sp,
                        ),
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            BasicText(text = text, style = TextStyle(color = foreground, fontSize = 17.sp, lineHeight = 22.sp))
        }
    }
}

// 图片消息：圆角图片，先按存好的「宽 x 高」把位置占好再加载，滚动不抖；没加载出来时显示灰底
private val IMAGE_SHAPE = RoundedCornerShape(16.dp)

@Composable
fun ChatImageBubble(
    path: String?,
    sizeText: String,
    width: Dp,
    flash: Boolean,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val density = LocalDensity.current
    val ratio = remember(sizeText) { parseRatio(sizeText) }
    val height = width / ratio
    val targetPx = with(density) { width.roundToPx() }
    val longPress by rememberUpdatedState(onLongPress)
    val flashAlpha by animateFloatAsState(if (flash) 0.35f else 0f, tween(300), label = "imageFlash")
    val bitmap by produceState<ImageBitmap?>(initialValue = ChatImageCache.peek(path, targetPx), path, targetPx) {
        if (value == null && !path.isNullOrEmpty()) {
            value = withContext(Dispatchers.IO) { ChatImageCache.load(path, targetPx) }
        }
    }
    Box(
        Modifier
            .size(width = width, height = height)
            .clip(IMAGE_SHAPE)
            .background(colors.gray5)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { longPress() }) },
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (flashAlpha > 0f) {
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flashAlpha)))
        }
    }
}

// “宽 x 高”的比例，限在 0.6 到 1.8 之间，太细长的图裁掉一点
private fun parseRatio(sizeText: String): Float {
    val parts = sizeText.split('x')
    val w = parts.getOrNull(0)?.toFloatOrNull() ?: return 1f
    val h = parts.getOrNull(1)?.toFloatOrNull() ?: return 1f
    if (w <= 0f || h <= 0f) return 1f
    return (w / h).coerceIn(0.6f, 1.8f)
}

// 居中的灰色一行：撤回提示等系统提示
@Composable
fun ChatSystemLine(text: String) {
    BasicText(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
        style = TextStyle(color = IslandTheme.colors.secondaryLabel, fontSize = 13.sp, textAlign = TextAlign.Center),
    )
}

// 时间分隔：今天显示「今天 14:32」，昨天「昨天 14:32」，今年更早「12月3日 14:32」，往年带年份
@Composable
fun ChatTimeSeparator(millis: Long) {
    val zone = ZoneId.systemDefault()
    val moment = Instant.ofEpochMilli(millis).atZone(zone)
    val day = moment.toLocalDate()
    val today = LocalDate.now(zone)
    val hm = "%02d:%02d".format(moment.hour, moment.minute)
    val text = when {
        day == today -> stringResource(R.string.chat_conv_today, hm)
        day == today.minusDays(1) -> stringResource(R.string.chat_conv_yesterday, hm)
        day.year == today.year -> stringResource(R.string.chat_conv_date, day.monthValue, day.dayOfMonth, hm)
        else -> stringResource(R.string.chat_conv_date_year, day.year, day.monthValue, day.dayOfMonth, hm)
    }
    BasicText(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
        style = TextStyle(
            color = IslandTheme.colors.secondaryLabel,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        ),
    )
}

// 列表没在最底下时，右下角的圆形「回到底部」按钮
@Composable
fun ChatToBottomButton(visible: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.8f),
        exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.8f),
    ) {
        val tint = colors.accent
        Box(
            Modifier
                .size(40.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(colors.secondaryBackground)
                .border(0.5.dp, colors.separator, CircleShape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp)) {
                val stroke = 2.2.dp.toPx()
                val w = size.width
                val h = size.height
                drawLine(tint, Offset(w * 0.15f, h * 0.35f), Offset(w * 0.5f, h * 0.7f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.5f, h * 0.7f), Offset(w * 0.85f, h * 0.35f), stroke, StrokeCap.Round)
            }
        }
    }
}
