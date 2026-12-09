package com.island.phone.app.chat.conversation.input

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import kotlinx.coroutines.delay

// 长文全屏编辑：盖在整个对话页上面的一页。这里回车是换行；左上「取消」把写的字送回输入框，右上「发送」把整段发出。
// 从中间淡入出来，不是从底下升起的抽屉
@Composable
fun LongTextEditor(
    visible: Boolean,
    initial: String,
    sendText: String,
    cancelText: String,
    onSend: (String) -> Unit,
    onCancel: (String) -> Unit,
) {
    val colors = IslandTheme.colors
    var text by remember(visible) { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(visible) {
        if (visible) {
            delay(80)
            runCatching { focus.requestFocus() }
        }
    }
    BackHandler(enabled = visible) { onCancel(text) }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.96f),
        exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.96f),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .pointerInput(Unit) { detectTapGestures { } }
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Box(Modifier.fillMaxWidth().height(48.dp)) {
                val cancelSource = remember { MutableInteractionSource() }
                BasicText(
                    text = cancelText,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .clickable(interactionSource = cancelSource, indication = null) { onCancel(text) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    style = TextStyle(color = colors.accent, fontSize = 17.sp),
                )
                val canSend = text.isNotBlank()
                val sendSource = remember { MutableInteractionSource() }
                BasicText(
                    text = sendText,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .alpha(if (canSend) 1f else 0.35f)
                        .clickable(enabled = canSend, interactionSource = sendSource, indication = null) { onSend(text) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    style = TextStyle(color = colors.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(colors.separator),
                )
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = TextStyle(color = colors.label, fontSize = 17.sp, lineHeight = 24.sp),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp)
                    .focusRequester(focus),
            )
        }
    }
}
