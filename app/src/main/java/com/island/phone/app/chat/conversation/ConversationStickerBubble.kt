package com.island.phone.app.chat.conversation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.island.phone.app.chat.sticker.StickerAnimatedImage
import com.island.phone.core.theme.IslandTheme

// 表情包消息（P9-1d）：没有气泡底色的图，最大 110 × 110，圆角 5，动图会动；长按和别的消息一样弹操作选项
private val STICKER_BUBBLE_SIZE = 110.dp

@Composable
fun ChatStickerBubble(
    path: String?,
    flash: Boolean,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val longPress by rememberUpdatedState(onLongPress)
    val flashAlpha by animateFloatAsState(if (flash) 0.25f else 0f, tween(300), label = "stickerFlash")
    Box(
        Modifier
            .size(STICKER_BUBBLE_SIZE)
            .clip(RoundedCornerShape(5.dp))
            .background(colors.accent.copy(alpha = flashAlpha))
            .pointerInput(Unit) { detectTapGestures(onLongPress = { longPress() }) },
        contentAlignment = Alignment.Center,
    ) {
        StickerAnimatedImage(path = path, targetSize = STICKER_BUBBLE_SIZE, modifier = Modifier.fillMaxSize())
    }
}
