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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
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
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookKeywords
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger
import com.island.phone.data.worldbook.WorldbookEntryDraft
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.SheetAction

// 条目编辑弹窗（屏幕居中）。entry 为空表示新建。
// 标题、正文、范围（全局、指定角色、指定群聊）、触发方式（常驻、关键词）、所属分类、开关；已有条目多一个「删除」。
// 正文编辑里可以从 txt、docx 文件导入；范围、触发方式、分类这几个单选用操作表，选对象（可多选）用居中选项
@Composable
fun WorldbookEntryEditor(
    visible: Boolean,
    entry: WorldbookEntryEntity?,
    categories: List<WorldbookCategoryEntity>,
    defaultCategoryId: Long?,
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
    var scope by remember { mutableStateOf(WorldbookScope.GLOBAL) }
    var bindIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var trigger by remember { mutableStateOf(WorldbookTrigger.ALWAYS) }
    var keywordText by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf<Long?>(null) }

    var bodyDialog by remember { mutableStateOf(false) }
    var scopeDialog by remember { mutableStateOf(false) }
    var bindDialog by remember { mutableStateOf(false) }
    var triggerDialog by remember { mutableStateOf(false) }
    var categoryDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var importRequest by remember { mutableStateOf<PersonaImportRequest?>(null) }

    LaunchedEffect(visible, entry?.id) {
        if (visible) {
            title = entry?.title ?: ""
            body = entry?.body ?: ""
            enabled = entry?.enabled ?: true
            scope = entry?.scope ?: WorldbookScope.GLOBAL
            bindIds = WorldbookIdList.parse(entry?.bindIds)
            trigger = entry?.triggerMode ?: WorldbookTrigger.ALWAYS
            keywordText = WorldbookKeywords.parse(entry?.keywords).joinToString("，")
            categoryId = if (entry != null) entry.categoryId else defaultCategoryId
        }
    }

    val dismiss: () -> Unit = {
        focus.clearFocus()
        onDismiss()
    }
    BackHandler(enabled = visible, onBack = dismiss)

    val roleNames = roles.associate { it.id to it.name }
    val scopeText = when (scope) {
        WorldbookScope.CHARACTER -> "指定角色"
        WorldbookScope.GROUP -> "指定群聊"
        else -> "全局"
    }
    val bindText = when (scope) {
        WorldbookScope.CHARACTER -> bindIds.mapNotNull { roleNames[it] }.joinToString("、").ifEmpty { "未选" }
        else -> "还没有群聊"
    }
    val categoryText = categories.firstOrNull { it.id == categoryId }?.name ?: "没分类"
    val bodyText = body.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(20) ?: "空"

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
                        .padding(horizontal = 20.dp)
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxCard)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.secondaryBackground)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                        .verticalScroll(rememberScrollState()),
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 14.dp), contentAlignment = Alignment.Center) {
                        BasicText(
                            text = if (entry == null) "新建条目" else "编辑条目",
                            style = TextStyle(
                                color = colors.label,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
                    Column(
                        Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.tertiaryBackground),
                    ) {
                        EditLine("标题", title, { title = it.replace("\n", "").take(60) }, title.isBlank())
                        EditLineDivider()
                        ValueRow("正文", bodyText) { bodyDialog = true }
                        EditLineDivider()
                        ValueRow("范围", scopeText) { scopeDialog = true }
                        if (scope != WorldbookScope.GLOBAL) {
                            EditLineDivider()
                            ValueRow("对象", bindText) { bindDialog = true }
                        }
                        EditLineDivider()
                        ValueRow("触发", if (trigger == WorldbookTrigger.KEYWORD) "关键词" else "常驻") { triggerDialog = true }
                        if (trigger == WorldbookTrigger.KEYWORD) {
                            EditLineDivider()
                            EditLine("关键词", keywordText, { keywordText = it.replace("\n", "").take(300) }, false)
                        }
                        EditLineDivider()
                        ValueRow("分类", categoryText) { categoryDialog = true }
                        EditLineDivider()
                        Row(
                            Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp),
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
                    Spacer(Modifier.height(16.dp))
                    EditDivider()
                    EditButton("保存", colors.accent, bold = true, enabled = title.isNotBlank()) {
                        focus.clearFocus()
                        onSave(
                            WorldbookEntryDraft(
                                title = title.trim(),
                                body = body,
                                enabled = enabled,
                                categoryId = categoryId,
                                scope = scope,
                                bindIds = if (scope == WorldbookScope.GLOBAL) emptyList() else bindIds,
                                triggerMode = trigger,
                                keywords = keywordText.split(',', '，', '、', '\n').map { it.trim() }.filter { it.isNotEmpty() },
                            ),
                        )
                    }
                    if (entry != null) {
                        EditDivider()
                        EditButton("删除", colors.red) { confirmDelete = true }
                    }
                    EditDivider()
                    EditButton("取消", colors.accent, onClick = dismiss)
                }
            }
        }

        IosLongTextDialog(
            visible = bodyDialog,
            title = "正文",
            text = body,
            maxLength = 30000,
            saveText = "保存",
            cancelText = "取消",
            resetText = null,
            onSave = {
                body = it
                bodyDialog = false
            },
            onReset = {},
            onDismiss = { bodyDialog = false },
            importText = "从文件导入（txt、docx）",
            onImport = { current, apply -> importRequest = PersonaImportRequest(current, apply) },
        )

        // 要放在正文弹窗的后面，「覆盖还是接在后面」的选项才会显示在它上面
        PersonaImportLayer(request = importRequest, onStarted = { importRequest = null })

        IosActionSheet(
            visible = scopeDialog,
            actions = listOf(
                WorldbookScope.GLOBAL to "全局",
                WorldbookScope.CHARACTER to "指定角色",
                WorldbookScope.GROUP to "指定群聊",
            ).map { (value, label) ->
                SheetAction(label, selected = scope == value) {
                    if (scope != value) bindIds = emptyList()
                    scope = value
                    scopeDialog = false
                }
            },
            cancelText = "取消",
            onDismiss = { scopeDialog = false },
        )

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

        IosActionSheet(
            visible = triggerDialog,
            actions = listOf(
                SheetAction("常驻", selected = trigger == WorldbookTrigger.ALWAYS) {
                    trigger = WorldbookTrigger.ALWAYS
                    triggerDialog = false
                },
                SheetAction("关键词", selected = trigger == WorldbookTrigger.KEYWORD) {
                    trigger = WorldbookTrigger.KEYWORD
                    triggerDialog = false
                },
            ),
            cancelText = "取消",
            onDismiss = { triggerDialog = false },
        )

        IosActionSheet(
            visible = categoryDialog,
            actions = buildList {
                add(
                    SheetAction("没分类", selected = categoryId == null) {
                        categoryId = null
                        categoryDialog = false
                    },
                )
                categories.forEach { category ->
                    add(
                        SheetAction(category.name, selected = categoryId == category.id) {
                            categoryId = category.id
                            categoryDialog = false
                        },
                    )
                }
            },
            cancelText = "取消",
            onDismiss = { categoryDialog = false },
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
    }
}

@Composable
private fun EditLine(label: String, value: String, onChange: (String) -> Unit, error: Boolean) {
    val colors = IslandTheme.colors
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            modifier = Modifier.padding(end = 12.dp),
            maxLines = 1,
            style = TextStyle(color = if (error) colors.red else colors.secondaryLabel, fontSize = 17.sp),
        )
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = if (error) colors.red else colors.label, fontSize = 17.sp),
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
            .height(44.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            modifier = Modifier.padding(end = 12.dp),
            maxLines = 1,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp),
        )
        BasicText(
            text = value,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = colors.label, fontSize = 17.sp, textAlign = TextAlign.End),
        )
        SettingsChevron()
    }
}

@Composable
private fun EditLineDivider() {
    Box(Modifier.padding(start = 12.dp).fillMaxWidth().height(0.5.dp).background(IslandTheme.colors.separator))
}

@Composable
private fun EditDivider() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(IslandTheme.colors.separator))
}

@Composable
private fun EditButton(
    text: String,
    color: Color,
    bold: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(if (pressed && enabled) colors.fill else Color.Transparent)
            .clickable(enabled = enabled, interactionSource = source, indication = null, onClick = onClick),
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
