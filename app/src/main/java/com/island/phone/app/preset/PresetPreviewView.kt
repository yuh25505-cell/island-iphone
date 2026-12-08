package com.island.phone.app.preset

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.ai.prompt.PromptSegment
import com.island.phone.core.theme.IslandTheme

// 预览视图（参照苹果「备忘录」）：顶上一组三个选择（测试角色、用户人设、场景和任务，右边带箭头），
// 下面是真实拼出来的整段文字，排在一张白色圆角纸上，一段一条细线隔开，每段左上角是条目名（蓝色，最后补充的一段是灰色），
// 最上面一行是总字数。没有彩色分段。选择用的弹窗在页面最外层，这里只管点击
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

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.groupedCard),
        ) {
            PickRow("测试角色", state.charLabel, true, onPickChar)
            PickRow("用户人设", state.personaLabel, true, onPickPersona)
            PickRow("场景和任务", state.taskLabel, false, onPickTask)
        }
        Spacer(Modifier.height(16.dp))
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
        if (build != null && build.segments.isNotEmpty()) {
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.groupedCard),
            ) {
                build.segments.forEachIndexed { index, segment ->
                    val isTail = segment.code == PromptSegment.TAIL_CODE
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        BasicText(
                            text = segment.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                color = if (isTail) colors.secondaryLabel else colors.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            text = segment.text,
                            style = TextStyle(color = colors.label, fontSize = 15.sp, lineHeight = 21.sp),
                        )
                    }
                    if (index < build.segments.lastIndex) {
                        Box(
                            Modifier
                                .padding(start = 16.dp)
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(colors.separator),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PickRow(label: String, value: String, divider: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val chevron = colors.tertiaryLabel
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(text = label, style = TextStyle(color = colors.label, fontSize = 17.sp))
            Spacer(Modifier.width(12.dp))
            BasicText(
                text = value,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = colors.secondaryLabel,
                    fontSize = 17.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                ),
            )
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.size(width = 8.dp, height = 13.dp)) {
                val w = 2.dp.toPx()
                val p = Path().apply {
                    moveTo(w / 2f, w / 2f)
                    lineTo(size.width - w / 2f, size.height / 2f)
                    lineTo(w / 2f, size.height - w / 2f)
                }
                drawPath(p, chevron, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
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
