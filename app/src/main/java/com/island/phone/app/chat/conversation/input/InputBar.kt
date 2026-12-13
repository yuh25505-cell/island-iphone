package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.R
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.glass.liquidGlass

// 对话页底部输入栏（照苹果「信息」）：左边玻璃圆形「＋」，中间玻璃药丸形输入框，表情按钮藏在输入框里靠右（看不见但能点），最右边玻璃圆形「回复」按钮（向上箭头，回复中换成停止方块）。
// 整条没有底色，消息能从下面透出来。
// 输入框里按回车 = 把这段文字发出去（只发，不让对方回复）；「回复」按钮才让对方生成回复。
// 自动回复倒计时不显示，倒计时中长按「回复」仍然出选项。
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
    onReplyLongPress: (() -> Unit)? = null,
) {
    val colors = IslandTheme.colors
    val replying = replyText == stringResource(R.string.chat_conv_stop)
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

    Column(Modifier.fillMaxWidth()) {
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
                    .liquidGlass(fieldShape)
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
                                .clickable(interactionSource = expandSource, indication = null, onClick = onExpand),
                            contentAlignment = Alignment.Center,
                        ) {
                            InputGlyphIcon(InputGlyph.Expand, colors.secondaryLabel, Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    HiddenEmojiButton(onEmoji)
                }
            }
            Spacer(Modifier.width(8.dp))
            var replyPressed by remember { mutableStateOf(false) }
            val latestReply by rememberUpdatedState(onReply)
            val latestLongPress by rememberUpdatedState(onReplyLongPress)
            Box(
                Modifier
                    .size(40.dp)
                    .alpha(if (!replyEnabled) 0.35f else if (replyPressed) 0.4f else 1f)
                    .liquidGlass(CircleShape)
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
                    },
                contentAlignment = Alignment.Center,
            ) {
                val tint = colors.accent
                Canvas(Modifier.size(18.dp)) {
                    if (replying) {
                        val side = size.width * 0.62f
                        drawRoundRect(
                            tint,
                            topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f),
                            size = Size(side, side),
                            cornerRadius = CornerRadius(2.5.dp.toPx()),
                        )
                    } else {
                        val line = 2.4.dp.toPx()
                        val c = size.width / 2f
                        drawLine(tint, Offset(c, size.height - line / 2f), Offset(c, line / 2f), line, StrokeCap.Round)
                        drawLine(tint, Offset(c - size.width * 0.34f, size.height * 0.42f), Offset(c, line / 2f), line, StrokeCap.Round)
                        drawLine(tint, Offset(c + size.width * 0.34f, size.height * 0.42f), Offset(c, line / 2f), line, StrokeCap.Round)
                    }
                }
            }
        }
    }
}

// 左边的玻璃圆形「＋」：外面只有按钮这一圈，里面只画十字
@Composable
private fun PlusCircleButton(tint: Color, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .size(40.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .liquidGlass(CircleShape)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val line = 2.2.dp.toPx()
            val c = size.width / 2f
            drawLine(tint, Offset(line, c), Offset(size.width - line, c), line, StrokeCap.Round)
            drawLine(tint, Offset(c, line), Offset(c, size.height - line), line, StrokeCap.Round)
        }
    }
}

// 输入框里靠右的表情按钮：图标藏起来，点这个位置照样开关表情面板
@Composable
private fun HiddenEmojiButton(onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(28.dp)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    )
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
