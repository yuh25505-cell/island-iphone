package com.island.phone.app.boot

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.R
import com.island.phone.core.theme.IslandTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object BootTimeline {
    const val THREAD_START = 300f
    const val THREAD_END = 3300f
    const val TOTAL = 4200
    const val REDUCED_TOTAL = 1500
}

internal fun progressOf(t: Float, from: Float, to: Float): Float =
    ((t - from) / (to - from)).coerceIn(0f, 1f)

private val ThreadEase = CubicBezierEasing(0.35f, 0.05f, 0.3f, 1f)

// 红线的走向：每个点是占屏幕宽高的比例，从屏幕上方垂下来，绕两个小圈，再往下穿出屏幕
private val ThreadPoints = listOf(
    Offset(0.715f, -0.03f), Offset(0.705f, 0.06f), Offset(0.695f, 0.127f),
    Offset(0.667f, 0.18f), Offset(0.609f, 0.228f), Offset(0.513f, 0.259f),
    Offset(0.398f, 0.276f), Offset(0.284f, 0.302f), Offset(0.226f, 0.346f),
    Offset(0.226f, 0.39f), Offset(0.284f, 0.421f), Offset(0.36f, 0.43f),
    Offset(0.427f, 0.408f), Offset(0.437f, 0.377f), Offset(0.379f, 0.357f),
    Offset(0.318f, 0.362f), Offset(0.295f, 0.39f), Offset(0.303f, 0.443f),
    Offset(0.341f, 0.486f), Offset(0.418f, 0.522f), Offset(0.533f, 0.546f),
    Offset(0.667f, 0.565f), Offset(0.772f, 0.587f), Offset(0.81f, 0.613f),
    Offset(0.801f, 0.64f), Offset(0.753f, 0.651f), Offset(0.724f, 0.631f),
    Offset(0.734f, 0.609f), Offset(0.772f, 0.605f), Offset(0.801f, 0.625f),
    Offset(0.789f, 0.657f), Offset(0.728f, 0.697f), Offset(0.67f, 0.741f),
    Offset(0.661f, 0.811f), Offset(0.713f, 0.898f), Offset(0.751f, 1.003f),
)

private const val STEPS = 10

private class ThreadShape(val xs: FloatArray, val ys: FloatArray, val cum: FloatArray) {
    val total: Float get() = cum[cum.size - 1]

    fun fractionNear(x: Float, y: Float): Float {
        var best = Float.MAX_VALUE
        var bestIndex = 0
        for (i in xs.indices) {
            val dx = xs[i] - x
            val dy = ys[i] - y
            val d = dx * dx + dy * dy
            if (d < best) {
                best = d
                bestIndex = i
            }
        }
        return cum[bestIndex] / total
    }
}

private fun smooth(a: Float, b: Float, c: Float, d: Float, t: Float): Float =
    0.5f * ((2f * b) + (-a + c) * t + (2f * a - 5f * b + 4f * c - d) * t * t +
        (-a + 3f * b - 3f * c + d) * t * t * t)

private fun buildThread(w: Float, h: Float): ThreadShape {
    val src = ArrayList<Offset>(ThreadPoints.size + 2)
    src.add(ThreadPoints.first())
    src.addAll(ThreadPoints)
    src.add(ThreadPoints.last())
    val n = (src.size - 3) * STEPS + 1
    val xs = FloatArray(n)
    val ys = FloatArray(n)
    var k = 0
    for (i in 1 until src.size - 2) {
        val p0 = src[i - 1]
        val p1 = src[i]
        val p2 = src[i + 1]
        val p3 = src[i + 2]
        for (s in 0 until STEPS) {
            val t = s / STEPS.toFloat()
            xs[k] = smooth(p0.x, p1.x, p2.x, p3.x, t) * w
            ys[k] = smooth(p0.y, p1.y, p2.y, p3.y, t) * h
            k++
        }
    }
    xs[k] = ThreadPoints.last().x * w
    ys[k] = ThreadPoints.last().y * h
    val cum = FloatArray(n)
    for (i in 1 until n) {
        val dx = xs[i] - xs[i - 1]
        val dy = ys[i] - ys[i - 1]
        cum[i] = cum[i - 1] + kotlin.math.sqrt(dx * dx + dy * dy)
    }
    return ThreadShape(xs, ys, cum)
}

// 每个字站的位置（占屏幕宽高的比例）、字号、是否加粗；顺序就是两句话从头到尾的顺序
private class GlyphSpot(val x: Float, val y: Float, val size: Int, val bold: Boolean)

