package com.island.phone.app.chat.sticker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.island.phone.R
import com.island.phone.core.theme.IslandTheme

// 表情面板右上角「＋」点开的下拉菜单：导入文件、粘贴导入。贴在「＋」正下方，点菜单外面收起。没有阴影，只靠一圈细线分出边
@Composable
fun StickerPlusMenu(
    onDismiss: () -> Unit,
    onImportFile: () -> Unit,
    onPasteImport: () -> Unit,
) {
    val colors = IslandTheme.colors
    val density = LocalDensity.current
    val offset = with(density) { IntOffset(0, 34.dp.roundToPx()) }
    Popup(
        alignment = Alignment.TopEnd,
        offset = offset,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Box(Modifier.padding(12.dp)) {
            Column(
                Modifier
                    .width(180.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.tertiaryBackground)
                    .border(0.5.dp, colors.separator, RoundedCornerShape(14.dp)),
            ) {
                PlusMenuRow(stringResource(R.string.sticker_import_file), onImportFile)
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                PlusMenuRow(stringResource(R.string.sticker_paste_import), onPasteImport)
            }
        }
    }
}

@Composable
private fun PlusMenuRow(text: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = colors.label, fontSize = 17.sp),
        )
    }
}
