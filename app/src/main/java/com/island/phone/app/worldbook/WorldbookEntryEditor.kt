package com.island.phone.app.worldbook

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.chat.PersonaImportLayer
import com.island.phone.app.chat.PersonaImportRequest
import com.island.phone.app.settings.IosSwitch
import com.island.phone.app.settings.SettingsChevron
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookInject
import com.island.phone.data.db.worldbook.WorldbookKeywords
import com.island.phone.data.db.worldbook.WorldbookPosition
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger
import com.island.phone.data.worldbook.WorldbookEntryDraft
import com.island.phone.ui.control.IosSegmented
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog

private const val BODY_MAX = 30000

// 正文框最高 240dp，再长就在框里面上下滚动，不会把整张卡片撑得很长
private val BODY_MAX_HEIGHT = 240.dp

// 条目编辑弹窗（屏幕居中的大卡片，不是底部抽屉）。entry 为空表示新建。
// 顶上一条栏：左「取消」、中间标题、右「完成」；下面可以滚动：大标题输入、正文直接在卡片里写（可从 txt、docx 导入，正文框限高，内容多了在框里滚动）、
// 位置（最高、前、中、后四选一）、范围和触发方式用分段控件直接切、选对象用居中选项、注入数字（同一个位置里数字越大越先读）、启用开关；已有条目最下面多一个红色「删除条目」。
// 没有条目分类，分类是给整本书分的
@Composable
fun WorldbookEntryEditor(
    visible: Boolean,
    entry: WorldbookEntryEntity?,
    roles: List<CharacterEntity>,
    onSave: (WorldbookEntryDraft) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = IslandTheme.colors
    val focus = LocalFocusManager.current
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(true) }
    var slot by remember { mutableStateOf(WorldbookPosition.DEFAULT) }
    var scope by remember { mutableStateOf(WorldbookScope.GLOBAL) }
    var bindIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var trigger by remember { mutableStateOf(WorldbookTrigger.ALWAYS) }
    var keywordText by remember { mutableStateOf("") }
    var injectText by remember { mutableStateOf(WorldbookInject.DEFAULT.toString()) }

    var bindDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var importRequest by remember { mutableStateOf<PersonaImportRequest?>(null) }

    LaunchedEffect(visible, entry?.id) {
        if (visible) {
            title = entry?.title ?: ""
            body = entry?.body ?: ""
            enabled = entry?.enabled ?: true
            slot = WorldbookPosition.clean(entry?.slot ?: WorldbookPosition.DEFAULT)
            scope = entry?.scope ?: WorldbookScope.GLOBAL
            bindIds = WorldbookIdList.parse(entry?.bindIds)
            trigger = entry?.triggerMode ?: WorldbookTrigger.ALWAYS
            keywordText = WorldbookKeywords.parse(entry?.keywords).joinToString("，")
            injectText = (entry?.injectOrder ?: WorldbookInject.DEFAULT).toString()
        }
    }

    val dismiss: () -> Unit = {
        focus.clearFocus()
        onDismiss()
    }
    BackHandler(enabled = visible, onBack = dismiss)

    val roleNames = roles.associate { it.id to it.name }
    val bindText = when (scope) {
        WorldbookScope.CHARACTER -> bindIds.mapNotNull { roleNames[it] }.joinToString("、").ifEmpty { "未选" }
        else -> "还没有群聊"
    }
    val scopeValues = listOf(WorldbookScope.GLOBAL, WorldbookScope.CHARACTER, WorldbookScope.GROUP)
    val scopeIndex = scopeValues.indexOf(scope).coerceAtLeast(0)

    val save: () -> Unit = {
        if (title.isNotBlank()) {
            focus.clearFocus()
            onSave(
                WorldbookEntryDraft(
                    title = title.trim(),
                    body = body,
                    enabled = enabled,
                    scope = scope,
                    bindIds = if (scope == WorldbookScope.GLOBAL) emptyList() else bindIds,
                    triggerMode = trigger,
                    keywords = keywordText.split(',', '，', '、', '\n').map { it.trim() }.filter { it.isNotEmpty() },
                    injectOrder = WorldbookInject.clamp(injectText.toIntOrNull() ?: WorldbookInject.DEFAULT),
                    slot = slot,
                ),
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = visible, enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismiss),
            )
        }

        BoxWithConstraints(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            val maxCard = (maxHeight - 32.dp).coerceAtLeast(240.dp)
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(250)) + scaleIn(tween(250), initialScale = 1.1f),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.96f),
            ) {
                Column(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .widthIn(max = 380.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxCard)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.secondaryBackground)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
                ) {
                    Box(Modifier.fillMaxWidth().height(52.dp)) {
                        BasicText(
                            text = if (entry == null) "新建条目" else "编辑条目",
                            modifier = Modifier.align(Alignment.Center),
                            style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                        )
                        BarButton(
                            text = "取消",
                            color = colors.accent,
                            bold = false,
                            enabled = true,
                            modifier = Modifier.align(Alignment.CenterStart),
                            onClick = dismiss,
                        )
                        BarButton(
                            text = "完成",
                            color = colors.accent,
                            bold = true,
                            enabled = title.isNotBlank(),
                            modifier = Modifier.align(Alignment.CenterEnd),
                            onClick = save,
                        )
                    }
                    FullDivider()
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp)
                            .padding(top = 14.dp, bottom = 16.dp),
                    ) {
                        Box(Modifier.fillMaxWidth()) {
                            if (title.isEmpty()) {
                                BasicText(
                                    text = "标题",
                                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                                )
                            }
                            BasicTextField(
                                value = title,
                                onValueChange = { title = it.replace("\n", "").take(60) },
                                singleLine = true,
                                textStyle = TextStyle(color = colors.label, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.tertiaryBackground),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 150.dp, max = BODY_MAX_HEIGHT)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                Box(Modifier.fillMaxWidth().heightIn(min = 150.dp).padding(12.dp)) {
                                    if (body.isEmpty()) {
                                        BasicText(
                                            text = "正文",
                                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 17.sp),
                                        )
                                    }
                                    BasicTextField(
                                        value = body,
                                        onValueChange = { body = it.take(BODY_MAX) },
                                        textStyle = TextStyle(color = colors.label, fontSize = 17.sp, lineHeight = 23.sp),
                                        cursorBrush = SolidColor(colors.accent),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            InsetDivider(0.dp)
                            LinkRow(text = "从文件导入", onClick = {
                                focus.clearFocus()
                                importRequest = PersonaImportRequest(body) { body = it.take(BODY_MAX) }
                            })
                        }
                        Spacer(Modifier.height(16.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.tertiaryBackground),
                        ) {
                            SegmentRow(
                                label = "位置",
                                options = listOf("最高", "前", "中", "后"),
                                selected = slot.coerceIn(0, 3),
                                segmentWidth = 240.dp,
                                onSelect = { index -> slot = index },
                            )
                            InsetDivider(12.dp)
                            SegmentRow(
                                label = "范围",
                                options = listOf("全局", "角色", "群聊"),
                                selected = scopeIndex,
                                segmentWidth = 190.dp,
                                onSelect = { index ->
                                    val next = scopeValues[index]
                                    if (next != scope) bindIds = emptyList()
                                    scope = next
                                },
                            )
                            if (scope != WorldbookScope.GLOBAL) {
                                InsetDivider(12.dp)
                                ValueRow("对象", bindText) { bindDialog = true }
                            }
                            InsetDivider(12.dp)
                            SegmentRow(
                                label = "触发",
                                options = listOf("常驻", "关键词"),
                                selected = if (trigger == WorldbookTrigger.KEYWORD) 1 else 0,
                                segmentWidth = 150.dp,
                                onSelect = { index ->
                                    trigger = if (index == 1) WorldbookTrigger.KEYWORD else WorldbookTrigger.ALWAYS
                                },
                            )
                            if (trigger == WorldbookTrigger.KEYWORD) {
                                InsetDivider(12.dp)
                                EditLine("关键词", keywordText) { keywordText = it.replace("\n", "").take(300) }
                            }
                            InsetDivider(12.dp)
                            EditLine(
                                label = "注入数字",
                                value = injectText,
                                numeric = true,
                                onChange = { injectText = it.filter { c -> c.isDigit() }.take(4) },
                            )
                            InsetDivider(12.dp)
                            Row(
                                Modifier.fillMaxWidth().height(ROW_HEIGHT).padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    text = "启用",
                                    modifier = Modifier.weight(1f),
                                    style = TextStyle(color = colors.label, fontSize = 17.sp),
                                )
                                IosSwitch(checked = enabled, onChange = { enabled = it })
                            }
                        }
                        if (entry != null) {
                            Spacer(Modifier.height(16.dp))
                            DeleteBlock(onClick = { confirmDelete = true })
                        }
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = bindDialog,
            title = "选择对象",
            items = if (scope == WorldbookScope.CHARACTER && roles.isNotEmpty()) {
                roles.map { role ->
                    ChoiceItem(role.name, selected = role.id in bindIds) {
                        bindIds = if (role.id in bindIds) bindIds - role.id else bindIds + role.id
                    }
                }
            } else {
                listOf(
                    ChoiceItem(if (scope == WorldbookScope.CHARACTER) "还没有角色" else "还没有群聊") { bindDialog = false },
                )
            },
            cancelText = "完成",
            onDismiss = { bindDialog = false },
        )

        IosConfirmDialog(
            visible = confirmDelete,
            title = "删除这个条目",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )

        PersonaImportLayer(request = importRequest, onStarted = { importRequest = null })
    }
}

