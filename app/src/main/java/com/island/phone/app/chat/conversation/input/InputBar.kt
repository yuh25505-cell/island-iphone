package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

// 对话页底部输入栏（照苹果「信息」）：左边带细边的圆形「＋」，中间药丸形输入框，表情按钮放在输入框里靠右，最右边「回复」按钮。
// 输入框里按回车 = 把这段文字发出去（只发，不让对方回复）；「回复」按钮才让对方生成回复。
// 自动回复在倒计时时，「回复」按钮四周有一圈慢慢变短的细环（countdown 是剩余比例），长按按钮出选项。
// 文字超过一行时输入框里出现展开图标，点开是全屏编辑；有引用时输入栏上方多一条引用条。
// 键盘一收起，输入框就失去焦点、光标消失；只有用户点了输入框才会有光标和键盘
@Composable
fun InputBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    replyText: String,
    replyEnabled: Boolean,
    onReply: () -> Unit,
    focusRequester: FocusRequester,
    plusActive: Boolean,
    emojiActive: Boolean,
    onPlus: () -> Unit,
    onEmoji: () -> Unit,
    onFieldTap: () -> Unit,
    onExpand: () -> Unit,
    quoteAuthor: String?,
    quoteText: String,
    onCancelQuote: () -> Unit,
    countdown: Float? = null,
    onReplyLongPress: (() -> Unit)? = null,
) {
    val colors = IslandTheme.colors
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val imeInsets = WindowInsets.ime
    val fieldShape = RoundedCornerShape(20.dp)
    var boxWidthPx by remember { mutableStateOf(0) }
    var textWidthPx by remember { mutableStateOf(0) }
    val padPx = with(density) { 66.dp.toPx() }
    val showExpand = value.contains('\n') || (boxWidthPx > 0 && textWidthPx > boxWidthPx - padPx - 1f)

    val fieldSource = remember { MutableInteractionSource() }
    val latestTap by rememberUpdatedState(onFieldTap)
    LaunchedEffect(fieldSource) {
        fieldSource.interactions.collect { if (it is PressInteraction.Release) latestTap() }
    }

    // 键盘从有变到没有（点收起、返回键、点空白处）时，输入框放掉焦点，光标跟着消失
    LaunchedEffect(Unit) {
        var wasShown = false
        snapshotFlow { imeInsets.getBottom(density) > 0 }.collect { shown ->
            if (wasShown && !shown) focusManager.clearFocus()
            wasShown = shown
        }
    }

    Column(Modifier.fillMaxWidth().background(colors.background)) {
        if (quoteAuthor != null) {
            QuoteStrip(author = quoteAuthor, text = quoteText, onCancel = onCancelQuote)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlusCircleButton(if (plusActive) colors.accent else colors.label, onPlus)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(fieldShape)
                    .border(0.5.dp, colors.separator, fieldShape)
                    .onSizeChanged { boxWidthPx = it.width }
                    .padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.label, fontSize = 17.sp),
                        cursorBrush = SolidColor(colors.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSend() }, onDone = { onSend() }),
                        interactionSource = fieldSource,
                        onTextLayout = { layout ->
                            textWidthPx = if (layout.lineCount > 0) layout.getLineRight(0).toInt() else 0
                        },
                        modifier = Modifier.weight(1f).focusRequester(focusRequester),
                    )
                    if (showExpand) {
                        Spacer(Modifier.width(8.dp))
                        val expandSource = remember { MutableInteractionSource() }
                        val expandPressed by expandSource.collectIsPressedAsState()
                        Box(
                            Modifier
                                .size(24.dp)
                                .alpha(if (expandPressed) 0.4f else 1f)
                                .clickable(interactionSource = expandSource, indication = null, onClick = expandClick(onExpand)),
                            contentAlignment = Alignment.Center,
                        ) {
                            InputGlyphIcon(InputGlyph.Expand, colors.secondaryLabel, Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    FieldEmojiButton(if (emojiActive) colors.accent else colors.secondaryLabel, onEmoji)
                }
            }
            Spacer(Modifier.width(6.dp))
            var replyPressed by remember { mutableStateOf(false) }
            val latestReply by rememberUpdatedState(onReply)
            val latestLongPress by rememberUpdatedState(onReplyLongPress)
            Box(
                Modifier
                    .countdownRing(countdown, colors.accent)
                    .padding(3.dp)
                    .height(36.dp)
                    .alpha(if (!replyEnabled) 0.35f else if (replyPressed) 0.6f else 1f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.accent)
                    .pointerInput(replyEnabled) {
                        if (replyEnabled) {
                            detectTapGestures(
                                onPress = {
                                    replyPressed = true
                                    tryAwaitRelease()
                                    replyPressed = false
                                },
                                onLongPress = { latestLongPress?.invoke() },
                                onTap = { latestReply() },
                            )
                        }
                    }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = replyText,
                    style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}

private fun expandClick(action: () -> Unit): () -> Unit = action

// 「回复」按钮四周的细环：fraction 从 1 慢慢变到 0，没在倒计时（null）就不画
private fun Modifier.countdownRing(fraction: Float?, color: Color): Modifier =
    if (fraction == null) {
        this
    } else {
        drawBehind {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2f
            val radius = (size.height - stroke) / 2f
            val path = Path().apply {
                addRoundRect(
                    RoundRect(inset, inset, size.width - inset, size.height - inset, CornerRadius(radius, radius)),
                )
            }
            val measure = PathMeasure()
            measure.setPath(path, false)
            val part = Path()
            measure.getSegment(0f, measure.length * fraction.coerceIn(0f, 1f), part, true)
            drawPath(part, color, style = Stroke(width = stroke, cap = StrokeCap.Round))
        }
    }

// 左边带细边的圆形「＋」
@Composable
private fun PlusCircleButton(tint: Color, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(40.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clip(CircleShape)
            .border(0.5.dp, colors.separator, CircleShape)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        InputGlyphIcon(InputGlyph.Plus, tint, Modifier.size(24.dp))
    }
}

// 输入框里靠右的表情按钮
@Composable
private fun FieldEmojiButton(tint: Color, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(28.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        InputGlyphIcon(InputGlyph.Smile, tint, Modifier.size(24.dp))
    }
}

// 输入栏上方的引用条：左边一道色条，作者加被引用的那一句，右边一个叉取消引用
@Composable
private fun QuoteStrip(author: String, text: String, onCancel: () -> Unit) {
    val colors = IslandTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, top = 7.dp)
            .clip(shape)
            .background(colors.gray5)
            .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(30.dp).clip(RoundedCornerShape(2.dp)).background(colors.accent))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = author,
                maxLines = 1,
                style = TextStyle(color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            )
            BasicText(
                text = text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
            )
        }
        val source = remember { MutableInteractionSource() }
        Box(
            Modifier
                .size(32.dp)
                .clickable(interactionSource = source, indication = null, onClick = onCancel),
            contentAlignment = Alignment.Center,
        ) {
            InputGlyphIcon(InputGlyph.Close, colors.secondaryLabel, Modifier.size(22.dp))
        }
    }
}
