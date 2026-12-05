package com.island.phone.app.preset

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.settings.SettingsGlyph
import com.island.phone.app.settings.SettingsIconTile
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetScene
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 首页上的一张预设卡片：左边场景图标，中间预设名称（官方的带「官方」标记）和场景名，右边「使用中」，
// 最下面一行是条目数和最近修改时间。点一下和长按现在都打开操作菜单，详情页（P4-3）做好后，点一下改成进详情
@Composable
fun PresetCard(
    data: PresetCardData,
    divider: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val profile = data.profile
    var pressed by remember { mutableStateOf(false) }
    val tapNow by rememberUpdatedState(onTap)
    val longNow by rememberUpdatedState(onLongPress)
    val time = remember(profile.updatedAt) {
        SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(profile.updatedAt))
    }

    Box(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.fill else Color.Transparent)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { tapNow() },
                    onLongPress = { longNow() },
                )
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PresetSceneTile(profile.scene)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        text = profile.name,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.label, fontSize = 17.sp),
                    )
                    if (profile.official) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.fill)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            BasicText(
                                text = "官方",
                                maxLines = 1,
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 11.sp),
                            )
                        }
                    }
                }
                BasicText(
                    text = PresetScenes.label(profile.scene),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = "${data.itemCount} 个条目 · $time",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 13.sp),
                )
            }
            if (profile.inUse) {
                Spacer(Modifier.width(8.dp))
                BasicText(
                    text = "使用中",
                    maxLines = 1,
                    style = TextStyle(
                        color = colors.green,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 60.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

// 场景图标：聊天、记忆总结用设置里现成的图标，相遇、栖迟自己画一个
@Composable
private fun PresetSceneTile(scene: String) {
    val colors = IslandTheme.colors
    when (scene) {
        PresetScene.CHAT -> SettingsIconTile(SettingsGlyph.CHAT, colors.green)
        PresetScene.MEMORY_SUMMARY -> SettingsIconTile(SettingsGlyph.MEMORY, colors.orange)
        else -> {
            val meet = scene == PresetScene.MEET
            Box(
                Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (meet) colors.pink else colors.indigo),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(18.dp)) {
                    if (meet) drawMeet() else drawDream()
                }
            }
        }
    }
}

// 相遇：两个相叠的圆
private fun DrawScope.drawMeet() {
    val w = size.width
    val h = size.height
    val line = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
    drawCircle(color = Color.White, radius = w * 0.27f, center = Offset(w * 0.36f, h * 0.5f), style = line)
    drawCircle(color = Color.White, radius = w * 0.27f, center = Offset(w * 0.64f, h * 0.5f), style = line)
}

// 栖迟：一弯月牙加一颗小星
private fun DrawScope.drawDream() {
    val w = size.width
    val h = size.height
    val stroke = 1.7.dp.toPx()
    drawArc(
        color = Color.White,
        startAngle = 50f,
        sweepAngle = 260f,
        useCenter = false,
        topLeft = Offset(w * 0.1f, h * 0.12f),
        size = androidx.compose.ui.geometry.Size(w * 0.72f, h * 0.76f),
        style = Stroke(width = stroke, cap = StrokeCap.Round),
    )
    drawCircle(color = Color.White, radius = w * 0.07f, center = Offset(w * 0.8f, h * 0.24f))
}