private val ROW_HEIGHT = 48.dp

@Composable
private fun BarButton(
    text: String,
    color: Color,
    bold: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .height(52.dp)
            .alpha(if (!enabled) 0.4f else if (pressed) 0.5f else 1f)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                color = color,
                fontSize = 17.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

@Composable
private fun SegmentRow(
    label: String,
    options: List<String>,
    selected: Int,
    segmentWidth: androidx.compose.ui.unit.Dp,
    onSelect: (Int) -> Unit,
) {
    val colors = IslandTheme.colors
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            style = TextStyle(color = colors.label, fontSize = 17.sp),
        )
        IosSegmented(
            options = options,
            selected = selected,
            onSelect = onSelect,
            modifier = Modifier.width(segmentWidth),
        )
    }
}

@Composable
private fun EditLine(label: String, value: String, numeric: Boolean = false, onChange: (String) -> Unit) {
    val colors = IslandTheme.colors
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            modifier = Modifier.padding(end = 12.dp),
            maxLines = 1,
            style = TextStyle(color = colors.label, fontSize = 17.sp),
        )
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
            textStyle = TextStyle(color = colors.label, fontSize = 17.sp, textAlign = TextAlign.End),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            modifier = Modifier.padding(end = 12.dp),
            maxLines = 1,
            style = TextStyle(color = colors.label, fontSize = 17.sp),
        )
        BasicText(
            text = value,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp, textAlign = TextAlign.End),
        )
        SettingsChevron()
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .alpha(if (pressed) 0.5f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicText(text = text, style = TextStyle(color = colors.accent, fontSize = 17.sp))
    }
}

@Composable
private fun DeleteBlock(onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) colors.fill else colors.tertiaryBackground)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = "删除条目", style = TextStyle(color = colors.red, fontSize = 17.sp))
    }
}

@Composable
private fun InsetDivider(start: androidx.compose.ui.unit.Dp) {
    Box(Modifier.padding(start = start).fillMaxWidth().height(0.5.dp).background(IslandTheme.colors.separator))
}

@Composable
private fun FullDivider() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(IslandTheme.colors.separator))
}
