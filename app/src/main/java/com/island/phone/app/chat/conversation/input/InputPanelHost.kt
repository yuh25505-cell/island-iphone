package com.island.phone.app.chat.conversation.input

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.island.phone.core.theme.IslandTheme
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// 输入栏最下面的区域：高度 = max(键盘高度, 面板高度, 导航条高度)，所以键盘和面板互相切换时输入栏不跳。
// 面板内容贴着屏幕底部固定不动，高度变化时像幕布一样从下往上露出来。
// 表情面板的内容由调用的人传进来（emoji），因为选中、添加、管理都要回到对话页去处理
@OptIn(FlowPreview::class)
@Composable
fun InputPanelHost(
    state: InputPanelState,
    functionItems: List<FunctionItem>,
    emoji: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val colors = IslandTheme.colors
    val navPx = WindowInsets.navigationBars.getBottom(density)
    val imePx = WindowInsets.ime.getBottom(density)
    val currentIme by rememberUpdatedState(imePx)
    val keyboardMinPx = with(density) { 150.dp.roundToPx() } + navPx

    // 记住键盘高度：高度停稳了三百毫秒才记
    LaunchedEffect(Unit) {
        snapshotFlow { currentIme }.debounce(300).collect { if (it > keyboardMinPx) state.recordKeyboard(it) }
    }

    // 从面板切回键盘：等键盘升到位、高度停稳了，再把面板的高度放开
    LaunchedEffect(state.holding) {
        if (state.holding) {
            withTimeoutOrNull(1500) {
                snapshotFlow { currentIme }.filter { it > keyboardMinPx }.debounce(150).first()
            }
            state.release()
        }
    }

    val target = if (state.panelOpen || state.holding) state.keyboardPx else 0
    val animated by animateIntAsState(target, tween(250), label = "inputPanelHeight")
    val reserve = maxOf(imePx, animated, navPx)
    val shown = if (state.panelOpen) state.panel else state.lastPanel
    val contentPx = (state.keyboardPx - navPx).coerceAtLeast(0)

    Box(
        Modifier
            .fillMaxWidth()
            .height(with(density) { reserve.toDp() })
            // 面板收着时不铺底色，让消息从最下面也能透出来
            .background(if (animated > navPx) colors.background else Color.Transparent)
            .clipToBounds(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (animated > navPx) {
            Box(
                Modifier
                    .padding(bottom = with(density) { navPx.toDp() })
                    .fillMaxWidth()
                    .height(with(density) { contentPx.toDp() }),
            ) {
                if (shown == InputPanel.Emoji) emoji() else FunctionPanel(functionItems)
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
            }
        }
    }
}
