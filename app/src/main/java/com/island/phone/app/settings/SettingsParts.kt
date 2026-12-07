package com.island.phone.app.settings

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.image.SourceImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class SettingsGlyph {
    DAY_NIGHT,
    API,
    GEAR,
    CHAT,
    MEMORY,
    VISION,
    VECTOR,
    RERANK,
    WAVE,
    SPEAKER,
    MIC,
    PICTURE,
    BELL,
    ACTIVITY,
    BACKUP,
    STORAGE,
    TRASH,
}

fun settingsDisplayName(raw: String): String = raw.ifBlank { "岛民" }

// backText 不为空就显示返回键，返回键只留一个箭头，不再显示「返回到哪里」的字。
@Composable
fun SettingsPage(
    title: String,
    largeTitle: Boolean,
    backText: String? = null,
    onBack: () -> Unit = {},
    onTitleClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IslandTheme.colors
    val scroll = rememberScrollState()
    val density = LocalDensity.current.density
    val progress = if (largeTitle) ((scroll.value / density - 34f) / 14f).coerceIn(0f, 1f) else 1f
    val titleSource = remember { MutableInteractionSource() }
    val titlePressed by titleSource.collectIsPressedAsState()
    val titleClick = if (onTitleClick != null) {
        Modifier
            .alpha(if (titlePressed) 0.4f else 1f)
            .clickable(interactionSource = titleSource, indication = null, onClick = onTitleClick)
    } else {
        Modifier
    }

    Box(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Spacer(Modifier.height(44.dp))
            if (largeTitle) {
                BasicText(
                    text = title,
                    modifier = Modifier
                        .padding(start = 16.dp, top = 2.dp, bottom = 8.dp)
                        .then(titleClick)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    style = TextStyle(
                        color = colors.label,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
            content()
            Spacer(Modifier.height(32.dp))
        }

        Box(
            Modifier
                .fillMaxWidth()
                .background(colors.groupedBackground.copy(alpha = progress))
                .statusBarsPadding()
                .height(44.dp),
        ) {
            if (largeTitle) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .alpha(progress)
                        .background(colors.separator),
                )
            }
            Box(Modifier.fillMaxSize().alpha(progress), contentAlignment = Alignment.Center) {
                BasicText(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (progress > 0.5f) {
                        titleClick.padding(horizontal = 12.dp, vertical = 10.dp)
                    } else {
                        Modifier
                    },
                    style = TextStyle(
                        color = colors.label,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
            if (backText != null) {
                BackButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
            }
        }
    }
}

// 箭头尖离屏幕左边 16dp，和列表卡片的左边对齐
@Composable
private fun BackButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .height(44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(start = 16.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(width = 12.dp, height = 20.dp)) {
            val path = Path().apply {
                moveTo(size.width * 0.9f, size.height * 0.05f)
                lineTo(size.width * 0.1f, size.height * 0.5f)
                lineTo(size.width * 0.9f, size.height * 0.95f)
            }
            drawPath(
                path = path,
                color = colors.accent,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.groupedCard),
        content = content,
    )
}

@Composable
fun SettingsGap() {
    Spacer(Modifier.height(30.dp))
}

@Composable
fun SettingsRow(
    title: String,
    value: String = "",
    glyph: SettingsGlyph? = null,
    tint: Color = Color.Unspecified,
    divider: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()

    Box(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (glyph != null) 52.dp else 44.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (glyph != null) {
                SettingsIconTile(glyph, tint)
                Spacer(Modifier.width(14.dp))
            }
            BasicText(
                text = title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.label, fontSize = 17.sp),
            )
            if (value.isNotEmpty()) {
                BasicText(
                    text = value,
                    maxLines = 1,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp),
                )
                Spacer(Modifier.width(8.dp))
            }
            SettingsChevron()
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = if (glyph != null) 60.dp else 16.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

@Composable
fun SettingsChevron() {
    val color = IslandTheme.colors.gray3
    Canvas(Modifier.size(width = 8.dp, height = 14.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.1f, size.height * 0.04f)
            lineTo(size.width * 0.9f, size.height * 0.5f)
            lineTo(size.width * 0.1f, size.height * 0.96f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
internal fun SettingsIconTile(glyph: SettingsGlyph, color: Color) {
    Box(
        Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) { drawGlyph(glyph) }
    }
}

private fun DrawScope.drawGlyph(glyph: SettingsGlyph) {
    val w = size.width
    val h = size.height
    val stroke = 1.7.dp.toPx()
    val white = Color.White
    val line = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (glyph) {
        SettingsGlyph.DAY_NIGHT -> {
            val r = w / 2f - stroke / 2f
            drawCircle(color = white, radius = r, style = Stroke(width = stroke))
            drawArc(
                color = white,
                startAngle = 90f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(r * 2f, r * 2f),
            )
        }
        SettingsGlyph.API -> {
            drawLine(white, Offset(w * 0.36f, h * 0.24f), Offset(w * 0.1f, h * 0.5f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.1f, h * 0.5f), Offset(w * 0.36f, h * 0.76f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.64f, h * 0.24f), Offset(w * 0.9f, h * 0.5f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.9f, h * 0.5f), Offset(w * 0.64f, h * 0.76f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.58f, h * 0.18f), Offset(w * 0.42f, h * 0.82f), stroke, StrokeCap.Round)
        }
        SettingsGlyph.GEAR -> {
            val c = Offset(w / 2f, h / 2f)
            drawCircle(color = white, radius = w * 0.26f, center = c, style = Stroke(width = stroke))
            for (i in 0 until 8) {
                val a = (i * 45f) * (PI.toFloat() / 180f)
                val dx = cos(a)
                val dy = sin(a)
                drawLine(
                    color = white,
                    start = Offset(c.x + dx * w * 0.36f, c.y + dy * w * 0.36f),
                    end = Offset(c.x + dx * w * 0.47f, c.y + dy * w * 0.47f),
                    strokeWidth = stroke * 1.5f,
                    cap = StrokeCap.Round,
                )
            }
        }
        SettingsGlyph.CHAT -> {
            drawRoundRect(
                color = white,
                topLeft = Offset(w * 0.08f, h * 0.12f),
                size = Size(w * 0.84f, h * 0.62f),
                cornerRadius = CornerRadius(w * 0.2f),
                style = line,
            )
            val tail = Path().apply {
                moveTo(w * 0.3f, h * 0.74f)
                lineTo(w * 0.26f, h * 0.92f)
                lineTo(w * 0.48f, h * 0.74f)
            }
            drawPath(path = tail, color = white, style = line)
        }
        SettingsGlyph.MEMORY -> {
            drawRoundRect(
                color = white,
                topLeft = Offset(w * 0.18f, h * 0.08f),
                size = Size(w * 0.64f, h * 0.84f),
                cornerRadius = CornerRadius(w * 0.12f),
                style = line,
            )
            drawLine(white, Offset(w * 0.34f, h * 0.34f), Offset(w * 0.66f, h * 0.34f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.34f, h * 0.5f), Offset(w * 0.66f, h * 0.5f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.34f, h * 0.66f), Offset(w * 0.56f, h * 0.66f), stroke, StrokeCap.Round)
        }
        SettingsGlyph.VISION -> {
            drawOval(
                color = white,
                topLeft = Offset(w * 0.04f, h * 0.24f),
                size = Size(w * 0.92f, h * 0.52f),
                style = Stroke(width = stroke),
            )
            drawCircle(color = white, radius = w * 0.12f, center = Offset(w / 2f, h / 2f))
        }
        SettingsGlyph.VECTOR -> {
            val a = Offset(w * 0.2f, h * 0.75f)
            val b = Offset(w * 0.5f, h * 0.22f)
            val c = Offset(w * 0.8f, h * 0.75f)
            drawLine(white, a, b, stroke, StrokeCap.Round)
            drawLine(white, b, c, stroke, StrokeCap.Round)
            drawLine(white, a, c, stroke, StrokeCap.Round)
            drawCircle(color = white, radius = w * 0.12f, center = a)
            drawCircle(color = white, radius = w * 0.12f, center = b)
            drawCircle(color = white, radius = w * 0.12f, center = c)
        }
        SettingsGlyph.RERANK -> {
            drawLine(white, Offset(w * 0.12f, h * 0.25f), Offset(w * 0.88f, h * 0.25f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.12f, h * 0.5f), Offset(w * 0.68f, h * 0.5f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.12f, h * 0.75f), Offset(w * 0.48f, h * 0.75f), stroke, StrokeCap.Round)
        }
        SettingsGlyph.WAVE -> {
            val xs = floatArrayOf(0.15f, 0.32f, 0.5f, 0.68f, 0.85f)
            val hs = floatArrayOf(0.3f, 0.6f, 0.9f, 0.6f, 0.3f)
            for (i in xs.indices) {
                drawLine(
                    color = white,
                    start = Offset(w * xs[i], h * (0.5f - hs[i] / 2f)),
                    end = Offset(w * xs[i], h * (0.5f + hs[i] / 2f)),
                    strokeWidth = stroke * 1.2f,
                    cap = StrokeCap.Round,
                )
            }
        }
        SettingsGlyph.SPEAKER -> {
            val body = Path().apply {
                moveTo(w * 0.1f, h * 0.38f)
                lineTo(w * 0.28f, h * 0.38f)
                lineTo(w * 0.5f, h * 0.18f)
                lineTo(w * 0.5f, h * 0.82f)
                lineTo(w * 0.28f, h * 0.62f)
                lineTo(w * 0.1f, h * 0.62f)
                close()
            }
            drawPath(path = body, color = white, style = line)
            drawArc(
                color = white,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.38f, h * 0.28f),
                size = Size(w * 0.44f, h * 0.44f),
                style = line,
            )
        }
        SettingsGlyph.MIC -> {
            drawRoundRect(
                color = white,
                topLeft = Offset(w * 0.35f, h * 0.06f),
                size = Size(w * 0.3f, h * 0.5f),
                cornerRadius = CornerRadius(w * 0.15f),
                style = line,
            )
            drawArc(
                color = white,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(w * 0.2f, h * 0.28f),
                size = Size(w * 0.6f, h * 0.44f),
                style = line,
            )
            drawLine(white, Offset(w * 0.5f, h * 0.72f), Offset(w * 0.5f, h * 0.92f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.35f, h * 0.92f), Offset(w * 0.65f, h * 0.92f), stroke, StrokeCap.Round)
        }
        SettingsGlyph.PICTURE -> {
            drawRoundRect(
                color = white,
                topLeft = Offset(w * 0.08f, h * 0.14f),
                size = Size(w * 0.84f, h * 0.72f),
                cornerRadius = CornerRadius(w * 0.12f),
                style = line,
            )
            drawCircle(color = white, radius = w * 0.08f, center = Offset(w * 0.32f, h * 0.36f))
            val hill = Path().apply {
                moveTo(w * 0.1f, h * 0.78f)
                lineTo(w * 0.38f, h * 0.54f)
                lineTo(w * 0.58f, h * 0.7f)
                lineTo(w * 0.72f, h * 0.56f)
                lineTo(w * 0.9f, h * 0.74f)
            }
            drawPath(path = hill, color = white, style = line)
        }
        SettingsGlyph.BELL -> {
            val bell = Path().apply {
                moveTo(w * 0.2f, h * 0.72f)
                lineTo(w * 0.2f, h * 0.45f)
                cubicTo(w * 0.2f, h * 0.15f, w * 0.8f, h * 0.15f, w * 0.8f, h * 0.45f)
                lineTo(w * 0.8f, h * 0.72f)
                close()
            }
            drawPath(path = bell, color = white, style = line)
            drawLine(white, Offset(w * 0.42f, h * 0.89f), Offset(w * 0.58f, h * 0.89f), stroke, StrokeCap.Round)
        }
        SettingsGlyph.ACTIVITY -> {
            val pulse = Path().apply {
                moveTo(w * 0.05f, h * 0.55f)
                lineTo(w * 0.28f, h * 0.55f)
                lineTo(w * 0.4f, h * 0.2f)
                lineTo(w * 0.58f, h * 0.85f)
                lineTo(w * 0.7f, h * 0.55f)
                lineTo(w * 0.95f, h * 0.55f)
            }
            drawPath(path = pulse, color = white, style = line)
        }
        SettingsGlyph.BACKUP -> {
            val tray = Path().apply {
                moveTo(w * 0.15f, h * 0.58f)
                lineTo(w * 0.15f, h * 0.85f)
                lineTo(w * 0.85f, h * 0.85f)
                lineTo(w * 0.85f, h * 0.58f)
            }
            drawPath(path = tray, color = white, style = line)
            drawLine(white, Offset(w * 0.5f, h * 0.7f), Offset(w * 0.5f, h * 0.12f), stroke, StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.3f, h * 0.32f)
                lineTo(w * 0.5f, h * 0.12f)
                lineTo(w * 0.7f, h * 0.32f)
            }
            drawPath(path = head, color = white, style = line)
        }
        SettingsGlyph.STORAGE -> {
            drawOval(
                color = white,
                topLeft = Offset(w * 0.15f, h * 0.1f),
                size = Size(w * 0.7f, h * 0.24f),
                style = Stroke(width = stroke),
            )
            drawLine(white, Offset(w * 0.15f, h * 0.22f), Offset(w * 0.15f, h * 0.78f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.85f, h * 0.22f), Offset(w * 0.85f, h * 0.78f), stroke, StrokeCap.Round)
            drawArc(
                color = white,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(w * 0.15f, h * 0.44f),
                size = Size(w * 0.7f, h * 0.24f),
                style = line,
            )
            drawArc(
                color = white,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(w * 0.15f, h * 0.66f),
                size = Size(w * 0.7f, h * 0.24f),
                style = line,
            )
        }
        SettingsGlyph.TRASH -> {
            drawLine(white, Offset(w * 0.12f, h * 0.24f), Offset(w * 0.88f, h * 0.24f), stroke, StrokeCap.Round)
            val handle = Path().apply {
                moveTo(w * 0.38f, h * 0.24f)
                lineTo(w * 0.38f, h * 0.12f)
                lineTo(w * 0.62f, h * 0.12f)
                lineTo(w * 0.62f, h * 0.24f)
            }
            drawPath(path = handle, color = white, style = line)
            val body = Path().apply {
                moveTo(w * 0.22f, h * 0.24f)
                lineTo(w * 0.28f, h * 0.88f)
                lineTo(w * 0.72f, h * 0.88f)
                lineTo(w * 0.78f, h * 0.24f)
            }
            drawPath(path = body, color = white, style = line)
            drawLine(white, Offset(w * 0.42f, h * 0.4f), Offset(w * 0.42f, h * 0.72f), stroke, StrokeCap.Round)
            drawLine(white, Offset(w * 0.58f, h * 0.4f), Offset(w * 0.58f, h * 0.72f), stroke, StrokeCap.Round)
        }
    }
}

@Composable
fun AvatarCircle(source: String, name: String, size: Dp, modifier: Modifier = Modifier) {
    val colors = IslandTheme.colors
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.fill),
        contentAlignment = Alignment.Center,
    ) {
        if (source.isNotBlank()) {
            SourceImage(source, Modifier.fillMaxSize())
        } else {
            BasicText(
                text = name.take(1),
                style = TextStyle(
                    color = colors.secondaryLabel,
                    fontSize = (size.value * 0.42f).sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}
