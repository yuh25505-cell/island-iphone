package com.island.phone.app.chat.contacts

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandColors
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.character.RelationEdge
import com.island.phone.data.character.RelationNode
import com.island.phone.data.character.RelationTree
import com.island.phone.data.db.character.RelationKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// 关系网：每个人是一个头像点，每条有方向的关系是一条线。
// 线的颜色是关系类型，箭头指向「对谁的态度」，虚线是虚线关系；a→b 和 b→a 是各自一条，分在两侧弯出去。
// 线只画在两个头像外圈之间，不会穿进头像的边框线里。
// 头像外面一圈的颜色是身份（角色、NPC、我）。
// 头像可以直接拖动换位置，拖完自动记住；空白处拖动是平移，双指是缩放。
// 点一个人再点另一个人，或者直接点一条线，打开这一对人的编辑弹窗。

internal const val ROLE_CHAR = 0
internal const val ROLE_NPC = 1
internal const val ROLE_ME = 2

private const val NODE_RADIUS_DP = 24

// 头像外圈和线之间留的空隙；箭头的长度
private const val LINE_GAP_DP = 3
private const val ARROW_LENGTH_DP = 10

// 关系网当前的拖动和缩放，放在页面上，导航栏的「复位」要用。
// dragged 是这次打开后被拖过的人的位置（相对坐标），优先于自动摆放和已经存过的位置。
class RelationViewState {
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    val dragged = mutableStateMapOf<RelationNode, Offset>()
    val moved: Boolean get() = scale != 1f || pan != Offset.Zero

    // 复位：只回到默认的平移和缩放，不动人的位置
    fun reset() {
        scale = 1f
        pan = Offset.Zero
    }
}

