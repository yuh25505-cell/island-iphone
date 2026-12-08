package com.island.phone.app.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.control.IosNavEdge

// 聊天 App 的「编辑类页面」零件（参照苹果通讯录「新建联系人」那种从下往上进来的编辑页）：
// 左上「取消」、右上「完成」（没有返回箭头），中间标题；内容是圆角卡片。
// 取消和完成离屏幕两边的距离也是 IosNavEdge，和其他页面的返回箭头、右上角按钮一样
@Composable
fun ChatEditPage(
    title: String,
    cancelText: String,
    doneText: String,
    doneEnabled: Boolean,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IslandTheme.colors
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(44.dp))
            content()
            Spacer(Modifier.height(32.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .background(colors.groupedBackground)
                .statusBarsPadding()
                .height(44.dp),
        ) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .alpha(if (scroll.value > 0) 1f else 0f)
                    .background(colors.separator),
            )
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 96.dp),
                    style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            EditNavText(
                text = cancelText,
                bold = false,
                enabled = true,
                left = true,
                onClick = onCancel,
                modifier = Modifier.align(Alignment.CenterStart),
            )
            EditNavText(
                text = doneText,
                bold = true,
                enabled = doneEnabled,
                left = false,
                onClick = onDone,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun EditNavText(
    text: String,
    bold: Boolean,
    enabled: Boolean,
    left: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .height(44.dp)
            .alpha(if (!enabled) 0.4f else if (pressed) 0.4f else 1f)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(start = if (left) IosNavEdge else 16.dp, end = if (left) 16.dp else IosNavEdge),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                color = colors.accent,
                fontSize = 17.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

// 编辑页顶上的大头像加下面一行蓝字；点头像或蓝字都算点击
@Composable
fun ChatEditAvatar(source: String, name: String, label: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        AvatarCircle(
            source = source,
            name = name,
            size = 96.dp,
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        )
        Spacer(Modifier.height(10.dp))
        BasicText(
            text = label,
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
            style = TextStyle(color = colors.accent, fontSize = 15.sp),
        )
    }
}

// 卡片里的名字输入行；重名或空名时整行浮一层淡红、字变红
@Composable
fun ChatNameField(value: String, placeholder: String, invalid: Boolean, onChange: (String) -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (invalid) colors.red.copy(alpha = 0.12f) else Color.Transparent)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            BasicText(text = placeholder, style = TextStyle(color = colors.tertiaryLabel, fontSize = 17.sp))
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = if (invalid) colors.red else colors.label, fontSize = 17.sp),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// 卡片里可点的一行：左标题、右边灰字内容加一个箭头；divider 为真时下面画细线
@Composable
fun ChatLinkRow(title: String, value: String = "", divider: Boolean = false, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.groupedCardSecondary else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(text = title, style = TextStyle(color = colors.label, fontSize = 17.sp))
            Spacer(Modifier.weight(1f))
            if (value.isNotEmpty()) {
                BasicText(
                    text = value,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 6.dp).width(140.dp),
                    style = TextStyle(
                        color = colors.secondaryLabel,
                        fontSize = 17.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    ),
                )
            }
            ChatChevron()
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
fun ChatChevron() {
    val color = IslandTheme.colors.gray3
    Canvas(Modifier.size(width = 8.dp, height = 14.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.15f, size.height * 0.05f)
            lineTo(size.width * 0.85f, size.height * 0.5f)
            lineTo(size.width * 0.15f, size.height * 0.95f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
