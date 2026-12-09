package com.island.phone.app.worldbook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.settings.IosSwitch
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.worldbook.WorldbookMountRepository
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosToast

private val ROW = 56.dp
private val SIDE = 20.dp
private val ACTION = 88.dp

// 世界书挂载页：这是一个共用页面，不属于世界书 App。
// 只能从各个 App 里「某个角色的设置页」（比如聊天里的私聊设置、相遇里的见面设置）打开，场景和角色由打开的那一页决定。
// 页面上就一个列表，是已挂的世界书：开关、拖动柄换顺序、左滑取消挂载，底部「添加世界书」；不分位置，位置在世界书里每个条目自己选。
// 套世界书自己的淡灰色调，日间、夜间、跟随系统都跟着全局主题走
@Composable
fun WorldbookMountScreen(
    scene: String,
    ownerType: Int,
    ownerId: Long,
    onBack: () -> Unit,
    onCreate: () -> Unit,
) {
    WorldbookTheme { WorldbookMountBody(scene, ownerType, ownerId, onBack, onCreate) }
}

@Composable
private fun WorldbookMountBody(
    scene: String,
    ownerType: Int,
    ownerId: Long,
    onBack: () -> Unit,
    onCreate: () -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(scene, ownerType, ownerId) {
        WorldbookMountState(
            scene = scene,
            ownerType = ownerType,
            ownerId = ownerId,
            mounts = WorldbookMountRepository(app.database),
            books = app.worldbookRepository,
            scope = scope,
        )
    }
    val revision = WorldbookRevision.value.intValue
    var picking by remember { mutableStateOf(false) }

    LaunchedEffect(state, revision) { state.reload() }

    Box(Modifier.fillMaxSize()) {
        WorldbookPage(title = "世界书", largeTitle = true, onBack = onBack) {
            if (state.loaded && state.allBooks.isEmpty()) {
                WorldbookEmptyState(buttonText = "去创建", onClick = onCreate)
            } else if (state.loaded) {
                MountSection(
                    state = state,
                    onAdd = {
                        if (state.candidates().isEmpty()) {
                            state.say("没有可以添加的世界书")
                        } else {
                            picking = true
                        }
                    },
                )
            }
        }

        IosChoiceDialog(
            visible = picking,
            title = "添加世界书",
            items = if (!picking) {
                emptyList()
            } else {
                state.candidates().map { book ->
                    ChoiceItem(
                        title = book.name,
                        onClick = {
                            picking = false
                            state.add(book.id)
                        },
                    )
                }
            },
            cancelText = "取消",
            onDismiss = { picking = false },
        )

        IosToast(visible = state.toastOn, text = state.toastText, onDismiss = { state.toastOn = false })
    }
}

@Composable
private fun MountSection(state: WorldbookMountState, onAdd: () -> Unit) {
    val colors = IslandTheme.colors
    val list = state.mounted
    Spacer(Modifier.height(12.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = SIDE)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.secondaryBackground),
    ) {
        if (list.isNotEmpty()) {
            ReorderColumn(
                items = list,
                keyOf = { it.id },
                rowHeight = ROW,
                onMove = { id, index -> state.move(id, index) },
            ) { mount, index, handle ->
                MountRow(
                    name = state.bookName(mount.worldbookId),
                    mount = mount,
                    handle = handle,
                    last = index == list.lastIndex,
                    onToggle = { on -> state.toggle(mount, on) },
                    onRemove = { state.remove(mount.id) },
                )
            }
            Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(colors.separator))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onAdd() }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicText(
                text = "添加世界书",
                style = TextStyle(color = colors.accent, fontSize = 17.sp),
            )
        }
    }
}

@Composable
private fun MountRow(
    name: String,
    mount: WorldbookMountEntity,
    handle: Modifier,
    last: Boolean,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    val colors = IslandTheme.colors
    val actionPx = with(LocalDensity.current) { ACTION.toPx() }
    var offset by remember(mount.id) { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(ACTION)
                .fillMaxHeight()
                .background(colors.red)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    onRemove()
                },
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = "取消挂载",
                style = TextStyle(color = Color.White, fontSize = 15.sp),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = offset }
                .background(colors.secondaryBackground)
                .pointerInput(mount.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = { offset = if (offset < -actionPx / 2f) -actionPx else 0f },
                        onDragCancel = { offset = 0f },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            offset = (offset + amount).coerceIn(-actionPx, 0f)
                        },
                    )
                },
        ) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.width(44.dp).fillMaxHeight().then(handle),
                    contentAlignment = Alignment.Center,
                ) { ReorderGlyph() }
                BasicText(
                    text = name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(
                        color = if (mount.enabled) colors.label else colors.tertiaryLabel,
                        fontSize = 17.sp,
                    ),
                )
                Spacer(Modifier.width(10.dp))
                IosSwitch(checked = mount.enabled, onChange = onToggle)
                Spacer(Modifier.width(14.dp))
            }
            if (!last) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 44.dp)
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(colors.separator),
                )
            }
        }
    }
}
