package com.island.phone.app.chat.conversation

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatCard
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.settings.SettingsSwitchRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.service.ReplyTrace
import com.island.phone.data.db.chat.ChatSettingsEntity
import com.island.phone.data.db.chat.StickerScope
import com.island.phone.data.db.chat.StickerScopeMode
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosMultiChoiceDialog
import com.island.phone.ui.dialog.MultiChoiceItem
import kotlinx.coroutines.launch

// 私聊设置页（P9-1j 第一批）：盖在对话页上的一整页，从对话页右上角「⋯」进来，进出都没有动画。
// 搜索聊天记录、自动回复、清空聊天三项从原来的「⋯」弹窗搬到这里，点了由对话页去做；
// 表情包一行点开是居中弹窗：全部都能发 / 只发选中的分组 / 不发表情包，选分组是居中多选弹窗，选择存进这个会话自己的设置；
// 模拟真人打字速度是一个开关，默认开
@Composable
fun ConversationSettingsPage(
    visible: Boolean,
    conversationId: Long,
    autoValue: String,
    onClose: () -> Unit,
    onSearch: () -> Unit,
    onAuto: () -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(StickerScope()) }
    var humanTyping by remember { mutableStateOf(true) }
    var traceCopied by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf<List<StickerGroupEntity>>(emptyList()) }
    var modeMenu by remember { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<Set<Long>>(emptySet()) }

    LaunchedEffect(visible, conversationId) {
        if (visible) {
            val settings = runCatching { app.database.conversationDao().settingsOf(conversationId) }.getOrNull()
            current = StickerScope.of(settings)
            humanTyping = settings?.humanTyping != false
            groups = runCatching { app.stickerRepository.groups() }.getOrDefault(emptyList())
        }
    }

    BackHandler(enabled = visible, onBack = onClose)

    fun save(next: StickerScope) {
        current = next
        scope.launch {
            runCatching {
                val dao = app.database.conversationDao()
                dao.insertSettings(ChatSettingsEntity(conversationId = conversationId))
                dao.updateStickerScope(conversationId, next.mode, next.encodeGroups())
            }
        }
    }

    fun saveTyping(enabled: Boolean) {
        humanTyping = enabled
        scope.launch {
            runCatching {
                val dao = app.database.conversationDao()
                dao.insertSettings(ChatSettingsEntity(conversationId = conversationId))
                dao.updateHumanTyping(conversationId, enabled)
            }
        }
    }

    val valueText = when (current.mode) {
        StickerScopeMode.NONE -> stringResource(R.string.chat_pset_value_none)
        StickerScopeMode.GROUPS -> stringResource(
            R.string.chat_pset_value_groups,
            current.groupIds.count { id -> id == 0L || groups.any { it.id == id } },
        )
        else -> stringResource(R.string.chat_pset_value_all)
    }

    if (visible) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
            ChatPage(
                title = stringResource(R.string.chat_pset_title),
                largeTitle = false,
                backText = "",
                onBack = onClose,
            ) {
                Spacer(Modifier.height(12.dp))
                ChatCard {
                    PsetRow(
                        title = stringResource(R.string.chat_conv_search),
                        value = "",
                        divider = false,
                        onClick = onSearch,
                    )
                }
                Spacer(Modifier.height(20.dp))
                ChatCard {
                    PsetRow(
                        title = stringResource(R.string.chat_auto_title),
                        value = autoValue,
                        divider = true,
                        onClick = onAuto,
                    )
                    SettingsSwitchRow(
                        title = stringResource(R.string.chat_pset_human_typing),
                        checked = humanTyping,
                        onChange = { saveTyping(it) },
                    )
                    PsetRow(
                        title = stringResource(R.string.chat_pset_sticker),
                        value = valueText,
                        divider = true,
                        onClick = { modeMenu = true },
                    )
                    PsetRow(
                        title = stringResource(R.string.chat_pset_trace),
                        value = if (traceCopied) stringResource(R.string.chat_pset_trace_done) else "",
                        divider = false,
                        onClick = {
                            val board = context.getSystemService(ClipboardManager::class.java)
                            runCatching {
                                board.setPrimaryClip(ClipData.newPlainText("trace", ReplyTrace.dump(context)))
                                traceCopied = true
                            }
                        },
                    )
                }
                Spacer(Modifier.height(20.dp))
                ChatCard {
                    PsetRow(
                        title = stringResource(R.string.chat_conv_clear),
                        value = "",
                        divider = false,
                        destructive = true,
                        onClick = onClear,
                    )
                }
            }
        }
    }

    // 表情包范围：三选一
    IosChoiceDialog(
        visible = modeMenu,
        title = stringResource(R.string.chat_pset_sticker),
        items = listOf(
            ChoiceItem(
                title = stringResource(R.string.chat_pset_sticker_all),
                selected = current.mode == StickerScopeMode.ALL,
                onClick = {
                    modeMenu = false
                    save(StickerScope())
                },
            ),
            ChoiceItem(
                title = stringResource(R.string.chat_pset_sticker_groups),
                selected = current.mode == StickerScopeMode.GROUPS,
                onClick = {
                    modeMenu = false
                    draft = current.groupIds
                    groupMenu = true
                },
            ),
            ChoiceItem(
                title = stringResource(R.string.chat_pset_sticker_none),
                selected = current.mode == StickerScopeMode.NONE,
                onClick = {
                    modeMenu = false
                    save(StickerScope(StickerScopeMode.NONE))
                },
            ),
        ),
        cancelText = stringResource(R.string.chat_cancel),
        onDismiss = { modeMenu = false },
    )

    // 选分组：可多选，含「未分组」；一个都没选就等于不发表情包
    val ungrouped = stringResource(R.string.chat_pset_ungrouped)
    IosMultiChoiceDialog(
        visible = groupMenu,
        title = stringResource(R.string.chat_pset_sticker_groups),
        items = buildList {
            groups.forEach { group ->
                add(
                    MultiChoiceItem(
                        title = group.name,
                        checked = group.id in draft,
                        onToggle = { draft = if (group.id in draft) draft - group.id else draft + group.id },
                    ),
                )
            }
            add(
                MultiChoiceItem(
                    title = ungrouped,
                    checked = 0L in draft,
                    onToggle = { draft = if (0L in draft) draft - 0L else draft + 0L },
                ),
            )
        },
        cancelText = stringResource(R.string.chat_cancel),
        confirmText = stringResource(R.string.chat_pset_confirm),
        onConfirm = {
            groupMenu = false
            val ids = draft.filter { id -> id == 0L || groups.any { it.id == id } }.toSet()
            save(if (ids.isEmpty()) StickerScope(StickerScopeMode.NONE) else StickerScope(StickerScopeMode.GROUPS, ids))
        },
        onDismiss = { groupMenu = false },
    )
}

// 一行：左边标题，右边当前值加小箭头；清空聊天是红字、没有箭头
@Composable
private fun PsetRow(
    title: String,
    value: String,
    divider: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val chevron = colors.gray3
    Box(
        Modifier
            .fillMaxWidth()
            .background(if (pressed) colors.groupedCardSecondary else colors.groupedCard)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = title,
                style = TextStyle(color = if (destructive) colors.red else colors.label, fontSize = 17.sp),
            )
            Spacer(Modifier.weight(1f))
            if (value.isNotEmpty()) {
                BasicText(
                    text = value,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 12.dp),
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp),
                )
            }
            if (!destructive) {
                Spacer(Modifier.width(8.dp))
                Canvas(Modifier.size(width = 8.dp, height = 14.dp)) {
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, size.height / 2f)
                        lineTo(0f, size.height)
                    }
                    drawPath(
                        path = path,
                        color = chevron,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}