internal class WebNode(
    val node: RelationNode,
    val name: String,
    val avatar: String,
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

// 摆点：当前角色在正中间，NPC 和我的人设围成一圈，人多了就分里外两圈。
// 已经存过位置的人用存的位置
internal fun layoutWebNodes(tree: RelationTree): List<WebNode> {
    val saved = tree.positions
    val result = ArrayList<WebNode>()
    val rootNode = RelationNode.character(tree.root.id)
    val rootSaved = saved[rootNode]
    result.add(
        WebNode(
            rootNode,
            tree.root.name,
            tree.root.avatarPath.orEmpty(),
            ROLE_CHAR,
            rootSaved?.first ?: 0f,
            rootSaved?.second ?: 0f,
        ),
    )
    val others = ArrayList<WebNode>()
    tree.npcs.forEach {
        others.add(WebNode(RelationNode.character(it.id), it.name, it.avatarPath.orEmpty(), ROLE_NPC, 0f, 0f))
    }
    tree.personas.forEach {
        others.add(WebNode(RelationNode.persona(it.id), it.name, it.avatarPath.orEmpty(), ROLE_ME, 0f, 0f))
    }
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
        val point = saved[item.node]
        result.add(
            WebNode(item.node, item.name, item.avatar, item.role, point?.first ?: x, point?.second ?: y),
        )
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

// 一个人现在的相对坐标：这次拖过的优先，其次是存过的或自动摆放的
private fun unitOf(n: WebNode, state: RelationViewState): Offset =
    state.dragged[n.node] ?: Offset(n.x, n.y)

// 相对坐标变成画布上的像素位置
private fun project(u: Offset, w: Float, h: Float, scale: Float, pan: Offset): Offset {
    val r = min(w, h) * 0.34f * scale
    return Offset(w / 2f + pan.x + u.x * r, h / 2f + pan.y + u.y * r)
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

// 线真正要画的那一段：从 p 头像外圈往外 startGap 处开始，到 q 头像外圈前 endGap 处结束。
// 两个头像贴得太近、没有可画的位置时返回空
private fun visibleRange(p: Offset, c: Offset, q: Offset, startGap: Float, endGap: Float): Pair<Float, Float>? {
    var t0 = 0f
    while (t0 < 1f && distance(curvePoint(p, c, q, t0), p) < startGap) t0 += 0.01f
    var t1 = 1f
    while (t1 > 0f && distance(curvePoint(p, c, q, t1), q) < endGap) t1 -= 0.01f
    return if (t1 - t0 > 0.02f) t0 to t1 else null
}

// 从原曲线上截出 t0 到 t1 这一段，仍然是一条平滑的弯线
private fun subCurve(p: Offset, c: Offset, q: Offset, t0: Float, t1: Float): Path {
    val s = curvePoint(p, c, q, t0)
    val e = curvePoint(p, c, q, t1)
    val k = t1 - t0
    val cx = s.x + k * ((1f - t0) * (c.x - p.x) + t0 * (q.x - c.x))
    val cy = s.y + k * ((1f - t0) * (c.y - p.y) + t0 * (q.y - c.y))
    return Path().apply {
        moveTo(s.x, s.y)
        quadraticBezierTo(cx, cy, e.x, e.y)
    }
}

private fun labelPreview(text: String): String =
    text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()

private fun shortName(name: String): String = if (name.length > 6) name.take(5) + "…" else name

private fun DrawScope.drawCentered(paint: Paint, text: String, cx: Float, cy: Float) {
    drawContext.canvas.nativeCanvas.drawText(text, cx, cy - (paint.ascent() + paint.descent()) / 2f, paint)
}

private fun DrawScope.drawArrowHead(p: Offset, c: Offset, q: Offset, nodeR: Float, color: Color) {
    var t = 1f
    val gap = nodeR + LINE_GAP_DP.dp.toPx()
    while (t > 0.1f && distance(curvePoint(p, c, q, t), q) < gap) t -= 0.01f
    val tip = curvePoint(p, c, q, t)
    val dx = 2f * (1f - t) * (c.x - p.x) + 2f * t * (q.x - c.x)
    val dy = 2f * (1f - t) * (c.y - p.y) + 2f * t * (q.y - c.y)
    val len = sqrt(dx * dx + dy * dy)
    if (len < 0.001f) return
    val ux = dx / len
    val uy = dy / len
    val length = ARROW_LENGTH_DP.dp.toPx()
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

// 关系网的画布。底下一层画线和线上的字，上面一层是每个人的头像（可点、可拖）。
// onMoved：一个人被拖完时调用，传出这个人和他的新位置，由调用方存起来。
@Composable
internal fun RelationWeb(
    tree: RelationTree,
    state: RelationViewState,
    onPair: (RelationNode, RelationNode) -> Unit,
    onMoved: (RelationNode, Float, Float) -> Unit,
) {
    val colors = IslandTheme.colors
    val nodes = remember(tree) { layoutWebNodes(tree) }
    val edges = remember(tree) { buildWebEdges(tree, nodes) }
    var selected by remember(tree) { mutableStateOf<RelationNode?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val edgesNow by rememberUpdatedState(edges)
    val pairNow by rememberUpdatedState(onPair)
    val movedNow by rememberUpdatedState(onMoved)
    val paint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    val typeColors = relationTypeColors(colors)

    // 选中了一个人：和他有线的人和线保持清楚，别的淡下去
    val sel = selected
    val near = HashSet<RelationNode>()
    if (sel != null) {
        near.add(sel)
        for (e in edges) {
            if (e.from.node == sel) near.add(e.to.node)
            if (e.to.node == sel) near.add(e.from.node)
        }
    }

    Box(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(380.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.groupedCard)
            .onSizeChanged { box = it },
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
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
                        var hitEdge: WebEdge? = null
                        var hitEdgeDistance = Float.MAX_VALUE
                        for (e in edgesNow) {
                            val p = project(unitOf(e.from, state), w, h, state.scale, state.pan)
                            val q = project(unitOf(e.to, state), w, h, state.scale, state.pan)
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
                        selected = null
                        if (pickedEdge != null && hitEdgeDistance <= 18.dp.toPx()) {
                            pairNow(pickedEdge.from.node, pickedEdge.to.node)
                        }
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            val nodeR = NODE_RADIUS_DP.dp.toPx()
            val scale = state.scale
            val pan = state.pan
            val position = HashMap<RelationNode, Offset>()
            for (n in nodes) position[n.node] = project(unitOf(n, state), w, h, scale, pan)

            // 线和箭头：线只画在两个头像外圈之间，终点退到箭头后面
            for (e in edges) {
                val p = position[e.from.node] ?: continue
                val q = position[e.to.node] ?: continue
                val dim = sel != null && e.from.node != sel && e.to.node != sel
                val base = typeColors[e.edge.type.coerceIn(0, typeColors.size - 1)]
                val color = base.copy(alpha = if (dim) 0.18f else 1f)
                val c = curveControl(p, q)
                val range = visibleRange(
                    p,
                    c,
                    q,
                    nodeR + LINE_GAP_DP.dp.toPx(),
                    nodeR + (LINE_GAP_DP + ARROW_LENGTH_DP - 2).dp.toPx(),
                ) ?: continue
                val path = subCurve(p, c, q, range.first, range.second)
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

        // 每个人的头像：点一下选中，再点另一个人打开编辑；按住拖动换位置
        if (box.width > 0) {
            nodes.forEach { n ->
                WebNodeView(
                    node = n,
                    state = state,
                    box = box,
                    selected = n.node == sel,
                    dim = sel != null && n.node !in near,
                    onTap = {
                        val first = selected
                        if (first == null) {
                            selected = n.node
                        } else if (first == n.node) {
                            selected = null
                        } else if (first.kind == RelationKind.PERSONA && n.node.kind == RelationKind.PERSONA) {
                            selected = n.node
                        } else {
                            selected = null
                            pairNow(first, n.node)
                        }
                    },
                    onMoved = { x, y -> movedNow(n.node, x, y) },
                )
            }
        }
    }
}

@Composable
private fun WebNodeView(
    node: WebNode,
    state: RelationViewState,
    box: IntSize,
    selected: Boolean,
    dim: Boolean,
    onTap: () -> Unit,
    onMoved: (Float, Float) -> Unit,
) {
    val colors = IslandTheme.colors
    val w = box.width.toFloat()
    val h = box.height.toFloat()
    val p = project(unitOf(node, state), w, h, state.scale, state.pan)
    val ring = if (selected) colors.label else relationRoleColor(node.role, colors)
    val tapNow by rememberUpdatedState(onTap)
    val movedNow by rememberUpdatedState(onMoved)
    val boxNow by rememberUpdatedState(box)

    Column(
        Modifier
            .width(80.dp)
            .offset { IntOffset((p.x - 40.dp.toPx()).roundToInt(), (p.y - NODE_RADIUS_DP.dp.toPx()).roundToInt()) }
            .alpha(if (dim) 0.35f else 1f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size((NODE_RADIUS_DP * 2).dp)
                .border(if (selected) 3.dp else 2.dp, ring, CircleShape)
                .pointerInput(node.node) {
                    detectTapGestures { tapNow() }
                }
                .pointerInput(node.node) {
                    detectDragGestures(
                        onDragEnd = {
                            val u = state.dragged[node.node]
                            if (u != null) movedNow(u.x, u.y)
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            val size = boxNow
                            val r = min(size.width, size.height) * 0.34f * state.scale
                            if (r > 0f) {
                                val current = state.dragged[node.node] ?: Offset(node.x, node.y)
                                state.dragged[node.node] = Offset(
                                    (current.x + drag.x / r).coerceIn(-2.5f, 2.5f),
                                    (current.y + drag.y / r).coerceIn(-2.5f, 2.5f),
                                )
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            AvatarCircle(source = node.avatar, name = node.name, size = ((NODE_RADIUS_DP - 4) * 2).dp)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(colors.groupedCard.copy(alpha = 0.85f))
                .padding(horizontal = 5.dp, vertical = 1.dp),
        ) {
            BasicText(
                text = shortName(node.name),
                maxLines = 1,
                style = TextStyle(color = colors.label, fontSize = 12.sp),
            )
        }
    }
}

// 图例：三种身份的外圈颜色，加七种关系类型的颜色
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
