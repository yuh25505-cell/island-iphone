package com.island.phone.app.chat.conversation.input

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

// 输入栏下面那块区域只有一个状态：没开、键盘、功能面板、表情面板
enum class InputPanel { None, Keyboard, Function, Emoji }

// 输入栏下面区域的状态。面板高度等于最近一次键盘高度（记在手机里，没记录过用 270dp），
// 这样键盘和面板互相切换时输入栏不会跳
class InputPanelState(private val prefs: SharedPreferences, defaultPx: Int) {
    var panel by mutableStateOf(InputPanel.None)
        private set

    var keyboardPx by mutableStateOf(prefs.getInt(KEY_KEYBOARD_PX, 0).let { if (it > 0) it else defaultPx })
        private set

    // 从面板切回键盘的这段时间，面板的高度先撑着，等键盘升到位再放开
    var holding by mutableStateOf(false)
        private set

    // 最近打开的是哪个面板，面板落下的动画里还要画它
    var lastPanel by mutableStateOf(InputPanel.Function)
        private set

    val panelOpen: Boolean get() = panel == InputPanel.Function || panel == InputPanel.Emoji

    fun recordKeyboard(px: Int) {
        if (px <= 0 || px == keyboardPx) return
        keyboardPx = px
        prefs.edit().putInt(KEY_KEYBOARD_PX, px).apply()
    }

    fun open(target: InputPanel) {
        panel = target
        lastPanel = target
        holding = false
    }

    fun toKeyboard() {
        if (panelOpen) holding = true
        panel = InputPanel.Keyboard
    }

    fun close() {
        panel = InputPanel.None
        holding = false
    }

    fun release() {
        holding = false
    }

    private companion object {
        const val KEY_KEYBOARD_PX = "keyboard_px"
    }
}

@Composable
fun rememberInputPanelState(): InputPanelState {
    val context = LocalContext.current
    val density = LocalDensity.current
    return remember {
        val prefs = context.applicationContext.getSharedPreferences("chat_input", Context.MODE_PRIVATE)
        InputPanelState(prefs, with(density) { 270.dp.roundToPx() })
    }
}
