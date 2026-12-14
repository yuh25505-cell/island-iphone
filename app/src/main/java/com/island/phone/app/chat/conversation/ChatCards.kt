package com.island.phone.app.chat.conversation

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.repo.LocationContent
import com.island.phone.data.repo.MusicContent

private val CARD_WIDTH = 252.dp
private val CARD_SHAPE = RoundedCornerShape(22.dp)

@Composable
private fun Line(text: String, color: Color, size: TextUnit, bold: Boolean = false, lines: Int = 1) {
    BasicText(
        text = text,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontSize = size, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal),
    )
}

// 位置卡片：整张是地图（公园、河道、主路、蓝色定位点），下方浮一块圆角信息条
@Composable
fun ChatLocationBubble(content: LocationContent?, flash: Boolean, onLongPress: () -> Unit) {
    val colors = IslandTheme.colors
    val dark = colors.background.luminance() < 0.5f
    val longPress by rememberUpdatedState(onLongPress)
    val land = if (dark) Color(0xFF242A31) else Color(0xFFF2EFE8)
    val park = if (dark) Color(0xFF23392D) else Color(0xFFCDE8C4)
    val water = if (dark) Color(0xFF17334D) else Color(0xFFADD6F5)
    val road = if (dark) Color(0xFF3A424C) else Color.White
    val main = if (dark) Color(0xFF6B5A2E) else Color(0xFFFFD66B)
    Box(
        Modifier
            .width(CARD_WIDTH)
            .clip(CARD_SHAPE)
            .background(land)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { longPress() }) },
    ) {
        Column {
            Canvas(Modifier.fillMaxWidth().height(128.dp)) {
                val w = size.width
                val h = size.height
                val u = 1.dp.toPx()
                drawCircle(park, w * 0.26f, Offset(w * 0.08f, h * 0.1f))
                drawCircle(park, w * 0.2f, Offset(w * 0.93f, h * 0.92f))
                val river = Path().apply {
                    moveTo(w * 0.62f, -10 * u)
                    quadraticTo(w * 0.7f, h * 0.45f, w * 1.05f, h * 0.38f)
                }
                drawPath(river, water, style = Stroke(18 * u, cap = StrokeCap.Round))
                drawLine(road, Offset(0f, h * 0.78f), Offset(w, h * 0.62f), 6 * u)
                drawLine(road, Offset(w * 0.22f, 0f), Offset(w * 0.34f, h), 5 * u)
                drawLine(road, Offset(w * 0.78f, 0f), Offset(w * 0.66f, h), 4 * u)
                drawLine(main, Offset(0f, h * 0.3f), Offset(w, h * 0.9f), 9 * u)
                val spot = Offset(w * 0.5f, h * 0.595f)
                drawCircle(Color(0x33007AFF), 24 * u, spot)
                drawCircle(Color.White, 10 * u, spot)
                drawCircle(Color(0xFF007AFF), 7 * u, spot)
            }
            Row(
                Modifier
                    .padding(8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.background.copy(alpha = 0.92f))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFFFF453A)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(Color.White))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Line(content?.name.orEmpty(), colors.label, 16.sp, bold = true)
                    if (content != null && content.address.isNotBlank()) {
                        Line(content.address, colors.secondaryLabel, 13.sp, lines = 2)
                    }
                }
            }
        }
        if (flash) Box(Modifier.matchParentSize().background(colors.accent.copy(alpha = 0.3f)))
    }
}

// 分享歌曲卡片：按来源软件换底色，唱片封面 + 歌名歌手 + 播放键；带链接时点一下去那个软件里听
@Composable
fun ChatMusicBubble(content: MusicContent?, flash: Boolean, onLongPress: () -> Unit) {
    val context = LocalContext.current
    val longPress by rememberUpdatedState(onLongPress)
    val url = findUrl(content?.note.orEmpty())
    val note = content?.note.orEmpty().replace(url, "").trim()
    val source = musicSource(url)
    val (top, bottom) = when (source) {
        "网易云音乐" -> Color(0xFFE8443A) to Color(0xFF8E1B22)
        "QQ音乐" -> Color(0xFF22B573) to Color(0xFF0B5C43)
        "酷狗音乐" -> Color(0xFF1E90FF) to Color(0xFF12448F)
        "酷我音乐" -> Color(0xFFF2A01F) to Color(0xFF9A4F0C)
        "汽水音乐" -> Color(0xFF7B61FF) to Color(0xFF35248C)
        else -> Color(0xFFFA2D55) to Color(0xFF7A1F4B)
    }
    Box(
        Modifier
            .width(CARD_WIDTH)
            .clip(CARD_SHAPE)
            .background(Brush.linearGradient(listOf(top, bottom)))
            .pointerInput(url) {
                detectTapGestures(
                    onLongPress = { longPress() },
                    onTap = {
                        if (url.isNotEmpty()) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        }
                    },
                )
            },
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(62.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.18f))) {
                    val r = size.width / 2f
                    drawCircle(Color(0xFF151515), r * 0.82f)
                    drawCircle(Color.White.copy(alpha = 0.14f), r * 0.62f, style = Stroke(1.dp.toPx()))
                    drawCircle(top, r * 0.32f)
                    drawCircle(Color.White, r * 0.08f)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Line(content?.title.orEmpty(), Color.White, 17.sp, bold = true, lines = 2)
                    if (content != null && content.artist.isNotBlank()) {
                        Line(content.artist, Color.White.copy(alpha = 0.75f), 14.sp)
                    }
                }
            }
            if (note.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Line(note, Color.White, 14.sp, lines = 2)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Line(source, Color.White.copy(alpha = 0.7f), 13.sp, bold = true) }
                Canvas(Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f))) {
                    val w = size.width
                    val play = Path().apply {
                        moveTo(w * 0.39f, w * 0.3f)
                        lineTo(w * 0.72f, w * 0.5f)
                        lineTo(w * 0.39f, w * 0.7f)
                        close()
                    }
                    drawPath(play, Color.White)
                }
            }
        }
        if (flash) Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.3f)))
    }
}
