package com.island.phone.app.preset

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.ai.prompt.PromptSegment
import com.island.phone.core.theme.IslandTheme

// 预览视图：顶上三个选择（测试角色、用户人设、场景和任务），下面是真实拼出来的整段文字，按条目分色，
// 每段左上角标条目名，最上面一行是总字数，体检结果列在最下面。选择用的弹窗在页面最外层，这里只管点击
@Composable
fun PresetPreviewView(
    state: PresetDetailState,
    onPickChar: () -> Unit,
    onPickPersona: () -> Unit,
    onPickTask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IslandTheme.colors
    val build = state.build
    val palette = listOf(colors.accent, colors.green, colors.orange, colors.purple, colors.teal, colors.pink, colors.indigo)
    val tint = if (colors.isDark) 0.22f else 0.12f

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.groupedCard),
        ) {
            PickRow("测试角色", state.charLabel, true, onPickChar)
            PickRow("用户人设", state.personaLabel, true, onPickPersona)
            PickRow("场景和任务", state.taskLabel, false, onPickTask)
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            text = when {
                build == null && state.building -> "正在拼装"
                build == null -> "暂时拼不出预览"
                else -> "共 ${build.text.length} 字"
            },
            modifier = Modifier.padding(horizontal = 32.dp),
            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
        )
        Spacer(Modifier.height(8.dp))
        if (build != null) {
            build.segments.forEachIndexed { index, segment ->
                val isTail = segment.code == PromptSegment.TAIL_CODE
                val color = if (isTail) colors.gray else palette[index % palette.size]
                Column(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(color.copy(alpha = tint))
                        .padding(12.dp),
                ) {
                    BasicText(
                        text = segment.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        text = segment.text,
                        style = TextStyle(color = colors.label, fontSize = 14.sp, lineHeight = 20.sp),
                    )
                }
            }
        }
        val lines = state.issueLines
        if (lines.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.groupedCard)
                    .padding(14.dp),
            ) {
                lines.forEachIndexed { index, line ->
                    if (index > 0) Spacer(Modifier.height(6.dp))
                    BasicText(text = line, style = TextStyle(color = colors.orange, fontSize = 14.sp, lineHeight = 20.sp))
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PickRow(label: String, value: String, divider: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(text = label, style = TextStyle(color = colors.label, fontSize = 17.sp))
            Spacer(Modifier.width(12.dp))
            BasicText(
                text = value,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End),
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
