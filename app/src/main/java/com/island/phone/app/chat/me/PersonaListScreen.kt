package com.island.phone.app.chat.me

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatEmptyState
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatPlusButton
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.SwipeDeleteRow
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.ui.dialog.IosConfirmDialog
import kotlinx.coroutines.launch

// 我的人设列表：点一行编辑；点右边的圆圈切换正在使用的；左滑删除；只剩一个时不能删
@Composable
fun PersonaListScreen(
    onBack: () -> Unit,
    onNew: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.personaRepository
    val scope = rememberCoroutineScope()
    val revision = ChatRevision.personas.intValue
    var items by remember { mutableStateOf<List<PersonaEntity>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<PersonaEntity?>(null) }
    var lastName by remember { mutableStateOf("") }

    LaunchedEffect(revision) {
        items = repo.all()
        loaded = true
    }

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = stringResource(R.string.chat_persona_title),
            largeTitle = false,
            backText = stringResource(R.string.chat_tab_me),
            onBack = onBack,
            trailing = { ChatPlusButton(onNew) },
        ) {
            if (loaded && items.isEmpty()) {
                ChatEmptyState(
                    buttonText = stringResource(R.string.chat_new_persona),
                    onClick = onNew,
                )
            } else {
                Spacer(Modifier.height(12.dp))
                SettingsGroup {
                    items.forEachIndexed { index, item ->
                        val row: @Composable () -> Unit = {
                            PersonaRow(
                                item = item,
                                divider = index < items.lastIndex,
                                onSwitch = {
                                    scope.launch {
                                        repo.setCurrent(item.id)
                                        ChatRevision.bumpPersonas()
                                    }
                                },
                            )
                        }
                        if (items.size > 1) {
                            SwipeDeleteRow(
                                deleteText = stringResource(R.string.chat_delete),
                                onDelete = {
                                    lastName = item.name
                                    pendingDelete = item
                                },
                                onClick = { onEdit(item.id) },
                            ) { row() }
                        } else {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { onEdit(item.id) },
                            ) { row() }
                        }
                    }
                }
            }
        }

        IosConfirmDialog(
            visible = pendingDelete != null,
            title = stringResource(R.string.chat_delete_title, lastName),
            message = stringResource(R.string.chat_delete_prefix) + stringResource(R.string.chat_delete_persona_extra),
            cancelText = stringResource(R.string.chat_cancel),
            confirmText = stringResource(R.string.chat_delete),
            destructive = true,
            onConfirm = {
                val target = pendingDelete
                pendingDelete = null
                if (target != null) {
                    scope.launch {
                        runCatching { repo.delete(target.id) }
                        ChatRevision.bumpPersonas()
                    }
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun PersonaRow(item: PersonaEntity, divider: Boolean, onSwitch: () -> Unit) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarCircle(source = item.avatarPath.orEmpty(), name = item.name, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            BasicText(
                text = item.name,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.label, fontSize = 17.sp),
            )
            Box(
                Modifier
                    .size(width = 60.dp, height = 60.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onSwitch,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val ring = colors.gray3
                val accent = colors.accent
                Canvas(Modifier.size(24.dp)) {
                    if (item.isCurrent) {
                        drawCircle(color = accent)
                        val check = Path().apply {
                            moveTo(size.width * 0.28f, size.height * 0.52f)
                            lineTo(size.width * 0.44f, size.height * 0.68f)
                            lineTo(size.width * 0.74f, size.height * 0.34f)
                        }
                        drawPath(
                            path = check,
                            color = Color.White,
                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    } else {
                        drawCircle(color = ring, style = Stroke(width = 1.6.dp.toPx()))
                    }
                }
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 72.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}
