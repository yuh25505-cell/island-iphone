package com.island.phone.app.chat.conversation

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.repo.LocationContent
import com.island.phone.data.repo.MusicContent

private val MUSIC_WIDTH = 226.dp
private val MUSIC_SHAPE = RoundedCornerShape(20.dp)
private val LOCATION_WIDTH = 214.dp
private val LOCATION_SHAPE = RoundedCornerShape(18.dp)
private val PIN_BLUE = Color(0xFF2F7BF5)

@Composable
private fun Line(text: String, color: Color, size: TextUnit, bold: Boolean = false, lines: Int = 1) {
    BasicText(
        text = text,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color, fontSize = size, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal),
    )
}

// 位置卡片：上面是地图缩略图（真实位置是真地图，虚拟位置是示意地图），下面是地点名、地址和「查看位置」一行；点一下打开手机里的地图软件
@Composable
fun ChatLocationBubble(content: LocationContent?, flash: Boolean, onLongPress: () -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val dark = colors.background.luminance() < 0.5f
    val longPress by rememberUpdatedState(onLongPress)
    val surface = if (dark) Color(0xFF2C2C2E) else Color.White
    val gray = if (dark) Color(0xFF98989F) else Color(0xFF6B7280)
    val lat = content?.lat
    val lng = content?.lng
    val map = if (lat != null && lng != null) {
        rememberCardBitmap(MapThumb.key(lat, lng)) { c -> MapThumb.load(c, lat, lng) }
    } else {
        null
    }
    Column(
        Modifier
            .width(LOCATION_WIDTH)
            .clip(LOCATION_SHAPE)
            .background(surface)
            .background(colors.accent.copy(alpha = if (flash) 0.3f else 0f))
            .border(0.5.dp, colors.separator, LOCATION_SHAPE)
            .pointerInput(content) {
                detectTapGestures(
                    onLongPress = { longPress() },
                    onTap = { if (content != null) openMap(context, content) },
                )
            },
    ) {
        Box(Modifier.fillMaxWidth().height(86.dp).clipToBounds()) {
            Canvas(Modifier.matchParentSize()) {
                val pinWidth = 20.dp.toPx()
                if (map != null) {
                    drawCover(map)
                    if (dark) drawRect(Color.Black.copy(alpha = 0.36f))
                    drawPin(size.width / 2f, size.height / 2f, pinWidth, PIN_BLUE, Color.White, Color.White)
                } else {
                    drawVirtualMap(dark)
                    drawPin(size.width / 2f, size.height * 0.62f, pinWidth, PIN_BLUE, Color.White, Color.White)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(15.dp, 19.dp)) {
                drawPin(size.width / 2f, size.height, size.width, gray, surface, null)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Line(content?.name.orEmpty(), colors.label, 15.sp, bold = true)
                if (content != null && content.address.isNotBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Line(content.address, colors.secondaryLabel, 12.sp, lines = 2)
                }
            }
        }
        Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
        Row(
            Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(15.dp)) { drawNavArrow(gray) }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) { Line("查看位置", colors.label, 14.sp) }
            Canvas(Modifier.size(9.dp, 13.dp)) { drawChevron(gray, 1.6.dp.toPx()) }
        }
    }
}

