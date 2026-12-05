package com.island.phone.app.chat.contacts

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandColors
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.character.RelationEdge
import com.island.phone.data.character.RelationNode
import com.island.phone.data.character.RelationTree
import com.island.phone.data.db.character.RelationKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// 关系网：每个人是一个圆点，每条有方向的关系是一条线。
// 线的颜色是关系类型，箭头指向「对谁的态度」，虚线是虚线关系；a→b 和 b→a 是各自一条，分在两侧弯出去。
// 手指拖动平移、双指缩放；点一个人再点另一个人，或者直接点一条线，打开这一对人的编辑弹窗。

internal const val ROLE_CHAR = 0
internal const val ROLE_NPC = 1
internal const val ROLE_ME = 2

private const val NODE_RADIUS_DP = 22

// 关系网当前的拖动和缩放，放在页面上，导航栏的「复位」要用
class RelationViewState {
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    val moved: Boolean get() = scale != 1f || pan != Offset.Zero

    fun reset() {
        scale = 1f
        pan = Offset.Zero
    }
}

internal class WebNode(
    val node: RelationNode,
    val name: String,
    val role: Int,
    val x: Float,
    val y: Float,
)

internal class WebEdge(
    val from: WebNode,
    val to: WebNode,
    val edge: RelationEdge,
)

// 七种关系类型的颜色，顺序和关系类型的数字一一对应
internal fun relationTypeColors(c: IslandColors): List<Color> =
    listOf(c.gray, c.orange, c.pink, c.green, c.red, c.indigo, c.purple)

internal fun relationRoleColor(role: Int, c: IslandColors): Color = when (role) {
    ROLE_CHAR -> c.accent
    ROLE_NPC -> c.gray2
    else -> c.teal
}

// 摆点：当前角色在正中间，NPC 和我的人设围成一圈；人多了就分里外两圈
internal fun layoutWebNodes(tree: RelationTree): List<WebNode> {
    val result = ArrayList<WebNode>()
    result.add(WebNode(RelationNode.character(tree.root.id), tree.root.name, ROLE_CHAR, 0f, 0f))
    val others = ArrayList<Triple<RelationNode, String, Int>>()
    tree.npcs.forEach { others.add(Triple(RelationNode.character(it.id), it.name, ROLE_NPC)) }
    tree.personas.forEach { others.add(Triple(RelationNode.persona(it.id), it.name, ROLE_ME)) }
    val count = others.size
    val start = -PI / 2.0
    others.forEachIndexed { index, item ->
        val x: Float
        val y: Float
        if (count <= 8) {
            val angle = start + 2.0 * PI * index / count
            x = cos(angle).toFloat()
            y = sin(angle).toFloat()
        } else {
            val outer = (count + 1) / 2
            val inner = count / 2
            val slot = index / 2
            if (index % 2 == 0) {
                val angle = start + 2.0 * PI * slot / outer
                x = cos(angle).toFloat()
                y = sin(angle).toFloat()
            } else {
                val angle = start + PI / outer + 2.0 * PI * slot / inner
                x = (cos(angle) * 0.55).toFloat()
                y = (sin(angle) * 0.55).toFloat()
            }
        }
        result.add(WebNode(item.first, item.second, item.third, x, y))
    }
    return result
}

internal fun buildWebEdges(tree: RelationTree, nodes: List<WebNode>): List<WebEdge> {
    val byNode = HashMap<RelationNode, WebNode>()
    nodes.forEach { byNode[it.node] = it }
    val result = ArrayList<WebEdge>()
    for (item in tree.allEdges()) {
        val from = byNode[item.first]
        val to = byNode[item.second]
        if (from != null && to != null) result.add(WebEdge(from, to, item.third))
    }
    return result
}

private fun projectNode(n: WebNode, w: Float, h: Float, scale: Float, pan: Offset): Offset {
    val r = min(w, h) * 0.34f * scale
    return Offset(w / 2f + pan.x + n.x * r, h / 2f + pan.y + n.y * r)
}

private fun distance(a: Offset, b: Offset): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return sqrt(dx * dx + dy * dy)
}

// 线是一条向侧面弯一点的曲线；往返两条线朝各自行进方向的左边弯，所以正好分在两侧
private fun curveControl(p: Offset, q: Offset): Offset {
    val mx = (p.x + q.x) / 2f
    val my = (p.y + q.y) / 2f
    val dx = q.x - p.x
    val dy = q.y - p.y
    val len = sqrt(dx * dx + dy * dy)
    if (len < 1f) return Offset(mx, my)
    val bend = len * 0.14f
    return Offset(mx + (-dy / len) * bend, my + (dx / len) * bend)
}

