package com.island.phone.app.worldbook

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.island.phone.core.theme.IslandColors
import com.island.phone.core.theme.IslandTheme
import com.island.phone.core.theme.LocalIslandColors

// 世界书 App 自己的淡灰色调：只在世界书的页面和弹窗里生效，别的 App 不受影响。
// 日间：卡片和搜索框用很淡的灰白，分隔线、占位字、拖动柄都调淡。
// 夜间：卡片用苹果的深灰卡片色，分隔线和辅助字调暗，不发灰发脏。
// 以后觉得哪里还灰，只改这一个文件里的数
@Composable
fun WorldbookTheme(content: @Composable () -> Unit) {
    val base = IslandTheme.colors
    val tuned = remember(base) { tune(base) }
    CompositionLocalProvider(LocalIslandColors provides tuned, content = content)
}

private fun tune(c: IslandColors): IslandColors {
    val dark = c.isDark
    return IslandColors(
        isDark = c.isDark,
        accent = c.accent,
        green = c.green,
        red = c.red,
        orange = c.orange,
        yellow = c.yellow,
        pink = c.pink,
        purple = c.purple,
        indigo = c.indigo,
        teal = c.teal,
        gray = c.gray,
        gray2 = if (dark) Color(0xFF48484A) else Color(0xFFC7C7CC),
        gray3 = if (dark) Color(0xFF3A3A3C) else Color(0xFFD1D1D6),
        gray4 = c.gray4,
        gray5 = c.gray5,
        gray6 = c.gray6,
        background = c.background,
        secondaryBackground = if (dark) c.secondaryBackground else Color(0xFFF4F4F8),
        tertiaryBackground = c.tertiaryBackground,
        groupedBackground = if (dark) c.groupedBackground else Color(0xFFF4F4F8),
        groupedCard = c.groupedCard,
        groupedCardSecondary = c.groupedCardSecondary,
        label = c.label,
        secondaryLabel = if (dark) Color(0xFFEBEBF5).copy(alpha = 0.55f) else Color(0xFF3C3C43).copy(alpha = 0.55f),
        tertiaryLabel = c.tertiaryLabel,
        disabledLabel = c.disabledLabel,
        separator = if (dark) Color(0xFF38383A) else Color(0xFFE6E6EB),
        fill = if (dark) Color(0xFF787880).copy(alpha = 0.30f) else Color(0xFF767680).copy(alpha = 0.16f),
        scrim = c.scrim,
    )
}