// 分享歌曲卡片：左边是歌曲自己的封面（中间压一个播放键），右边是歌名、歌手、来源软件药丸；带链接时点一下去那个软件里听
@Composable
fun ChatMusicBubble(content: MusicContent?, flash: Boolean, onLongPress: () -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val dark = colors.background.luminance() < 0.5f
    val longPress by rememberUpdatedState(onLongPress)
    val surface = if (dark) Color(0xFF2C2C2E) else Color.White
    val pill = if (dark) Color(0x2EFFFFFF) else Color(0xFFEEF0F6)
    val soft = if (dark) Color(0xFF98989F) else Color(0xFF8E93A6)
    val title = content?.title.orEmpty()
    val artist = content?.artist.orEmpty()
    val coverUrl = content?.cover.orEmpty()
    val url = content?.link.orEmpty().ifEmpty { findUrl(content?.note.orEmpty()) }
    val source = musicSource(url)
    val cover = rememberCardBitmap("cover:$coverUrl|$title|$artist") { c ->
        val link = coverUrl.ifEmpty { MusicResolve.coverOf(title, artist) }
        if (link.isEmpty()) null else CardImages.remote(c, link, 360)
    }
    Row(
        Modifier
            .width(MUSIC_WIDTH)
            .clip(MUSIC_SHAPE)
            .background(surface)
            .background(colors.accent.copy(alpha = if (flash) 0.3f else 0f))
            .border(0.5.dp, colors.separator, MUSIC_SHAPE)
            .pointerInput(url) {
                detectTapGestures(
                    onLongPress = { longPress() },
                    onTap = {
                        if (url.isNotEmpty()) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        }
                    },
                )
            }
            .padding(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(78.dp).clip(RoundedCornerShape(15.dp))) {
            if (cover != null) {
                Canvas(Modifier.matchParentSize()) { drawCover(cover) }
            } else {
                Canvas(Modifier.matchParentSize()) {
                    val palettes = listOf(
                        Color(0xFF6B7BB8) to Color(0xFFE59AAB),
                        Color(0xFF4F8FA8) to Color(0xFF9AD0B5),
                        Color(0xFF9B6BB8) to Color(0xFFE6A9C7),
                        Color(0xFFB8856B) to Color(0xFFE9C79A),
                    )
                    val pair = palettes[(title.hashCode() and 0x7fffffff) % palettes.size]
                    drawRect(Brush.verticalGradient(listOf(pair.first, pair.second)))
                }
            }
            Canvas(Modifier.align(Alignment.Center).size(28.dp)) {
                drawCircle(Color(0x8C2C2C2E))
                val w = size.width
                val play = Path().apply {
                    moveTo(w * 0.40f, w * 0.30f)
                    lineTo(w * 0.74f, w * 0.50f)
                    lineTo(w * 0.40f, w * 0.70f)
                    close()
                }
                drawPath(play, Color.White)
                drawPath(play, Color.White, style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).height(78.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                Line(title, colors.label, 14.5.sp, bold = true, lines = 2)
                if (artist.isNotBlank()) {
                    Spacer(Modifier.height(1.dp))
                    Line(artist, soft, 12.sp)
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(25.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(pill)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(13.dp, 11.dp)) { drawEqualizer(soft) }
                Spacer(Modifier.width(5.dp))
                Box(Modifier.weight(1f)) { Line(source, soft, 11.5.sp) }
                Canvas(Modifier.size(7.dp, 10.dp)) { drawChevron(soft, 1.5.dp.toPx()) }
            }
        }
    }
}

// 点位置卡片打开地图：真实位置按坐标打开（国内地图软件用的是国内坐标，先换一下），虚拟位置按名字和地址搜
private fun openMap(context: Context, content: LocationContent) {
    val lat = content.lat
    val lng = content.lng
    val uri = if (lat != null && lng != null) {
        val (la, ln) = Gcj.transform(lat, lng)
        "geo:$la,$ln?q=$la,$ln(${Uri.encode(content.name)})"
    } else {
        "geo:0,0?q=" + Uri.encode("${content.name} ${content.address}".trim())
    }
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
}

// 把一张图铺满整块区域（居中裁切）
private fun DrawScope.drawCover(image: ImageBitmap) {
    val scale = maxOf(size.width / image.width, size.height / image.height)
    val dw = (image.width * scale).toInt()
    val dh = (image.height * scale).toInt()
    drawImage(
        image = image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstOffset = IntOffset(((size.width - dw) / 2f).toInt(), ((size.height - dh) / 2f).toInt()),
        dstSize = IntSize(dw, dh),
        filterQuality = FilterQuality.Medium,
    )
}

// 定位大头针：针尖在 (cx, tipY)，w 是针头宽度
private fun DrawScope.drawPin(cx: Float, tipY: Float, w: Float, body: Color, hole: Color, rim: Color?) {
    val r = w / 2f
    val h = w * 1.28f
    val cy = tipY - h + r
    val path = Path().apply {
        moveTo(cx, tipY)
        cubicTo(cx - r * 0.55f, tipY - h * 0.28f, cx - r, cy + r * 0.62f, cx - r, cy)
        arcTo(Rect(cx - r, cy - r, cx + r, cy + r), 180f, 180f, false)
        cubicTo(cx + r, cy + r * 0.62f, cx + r * 0.55f, tipY - h * 0.28f, cx, tipY)
        close()
    }
    if (rim != null) {
        translate(top = w * 0.08f) { drawPath(path, Color(0x26000000)) }
        drawPath(path, rim, style = Stroke(width = w * 0.18f, join = StrokeJoin.Round))
    }
    drawPath(path, body)
    drawCircle(hole, r * 0.42f, Offset(cx, cy))
}

// 「查看位置」前面的导航箭头
private fun DrawScope.drawNavArrow(color: Color) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * 0.94f, h * 0.06f)
        lineTo(w * 0.06f, h * 0.44f)
        lineTo(w * 0.50f, h * 0.50f)
        lineTo(w * 0.56f, h * 0.94f)
        close()
    }
    drawPath(path, color)
    drawPath(path, color, style = Stroke(width = w * 0.1f, join = StrokeJoin.Round))
}