private val GlyphSpots = listOf(
    GlyphSpot(0.40f, 0.265f, 26, false),
    GlyphSpot(0.33f, 0.305f, 30, false),
    GlyphSpot(0.43f, 0.345f, 14, false),
    GlyphSpot(0.36f, 0.385f, 24, false),
    GlyphSpot(0.33f, 0.435f, 40, true),
    GlyphSpot(0.46f, 0.485f, 32, true),
    GlyphSpot(0.55f, 0.525f, 16, false),
    GlyphSpot(0.64f, 0.552f, 28, false),
    GlyphSpot(0.58f, 0.580f, 22, false),
    GlyphSpot(0.67f, 0.605f, 14, false),
    GlyphSpot(0.62f, 0.630f, 30, false),
    GlyphSpot(0.70f, 0.655f, 26, false),
    GlyphSpot(0.57f, 0.683f, 22, false),
    GlyphSpot(0.63f, 0.705f, 14, false),
    GlyphSpot(0.52f, 0.730f, 26, false),
    GlyphSpot(0.58f, 0.752f, 14, false),
    GlyphSpot(0.48f, 0.780f, 34, true),
    GlyphSpot(0.55f, 0.820f, 34, true),
)

@Composable
fun BootScreen(onFinished: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
    val total = if (reduceMotion) BootTimeline.REDUCED_TOTAL else BootTimeline.TOTAL
    val progress = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
    var skipped by remember { mutableStateOf(false) }
    val finish by rememberUpdatedState(onFinished)

    val text = stringResource(R.string.boot_line_1) + stringResource(R.string.boot_line_2)
    val chars = remember(text) { text.filter { !it.isWhitespace() }.map { it.toString() } }
    val threadColor = if (colors.isDark) colors.red else Color(0xFFB02A3C)

    val timeMs: () -> Float = {
        if (reduceMotion) BootTimeline.THREAD_END + 1000f else progress.value * BootTimeline.TOTAL
    }
    val headFraction: () -> Float = {
        ThreadEase.transform(
            progressOf(timeMs(), BootTimeline.THREAD_START, BootTimeline.THREAD_END),
        )
    }

    LaunchedEffect(Unit) {
        val play = launch { progress.animateTo(1f, tween(total, easing = LinearEasing)) }
        val watcher = launch {
            snapshotFlow { skipped }.first { it }
            play.cancel()
        }
        play.join()
        watcher.cancel()
        exit.animateTo(1f, tween(if (skipped) 200 else 350))
        finish()
    }

    BackHandler { skipped = true }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - exit.value }
            .background(colors.groupedBackground)
            .pointerInput(Unit) { detectTapGestures { skipped = true } },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            val shape = remember(wPx, hPx) { buildThread(wPx, hPx) }
            val near = remember(shape) {
                GlyphSpots.map { spot ->
                    minOf(shape.fractionNear(spot.x * wPx, spot.y * hPx), 0.9f)
                }
            }

            for (i in 0 until minOf(chars.size, GlyphSpots.size)) {
                val spot = GlyphSpots[i]
                val appearAt = near[i]
                Box(
                    Modifier
                        .offset(x = maxWidth * spot.x - 32.dp, y = maxHeight * spot.y - 32.dp)
                        .size(64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = chars[i],
                        style = TextStyle(
                            color = colors.label,
                            fontSize = spot.size.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = if (spot.bold) FontWeight.Bold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                        ),
                        softWrap = false,
                        modifier = Modifier
                            .wrapContentSize(unbounded = true)
                            .graphicsLayer {
                                val p = progressOf(headFraction(), appearAt - 0.02f, appearAt + 0.05f)
                                alpha = p * (if (spot.bold) 1f else 0.82f)
                                scaleX = 1.25f - 0.25f * p
                                scaleY = 1.25f - 0.25f * p
                            },
                    )
                }
            }

            Canvas(Modifier.fillMaxSize()) {
                val head = headFraction() * shape.total
                if (head <= 0f) return@Canvas
                val base = 2.2.dp.toPx()
                val taper = shape.total * 0.06f
                for (i in 1 until shape.xs.size) {
                    val startLen = shape.cum[i - 1]
                    if (startLen >= head) break
                    val endLen = shape.cum[i]
                    var ex = shape.xs[i]
                    var ey = shape.ys[i]
                    if (endLen > head) {
                        val f = (head - startLen) / (endLen - startLen)
                        ex = shape.xs[i - 1] + (ex - shape.xs[i - 1]) * f
                        ey = shape.ys[i - 1] + (ey - shape.ys[i - 1]) * f
                    }
                    val behind = head - minOf(endLen, head)
                    val k = (behind / taper).coerceIn(0f, 1f)
                    drawLine(
                        color = threadColor.copy(alpha = 0.35f + 0.65f * k),
                        start = Offset(shape.xs[i - 1], shape.ys[i - 1]),
                        end = Offset(ex, ey),
                        strokeWidth = base * (0.3f + 0.7f * k),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}
