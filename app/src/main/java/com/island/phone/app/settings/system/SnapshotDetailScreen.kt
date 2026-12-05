package com.island.phone.app.settings.system

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.ai.prompt.PromptHash
import com.island.phone.ai.prompt.PromptSegment
import com.island.phone.ai.prompt.SnapshotCodec
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.settings.RequestLogEntry
import com.island.phone.data.settings.RequestLogStore
import com.island.phone.net.FormatTier
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class SnapshotDetail(
    val finalText: String,
    val segments: List<PromptSegment>,
    val entry: RequestLogEntry?,
)

@Composable
fun SnapshotDetailScreen(requestId: String, onBack: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current.applicationContext
    val app = context as IslandApplication
    val log = remember { RequestLogStore(context) }
    val clipboard = LocalClipboardManager.current
    var toastOn by remember { mutableStateOf(false) }

    val detail by produceState<SnapshotDetail?>(null, requestId) {
        value = withContext(Dispatchers.IO) {
            val snap = app.database.presetDao().snapshotOf(requestId)
            if (snap == null) {
                null
            } else {
                SnapshotDetail(snap.finalText, SnapshotCodec.decode(snap.itemOrder), log.get(requestId))
            }
        }
    }

    val tints = listOf(colors.accent, colors.green, colors.red, colors.gray)

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "发送内容", largeTitle = false, backText = "返回", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            val d = detail
            if (d != null) {
                val entry = d.entry
                if (entry != null && entry.hasRecord) {
                    SettingsGroup {
                        InfoRow("格式保障", FormatTier.fromKey(entry.tier).label, true)
                        InfoRow("降档", if (entry.downgraded) "是" else "否", true)
                        InfoRow("靠容错救回", if (entry.rescued) "是" else "否", true)
                        InfoRow("重试次数", entry.retries.toString(), false)
                    }
                    SettingsGap()
                }
                val same = d.segments.isNotEmpty() && d.segments.joinToString("\n\n") { it.text } == d.finalText
                SettingsGroup {
                    InfoRow(
                        "内容校验",
                        (if (same) "一致" else "不一致") + " · " + PromptHash.sha256(d.finalText).take(8),
                        true,
                    )
                    SettingsActionRow(title = "复制全文", divider = false) {
                        clipboard.setText(AnnotatedString(d.finalText))
                        toastOn = true
                    }
                }
                d.segments.forEachIndexed { index, seg ->
                    Spacer(Modifier.height(14.dp))
                    SettingsGroup {
                        SegmentBlock(seg, tints[index % tints.size])
                    }
                }
            }
        }

        IosToast(visible = toastOn, text = "已复制", onDismiss = { toastOn = false })
    }
}

@Composable
private fun InfoRow(title: String, value: String, divider: Boolean) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = title,
                modifier = Modifier.weight(1f),
                style = TextStyle(color = colors.label, fontSize = 17.sp),
            )
            BasicText(
                text = value,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp),
            )
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

@Composable
private fun SegmentBlock(seg: PromptSegment, tint: Color) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        BasicText(
            text = seg.name + " · " + seg.text.length + "字",
            style = TextStyle(color = tint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(6.dp))
        BasicText(
            text = seg.text,
            style = TextStyle(color = colors.label, fontSize = 15.sp, lineHeight = 21.sp),
        )
    }
}
