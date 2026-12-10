package com.island.phone.app.chat.sticker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.R
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.sticker.StickerImportState
import com.island.phone.data.sticker.StickerRepository

// 导入 docx / json 表情包文件时的进度和结果弹窗（P9-1d）。导入在后台跑，退出管理页不会中断；再进来还能看到进度
@Composable
fun StickerImportHost(repo: StickerRepository) {
    val state by repo.importState.collectAsState()
    val current = state ?: return
    val colors = IslandTheme.colors

    StickerCenterCard(visible = true, onDismiss = {}) {
        when (current) {
            is StickerImportState.Running -> {
                CardTitle(stringResource(R.string.sticker_import_running))
                if (current.title.isNotEmpty()) CardLine(current.title)
                val fraction = if (current.total <= 0) 0f else (current.done.toFloat() / current.total).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.fill),
                ) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.accent))
                }
                if (current.total > 0) {
                    CardLine(stringResource(R.string.sticker_import_progress, current.done, current.total))
                }
                if (current.failed > 0) CardLine(stringResource(R.string.sticker_import_failed, current.failed))
                Spacer(Modifier.height(16.dp))
                StickerCardDivider()
                StickerCardButton(
                    text = stringResource(R.string.sticker_cancel),
                    color = colors.accent,
                    bold = true,
                    onClick = { repo.cancelImport() },
                )
            }
            is StickerImportState.Finished -> {
                CardTitle(
                    stringResource(
                        if (current.cancelled) R.string.sticker_import_cancelled else R.string.sticker_import_done,
                    ),
                )
                Spacer(Modifier.height(4.dp))
                CardLine(stringResource(R.string.sticker_import_added, current.added))
                if (current.existed > 0) CardLine(stringResource(R.string.sticker_import_existed, current.existed))
                if (current.failed > 0) CardLine(stringResource(R.string.sticker_import_failed, current.failed))
                Spacer(Modifier.height(16.dp))
                StickerCardDivider()
                StickerCardButton(
                    text = stringResource(R.string.sticker_ok),
                    color = colors.accent,
                    bold = true,
                    onClick = { repo.dismissImport() },
                )
            }
            StickerImportState.Unreadable -> {
                CardTitle(stringResource(R.string.sticker_import_unreadable))
                Spacer(Modifier.height(16.dp))
                StickerCardDivider()
                StickerCardButton(
                    text = stringResource(R.string.sticker_ok),
                    color = colors.accent,
                    bold = true,
                    onClick = { repo.dismissImport() },
                )
            }
        }
    }
}

@Composable
private fun CardTitle(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        BasicText(
            text = text,
            style = TextStyle(
                color = IslandTheme.colors.label,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            ),
        )
    }
}

@Composable
private fun CardLine(text: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = IslandTheme.colors.secondaryLabel, fontSize = 15.sp, textAlign = TextAlign.Center),
        )
    }
}