private fun DrawScope.drawChevron(color: Color, stroke: Float) {
    val path = Path().apply {
        moveTo(size.width * 0.28f, size.height * 0.1f)
        lineTo(size.width * 0.74f, size.height * 0.5f)
        lineTo(size.width * 0.28f, size.height * 0.9f)
    }
    drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

// 药丸里的四条竖条（音频节拍图标）
private fun DrawScope.drawEqualizer(color: Color) {
    val heights = floatArrayOf(0.6f, 1f, 0.8f, 0.45f)
    val gap = size.width * 0.14f
    val bar = (size.width - gap * 3f) / 4f
    heights.forEachIndexed { index, part ->
        val barHeight = size.height * part
        drawRoundRect(
            color = color,
            topLeft = Offset(index * (bar + gap), (size.height - barHeight) / 2f),
            size = Size(bar, barHeight),
            cornerRadius = CornerRadius(bar / 2f),
        )
    }
}

// 虚拟位置的示意地图：浅灰街区、中间一大块绿地、右边一条河、几条白色马路
private fun DrawScope.drawVirtualMap(dark: Boolean) {
    val w = size.width
    val h = size.height
    val u = 1.dp.toPx()
    val land = if (dark) Color(0xFF2B3036) else Color(0xFFE6E9EC)
    val block = if (dark) Color(0xFF353B42) else Color(0xFFD9DDE1)
    val park = if (dark) Color(0xFF2A4232) else Color(0xFFCBE6C4)
    val water = if (dark) Color(0xFF244766) else Color(0xFF9DCBF7)
    val road = if (dark) Color(0xFF4A515A) else Color(0xFFF7F8F9)
    drawRect(land)
    fun blockAt(l: Float, t: Float, r: Float, b: Float) {
        drawRoundRect(block, Offset(w * l, h * t), Size(w * (r - l), h * (b - t)), CornerRadius(3 * u))
    }
    blockAt(0.02f, 0.05f, 0.23f, 0.40f)
    blockAt(0.02f, 0.56f, 0.21f, 0.97f)
    blockAt(0.33f, 0.04f, 0.52f, 0.18f)
    blockAt(0.76f, 0.04f, 0.93f, 0.20f)
    drawRoundRect(park, Offset(w * 0.30f, h * 0.26f), Size(w * 0.40f, h * 0.66f), CornerRadius(10 * u))
    val river = Path().apply {
        moveTo(w * 0.70f, -4 * u)
        cubicTo(w * 0.72f, h * 0.30f, w * 0.84f, h * 0.56f, w * 1.06f, h * 0.84f)
    }
    drawPath(river, water, style = Stroke(width = w * 0.075f, cap = StrokeCap.Round))
    drawLine(road, Offset(0f, h * 0.45f), Offset(w * 0.66f, h * 0.17f), 4 * u)
    drawLine(road, Offset(w * 0.26f, 0f), Offset(w * 0.29f, h), 4 * u)
    drawLine(road, Offset(w * 0.28f, h * 0.20f), Offset(w * 0.64f, h * 0.20f), 2.5f * u)
    drawLine(road, Offset(w * 0.40f, h), Offset(w, h * 0.50f), 5 * u)
    drawLine(road, Offset(w * 0.90f, 0f), Offset(w * 0.80f, h * 0.30f), 2.5f * u)
}
