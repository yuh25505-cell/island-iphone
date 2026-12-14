package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke

// 输入栏和面板用到的几个线条图标，自己画，不依赖图标库
enum class InputGlyph { Plus, Smile, Expand, Picture, Close, Transfer, Location, Pat, Music }

@Composable
fun InputGlyphIcon(glyph: InputGlyph, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val line = w * 0.075f
        val stroke = Stroke(width = line, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (glyph) {
            InputGlyph.Plus -> {
                drawCircle(tint, radius = w / 2f - line / 2f, style = stroke)
                drawLine(tint, Offset(w * 0.3f, h * 0.5f), Offset(w * 0.7f, h * 0.5f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.5f, h * 0.3f), Offset(w * 0.5f, h * 0.7f), line, StrokeCap.Round)
            }
            InputGlyph.Smile -> {
                drawCircle(tint, radius = w / 2f - line / 2f, style = stroke)
                drawCircle(tint, radius = w * 0.05f, center = Offset(w * 0.37f, h * 0.42f))
                drawCircle(tint, radius = w * 0.05f, center = Offset(w * 0.63f, h * 0.42f))
                drawArc(
                    color = tint,
                    startAngle = 25f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(w * 0.28f, h * 0.28f),
                    size = Size(w * 0.44f, h * 0.44f),
                    style = stroke,
                )
            }
            InputGlyph.Expand -> {
                drawLine(tint, Offset(w * 0.22f, h * 0.78f), Offset(w * 0.78f, h * 0.22f), line, StrokeCap.Round)
                val topRight = Path().apply {
                    moveTo(w * 0.46f, h * 0.2f)
                    lineTo(w * 0.8f, h * 0.2f)
                    lineTo(w * 0.8f, h * 0.54f)
                }
                val bottomLeft = Path().apply {
                    moveTo(w * 0.2f, h * 0.46f)
                    lineTo(w * 0.2f, h * 0.8f)
                    lineTo(w * 0.54f, h * 0.8f)
                }
                drawPath(topRight, tint, style = stroke)
                drawPath(bottomLeft, tint, style = stroke)
            }
            InputGlyph.Picture -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.12f, h * 0.2f),
                    size = Size(w * 0.76f, h * 0.6f),
                    cornerRadius = CornerRadius(w * 0.1f, w * 0.1f),
                    style = stroke,
                )
                drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.35f, h * 0.4f))
                val hills = Path().apply {
                    moveTo(w * 0.14f, h * 0.76f)
                    lineTo(w * 0.4f, h * 0.54f)
                    lineTo(w * 0.55f, h * 0.66f)
                    lineTo(w * 0.68f, h * 0.5f)
                    lineTo(w * 0.86f, h * 0.74f)
                }
                drawPath(hills, tint, style = stroke)
            }
            InputGlyph.Close -> {
                drawLine(tint, Offset(w * 0.28f, h * 0.28f), Offset(w * 0.72f, h * 0.72f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.72f, h * 0.28f), Offset(w * 0.28f, h * 0.72f), line, StrokeCap.Round)
            }
            // 转账：上面一条向右的箭头，下面一条向左的箭头
            InputGlyph.Transfer -> {
                drawLine(tint, Offset(w * 0.2f, h * 0.36f), Offset(w * 0.8f, h * 0.36f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.8f, h * 0.36f), Offset(w * 0.64f, h * 0.2f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.8f, h * 0.36f), Offset(w * 0.64f, h * 0.52f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.8f, h * 0.66f), Offset(w * 0.2f, h * 0.66f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.2f, h * 0.66f), Offset(w * 0.36f, h * 0.5f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.2f, h * 0.66f), Offset(w * 0.36f, h * 0.82f), line, StrokeCap.Round)
            }
            // 位置：一个水滴形的大头针，里面一个小圆
            InputGlyph.Location -> {
                val pin = Path().apply {
                    moveTo(w * 0.5f, h * 0.88f)
                    cubicTo(w * 0.2f, h * 0.6f, w * 0.2f, h * 0.14f, w * 0.5f, h * 0.14f)
                    cubicTo(w * 0.8f, h * 0.14f, w * 0.8f, h * 0.6f, w * 0.5f, h * 0.88f)
                    close()
                }
                drawPath(pin, tint, style = stroke)
                drawCircle(tint, radius = w * 0.09f, center = Offset(w * 0.5f, h * 0.42f), style = stroke)
            }
            // 拍一拍：下面一个圆（手指），上面三条轻轻拍出去的短线
            InputGlyph.Pat -> {
                drawCircle(tint, radius = w * 0.18f, center = Offset(w * 0.5f, h * 0.64f), style = stroke)
                drawLine(tint, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.28f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.2f, h * 0.2f), Offset(w * 0.3f, h * 0.34f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.8f, h * 0.2f), Offset(w * 0.7f, h * 0.34f), line, StrokeCap.Round)
            }
            // 分享歌曲：一个音符
            InputGlyph.Music -> {
                drawCircle(tint, radius = w * 0.13f, center = Offset(w * 0.36f, h * 0.74f), style = stroke)
                drawLine(tint, Offset(w * 0.49f, h * 0.74f), Offset(w * 0.49f, h * 0.2f), line, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.49f, h * 0.2f), Offset(w * 0.8f, h * 0.34f), line, StrokeCap.Round)
            }
        }
    }
}