private fun curvePoint(p: Offset, c: Offset, q: Offset, t: Float): Offset {
    val u = 1f - t
    return Offset(
        u * u * p.x + 2f * u * t * c.x + t * t * q.x,
        u * u * p.y + 2f * u * t * c.y + t * t * q.y,
    )
}

private fun labelPreview(text: String): String =
    text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()

private fun shortName(name: String): String = if (name.length > 6) name.take(5) + "…" else name

private fun DrawScope.drawCentered(paint: Paint, text: String, cx: Float, cy: Float) {
    drawContext.canvas.nativeCanvas.drawText(text, cx, cy - (paint.ascent() + paint.descent()) / 2f, paint)
}

private fun DrawScope.drawArrowHead(p: Offset, c: Offset, q: Offset, nodeR: Float, color: Color) {
    var t = 1f
    val gap = nodeR + 3.dp.toPx()
    while (t > 0.1f && distance(curvePoint(p, c, q, t), q) < gap) t -= 0.01f
    val tip = curvePoint(p, c, q, t)
    val dx = 2f * (1f - t) * (c.x - p.x) + 2f * t * (q.x - c.x)
    val dy = 2f * (1f - t) * (c.y - p.y) + 2f * t * (q.y - c.y)
    val len = sqrt(dx * dx + dy * dy)
    if (len < 0.001f) return
    val ux = dx / len
    val uy = dy / len
    val length = 10.dp.toPx()
    val half = 5.dp.toPx()
    val baseX = tip.x - ux * length
    val baseY = tip.y - uy * length
    val head = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(baseX - uy * half, baseY + ux * half)
        lineTo(baseX + uy * half, baseY - ux * half)
        close()
    }
    drawPath(head, color)
}

