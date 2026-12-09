package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.island.phone.core.theme.IslandTheme

// 表情面板。表情包库还没做（P9-1d），现在只显示一个空状态图标；做完后在这里放分组标签和宫格
@Composable
fun EmojiPanel(modifier: Modifier = Modifier) {
    val colors = IslandTheme.colors
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        InputGlyphIcon(InputGlyph.Smile, colors.secondaryLabel.copy(alpha = 0.35f), Modifier.size(56.dp))
    }
}
