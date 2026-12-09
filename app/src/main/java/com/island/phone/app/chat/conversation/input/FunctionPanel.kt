package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme

// 「＋」功能面板里的一项
class FunctionItem(val title: String, val glyph: InputGlyph, val onClick: () -> Unit)

private const val COLUMNS = 4
private const val ROWS = 2

// 功能面板：四列两行一页，超过八个往左滑翻页，底下是页码小圆点
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FunctionPanel(items: List<FunctionItem>, modifier: Modifier = Modifier) {
    val colors = IslandTheme.colors
    val pages = remember(items) { items.chunked(COLUMNS * ROWS) }
    val pageCount = pages.size.coerceAtLeast(1)
    val pagerState = rememberPagerState(pageCount = { pageCount })
    Column(modifier.fillMaxSize()) {
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            val pageItems = pages.getOrNull(page).orEmpty()
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                pageItems.chunked(COLUMNS).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { item -> FunctionCell(item, Modifier.weight(1f)) }
                        repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (pageCount > 1) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pageCount) { index ->
                    Box(
                        Modifier
                            .padding(horizontal = 4.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (index == pagerState.currentPage) colors.secondaryLabel else colors.gray5),
                    )
                }
            }
        }
    }
}

@Composable
private fun FunctionCell(item: FunctionItem, modifier: Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Column(
        modifier
            .alpha(if (pressed) 0.6f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = item.onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.gray5),
            contentAlignment = Alignment.Center,
        ) {
            InputGlyphIcon(item.glyph, colors.label, Modifier.size(28.dp))
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            text = item.title,
            maxLines = 1,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp),
        )
    }
}