@Composable
internal fun RelationWeb(
    tree: RelationTree,
    state: RelationViewState,
    onPair: (RelationNode, RelationNode) -> Unit,
) {
    val colors = IslandTheme.colors
    val nodes = remember(tree) { layoutWebNodes(tree) }
    val edges = remember(tree) { buildWebEdges(tree, nodes) }
    var selected by remember(tree) { mutableStateOf<RelationNode?>(null) }
    val nodesNow by rememberUpdatedState(nodes)
    val edgesNow by rememberUpdatedState(edges)
    val pairNow by rememberUpdatedState(onPair)
    val paint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    val typeColors = relationTypeColors(colors)

    Canvas(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(380.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.groupedCard)
            .pointerInput(Unit) {
                detectTransformGestures { _, panChange, zoom, _ ->
                    state.scale = (state.scale * zoom).coerceIn(0.5f, 3f)
                    state.pan = state.pan + panChange
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val nodeR = NODE_RADIUS_DP.dp.toPx()
                    var hitNode: WebNode? = null
                    var hitNodeDistance = Float.MAX_VALUE
                    for (n in nodesNow) {
                        val d = distance(projectNode(n, w, h, state.scale, state.pan), tap)
                        if (d < hitNodeDistance) {
                            hitNodeDistance = d
                            hitNode = n
                        }
                    }
                    val pickedNode = hitNode
                    if (pickedNode != null && hitNodeDistance <= nodeR + 10.dp.toPx()) {
                        val node = pickedNode.node
                        val first = selected
                        if (first == null) {
                            selected = node
                        } else if (first == node) {
                            selected = null
                        } else if (first.kind == RelationKind.PERSONA && node.kind == RelationKind.PERSONA) {
                            selected = node
                        } else {
                            selected = null
                            pairNow(first, node)
                        }
                    } else {
                        var hitEdge: WebEdge? = null
                        var hitEdgeDistance = Float.MAX_VALUE
                        for (e in edgesNow) {
                            val p = projectNode(e.from, w, h, state.scale, state.pan)
                            val q = projectNode(e.to, w, h, state.scale, state.pan)
                            val c = curveControl(p, q)
                            for (i in 0..16) {
                                val d = distance(curvePoint(p, c, q, i / 16f), tap)
                                if (d < hitEdgeDistance) {
                                    hitEdgeDistance = d
                                    hitEdge = e
                                }
                            }
                        }
                        val pickedEdge = hitEdge
                        if (pickedEdge != null && hitEdgeDistance <= 18.dp.toPx()) {
                            selected = null
                            pairNow(pickedEdge.from.node, pickedEdge.to.node)
                        } else {
                            selected = null
                        }
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val nodeR = NODE_RADIUS_DP.dp.toPx()
        val scale = state.scale
        val pan = state.pan
        val sel = selected
        val position = HashMap<RelationNode, Offset>()
        for (n in nodes) position[n.node] = projectNode(n, w, h, scale, pan)

        // 选中了一个人：和他有线的人和线保持清楚，别的淡下去
        val near = HashSet<RelationNode>()
        if (sel != null) {
            near.add(sel)
            for (e in edges) {
                if (e.from.node == sel) near.add(e.to.node)
                if (e.to.node == sel) near.add(e.from.node)
            }
        }

        // 线和箭头
        for (e in edges) {
            val p = position[e.from.node] ?: continue
            val q = position[e.to.node] ?: continue
            val dim = sel != null && e.from.node != sel && e.to.node != sel
            val base = typeColors[e.edge.type.coerceIn(0, typeColors.size - 1)]
            val color = base.copy(alpha = if (dim) 0.18f else 1f)
            val c = curveControl(p, q)
            val path = Path().apply {
                moveTo(p.x, p.y)
                quadraticBezierTo(c.x, c.y, q.x, q.y)
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = if (e.edge.dashed) {
                        PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 8.dp.toPx()), 0f)
                    } else {
                        null
                    },
                ),
            )
            drawArrowHead(p, c, q, nodeR, color)
        }

        // 人
        for (n in nodes) {
            val p = position[n.node] ?: continue
            val dim = sel != null && n.node !in near
            val fill = relationRoleColor(n.role, colors)
            drawCircle(color = fill.copy(alpha = if (dim) 0.35f else 1f), radius = nodeR, center = p)
            if (n.node == sel) {
                drawCircle(
                    color = colors.label,
                    radius = nodeR + 3.dp.toPx(),
                    center = p,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            paint.isFakeBoldText = true
            paint.textSize = 16.sp.toPx()
            paint.color = Color.White.copy(alpha = if (dim) 0.6f else 1f).toArgb()
            drawCentered(paint, n.name.trim().take(1).ifEmpty { "?" }, p.x, p.y)
            paint.isFakeBoldText = false
            paint.textSize = 12.sp.toPx()
            paint.color = colors.label.copy(alpha = if (dim) 0.35f else 1f).toArgb()
            drawCentered(paint, shortName(n.name), p.x, p.y + nodeR + 14.dp.toPx())
        }

        // 线上的文字：放在每条线的中间
        for (e in edges) {
            val text = labelPreview(e.edge.label).take(8)
            if (text.isEmpty()) continue
            val p = position[e.from.node] ?: continue
            val q = position[e.to.node] ?: continue
            val dim = sel != null && e.from.node != sel && e.to.node != sel
            val base = typeColors[e.edge.type.coerceIn(0, typeColors.size - 1)]
            val color = base.copy(alpha = if (dim) 0.3f else 1f)
            val mid = curvePoint(p, curveControl(p, q), q, 0.5f)
            paint.isFakeBoldText = false
            paint.textSize = 11.sp.toPx()
            val textWidth = paint.measureText(text)
            val padX = 6.dp.toPx()
            val pillHeight = 18.dp.toPx()
            val topLeft = Offset(mid.x - textWidth / 2f - padX, mid.y - pillHeight / 2f)
            val pillSize = Size(textWidth + padX * 2f, pillHeight)
            drawRoundRect(
                color = colors.groupedCard.copy(alpha = if (dim) 0.5f else 0.94f),
                topLeft = topLeft,
                size = pillSize,
                cornerRadius = CornerRadius(pillHeight / 2f),
            )
            drawRoundRect(
                color = color,
                topLeft = topLeft,
                size = pillSize,
                cornerRadius = CornerRadius(pillHeight / 2f),
                style = Stroke(width = 1.dp.toPx()),
            )
            paint.color = color.toArgb()
            drawCentered(paint, text, mid.x, mid.y)
        }
    }
}

// 图例：三种人的颜色，加七种关系类型的颜色
@Composable
internal fun RelationLegend(roleNames: List<String>, typeNames: List<String>) {
    val colors = IslandTheme.colors
    val typeColors = relationTypeColors(colors)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        roleNames.forEachIndexed { index, name ->
            LegendItem(name, relationRoleColor(index, colors))
        }
        Box(Modifier.width(0.5.dp).height(14.dp).background(colors.separator))
        typeNames.forEachIndexed { index, name ->
            LegendItem(name, typeColors.getOrElse(index) { colors.gray })
        }
    }
}

@Composable
private fun LegendItem(text: String, color: Color) {
    val colors = IslandTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
        )
    }
}
