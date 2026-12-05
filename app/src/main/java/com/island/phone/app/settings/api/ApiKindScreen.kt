package com.island.phone.app.settings.api

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.app.settings.SettingsRow
import com.island.phone.app.settings.SettingsSliderRow
import com.island.phone.app.settings.SettingsSwitchRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiKindConfig
import com.island.phone.data.settings.ApiPreset
import com.island.phone.data.settings.ApiStore
import com.island.phone.data.settings.OfficialApis
import com.island.phone.data.settings.endpoint
import com.island.phone.data.settings.tierValueText
import com.island.phone.net.ApiConfig
import com.island.phone.net.ApiErrorKind
import com.island.phone.net.ApiException
import com.island.phone.net.ApiFormat
import com.island.phone.net.ApiProbe
import com.island.phone.net.ChatClient
import com.island.phone.net.FormatProbe
import com.island.phone.net.FormatTier
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

private enum class KindField { URL, KEY, GID, MODEL, NEW_PRESET, DIMENSIONS, BATCH, MAX_CHARS, TOP_N }

// 数字输入框里填的内容变成数字；空的或填错的都当作 0（默认、不限制）
private fun numberOf(text: String, cap: Int): Int =
    text.toLongOrNull()?.coerceIn(0L, cap.toLong())?.toInt() ?: 0

private fun numberText(value: Int, empty: String): String = if (value > 0) value.toString() else empty

@Composable
fun ApiKindScreen(
    kindKey: String,
    onBack: () -> Unit,
    onOpenPresets: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenImageGen: () -> Unit = {},
) {
    val colors = IslandTheme.colors
    val kind = ApiKind.fromKey(kindKey) ?: ApiKind.CHAT
    val context = LocalContext.current.applicationContext
    val store = remember { ApiStore(context) }
    val scope = rememberCoroutineScope()
    val presets by rememberApiPresets(store)
    val configs by rememberApiKindConfigs(store)
    val cfg = configs[kind] ?: ApiKindConfig(stream = kind.chatLike)
    val linked = presets.firstOrNull { it.id == cfg.presetId }

    var presetSheet by remember { mutableStateOf(false) }
    var officialSheet by remember { mutableStateOf(false) }
    var formatSheet by remember { mutableStateOf(false) }
    var tierDialog by remember { mutableStateOf(false) }
    var clearSheet by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(KindField.URL) }
    var dialogOn by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var resultOn by remember { mutableStateOf(false) }
    var resultTitle by remember { mutableStateOf("") }
    var resultMessage by remember { mutableStateOf("") }
    var toastOn by remember { mutableStateOf(false) }
    var toastText by remember { mutableStateOf("") }

    val save: (ApiKindConfig) -> Unit = { scope.launch { store.saveKindConfig(kind, it) } }
    val toast: (String) -> Unit = {
        toastText = it
        toastOn = true
    }
    val openField: (KindField) -> Unit = {
        field = it
        dialogOn = true
    }

    val runTest: () -> Unit = {
        scope.launch {
            testing = true
            val problem = when {
                cfg.baseUrl.isBlank() -> "接口地址还没填"
                cfg.apiKey.isBlank() -> "密钥还没填"
                kind.chatLike && cfg.model.isBlank() -> "模型名还没填"
                else -> null
            }
            if (problem != null) {
                resultTitle = "无法测试"
                resultMessage = problem
            } else {
                val config = ApiConfig(
                    format = cfg.format,
                    baseUrl = cfg.baseUrl.trim(),
                    apiKey = cfg.apiKey.trim(),
                    model = cfg.model.trim(),
                    stream = cfg.stream,
                    temperature = cfg.temperature,
                    groupId = cfg.groupId.trim(),
                )
                val error = try {
                    if (kind.chatLike) {
                        ChatClient().testConnection(config)
                    } else {
                        ApiProbe.probe(config, kind.endpoint)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ApiException(ApiErrorKind.NETWORK, null, e.message.orEmpty())
                }
                if (error == null) {
                    resultTitle = "连接成功"
                    resultMessage = if (kind.chatLike) {
                        // 连上了再顺带探测格式保障档位，结果记在这个功能上
                        val probed = try {
                            FormatProbe.probe(config)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            FormatTier.PLAIN
                        }
                        store.saveProbedTier(kind, probed, cfg)
                        val used = if (cfg.formatTier != FormatTier.AUTO) cfg.formatTier else probed
                        "格式保障：第 ${used.level} 档"
                    } else {
                        "服务器可以连上，密钥没有被拒绝"
                    }
                } else {
                    resultTitle = "连接失败"
                    resultMessage = describeApiError(error)
                }
            }
            resultOn = true
            testing = false
        }
    }

    val batchTitle = if (kind == ApiKind.RERANK) "单次候选条数" else "单次发送条数"
    val fieldLabel = when (field) {
        KindField.URL -> "接口地址"
        KindField.KEY -> "密钥"
        KindField.GID -> "GID"
        KindField.MODEL -> "模型"
        KindField.NEW_PRESET -> "预设名称"
        KindField.DIMENSIONS -> "向量维度"
        KindField.BATCH -> batchTitle
        KindField.MAX_CHARS -> "单条最大字数"
        KindField.TOP_N -> "返回条数"
    }
    val fieldIsNumber = when (field) {
        KindField.DIMENSIONS, KindField.BATCH, KindField.MAX_CHARS, KindField.TOP_N -> true
        else -> false
    }
    val fieldMax = when (field) {
        KindField.URL -> 300
        KindField.KEY -> 300
        KindField.GID -> 100
        KindField.MODEL -> 100
        KindField.NEW_PRESET -> 30
        KindField.DIMENSIONS, KindField.BATCH, KindField.MAX_CHARS, KindField.TOP_N -> 6
    }
    val fieldValue = when (field) {
        KindField.URL -> cfg.baseUrl
        KindField.KEY -> cfg.apiKey
        KindField.GID -> cfg.groupId
        KindField.MODEL -> cfg.model
        KindField.NEW_PRESET -> ""
        KindField.DIMENSIONS -> numberText(cfg.dimensions, "")
        KindField.BATCH -> numberText(cfg.batchSize, "")
        KindField.MAX_CHARS -> numberText(cfg.maxChars, "")
        KindField.TOP_N -> numberText(cfg.topN, "")
    }

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = kind.label, largeTitle = false, backText = "设置", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SettingsRow(
                    title = "预设方案",
                    value = if (linked != null) shortText(presetTitle(linked), 12) else "自定义",
                    onClick = { presetSheet = true },
                )
                SettingsRow(
                    title = "官方接口",
                    divider = false,
                    onClick = { officialSheet = true },
                )
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(title = "格式", value = formatLabel(cfg.format)) { formatSheet = true }
                if (kind.chatLike) {
                    SettingsRow(title = "格式保障", value = cfg.tierValueText()) { tierDialog = true }
                }
                SettingsRow(
                    title = "接口地址",
                    value = if (cfg.baseUrl.isBlank()) {
                        "未填写"
                    } else {
                        shortText(cfg.baseUrl.removePrefix("https://").removePrefix("http://"), 14)
                    },
                ) { openField(KindField.URL) }
                SettingsRow(title = "密钥", value = if (cfg.apiKey.isBlank()) "未填写" else "已填写") {
                    openField(KindField.KEY)
                }
                if (kind == ApiKind.MINIMAX) {
                    SettingsRow(title = "GID", value = if (cfg.groupId.isBlank()) "未填写" else "已填写") {
                        openField(KindField.GID)
                    }
                }
                SettingsRow(
                    title = "模型",
                    value = if (cfg.model.isBlank()) "未填写" else shortText(cfg.model, 14),
                ) { openField(KindField.MODEL) }
                SettingsActionRow(title = "拉取模型", onClick = onOpenModels)
            }
            if (kind != ApiKind.VECTOR && kind != ApiKind.RERANK) {
                SettingsGap()
                SettingsGroup {
                    SettingsSwitchRow(
                        title = "流式输出",
                        checked = cfg.stream,
                        divider = kind == ApiKind.CHAT,
                    ) { v -> save(cfg.copy(stream = v)) }
                    if (kind == ApiKind.CHAT) {
                        val t = cfg.temperature
                        SettingsSwitchRow(
                            title = "自定义温度",
                            checked = t != null,
                            divider = t != null,
                        ) { on -> save(cfg.copy(temperature = if (on) 0.7 else null)) }
                        if (t != null) {
                            SettingsSliderRow(
                                title = "温度",
                                valueText = String.format(Locale.US, "%.1f", t),
                                value = t.toFloat(),
                                min = 0f,
                                max = 2f,
                                step = 0.1f,
                            ) { v -> save(cfg.copy(temperature = Math.round(v * 10f) / 10.0)) }
                        }
                    }
                }
            }
            if (kind == ApiKind.VECTOR) {
                SettingsGap()
                SettingsGroup {
                    SettingsRow(
                        title = "向量维度",
                        value = numberText(cfg.dimensions, "默认"),
                    ) { openField(KindField.DIMENSIONS) }
                    SettingsRow(
                        title = batchTitle,
                        value = numberText(cfg.batchSize, "默认"),
                    ) { openField(KindField.BATCH) }
                    SettingsRow(
                        title = "单条最大字数",
                        value = numberText(cfg.maxChars, "不限制"),
                        divider = false,
                    ) { openField(KindField.MAX_CHARS) }
                }
            }
            if (kind == ApiKind.RERANK) {
                SettingsGap()
                SettingsGroup {
                    SettingsRow(
                        title = "返回条数",
                        value = numberText(cfg.topN, "全部"),
                    ) { openField(KindField.TOP_N) }
                    SettingsRow(
                        title = batchTitle,
                        value = numberText(cfg.batchSize, "默认"),
                    ) { openField(KindField.BATCH) }
                    SettingsRow(
                        title = "单条最大字数",
                        value = numberText(cfg.maxChars, "不限制"),
                    ) { openField(KindField.MAX_CHARS) }
                    val minScore = cfg.minScore
                    SettingsSwitchRow(
                        title = "过滤低分结果",
                        checked = minScore != null,
                        divider = minScore != null,
                    ) { on -> save(cfg.copy(minScore = if (on) 0.3 else null)) }
                    if (minScore != null) {
                        SettingsSliderRow(
                            title = "最低分数",
                            valueText = String.format(Locale.US, "%.2f", minScore),
                            value = minScore.toFloat(),
                            min = 0.05f,
                            max = 0.95f,
                            step = 0.05f,
                        ) { v -> save(cfg.copy(minScore = Math.round(v * 20f) / 20.0)) }
                    }
                }
            }
            if (kind == ApiKind.IMAGE) {
                SettingsGap()
                SettingsGroup {
                    SettingsRow(title = "生成设定", divider = false, onClick = onOpenImageGen)
                }
            }
            if (kind != ApiKind.IMAGE) {
                SettingsGap()
                SettingsGroup {
                    SettingsActionRow(
                        title = if (testing) "测试中…" else "测试连接",
                        enabled = !testing,
                        onClick = runTest,
                    )
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(title = "清空这项设置", color = colors.red) { clearSheet = true }
            }
        }

        IosActionSheet(
            visible = presetSheet,
            actions = buildList {
                presets.forEach { p ->
                    add(
                        SheetAction(title = presetTitle(p), selected = p.id == cfg.presetId) {
                            presetSheet = false
                            save(
                                cfg.copy(
                                    format = p.format,
                                    baseUrl = p.baseUrl,
                                    apiKey = p.apiKey,
                                    model = p.model,
                                    presetId = p.id,
                                ),
                            )
                        },
                    )
                }
                add(
                    SheetAction(title = "存为新预设") {
                        presetSheet = false
                        openField(KindField.NEW_PRESET)
                    },
                )
                if (linked != null) {
                    add(
                        SheetAction(title = "更新当前预设") {
                            presetSheet = false
                            scope.launch {
                                store.savePreset(
                                    linked.copy(
                                        format = cfg.format,
                                        baseUrl = cfg.baseUrl,
                                        apiKey = cfg.apiKey,
                                        model = cfg.model,
                                    ),
                                )
                            }
                            toast("已更新预设")
                        },
                    )
                }
                add(
                    SheetAction(title = "管理预设池") {
                        presetSheet = false
                        onOpenPresets()
                    },
                )
            },
            cancelText = "取消",
            onDismiss = { presetSheet = false },
        )

        IosActionSheet(
            visible = officialSheet,
            actions = OfficialApis.forKind(kind).map { o ->
                SheetAction(
                    title = o.name,
                    selected = cfg.format == o.format &&
                        cfg.baseUrl.trim().trimEnd('/') == o.baseUrl,
                ) {
                    officialSheet = false
                    save(cfg.copy(format = o.format, baseUrl = o.baseUrl, presetId = null))
                    toast("已填入${o.name}")
                }
            },
            cancelText = "取消",
            onDismiss = { officialSheet = false },
        )

        IosActionSheet(
            visible = formatSheet,
            actions = ApiFormat.values().map { f ->
                SheetAction(title = formatLabel(f), selected = cfg.format == f) {
                    formatSheet = false
                    save(cfg.copy(format = f))
                }
            },
            cancelText = "取消",
            onDismiss = { formatSheet = false },
        )

        IosChoiceDialog(
            visible = tierDialog,
            title = "格式保障",
            items = FormatTier.values().map { t ->
                ChoiceItem(title = t.label, selected = cfg.formatTier == t) {
                    tierDialog = false
                    save(cfg.copy(formatTier = t))
                }
            },
            cancelText = "取消",
            onDismiss = { tierDialog = false },
        )

        IosActionSheet(
            visible = clearSheet,
            actions = listOf(
                SheetAction(title = "清空这项设置", destructive = true) {
                    clearSheet = false
                    scope.launch { store.clearKindConfig(kind) }
                },
            ),
            cancelText = "取消",
            onDismiss = { clearSheet = false },
        )

        IosFormDialog(
            visible = dialogOn,
            title = fieldLabel,
            fields = listOf(
                FormField(
                    label = if (fieldIsNumber) "数字" else fieldLabel,
                    maxLength = fieldMax,
                    number = fieldIsNumber,
                ),
            ),
            values = listOf(fieldValue),
            saveText = "保存",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                when (field) {
                    KindField.URL -> save(cfg.copy(baseUrl = text))
                    KindField.KEY -> save(cfg.copy(apiKey = text))
                    KindField.GID -> save(cfg.copy(groupId = text))
                    KindField.MODEL -> save(cfg.copy(model = text))
                    KindField.NEW_PRESET -> if (text.isNotBlank()) {
                        val id = UUID.randomUUID().toString()
                        scope.launch {
                            store.savePreset(ApiPreset(id, text, cfg.format, cfg.baseUrl, cfg.apiKey, cfg.model))
                            store.saveKindConfig(kind, cfg.copy(presetId = id))
                        }
                        toast("已保存预设")
                    }
                    KindField.DIMENSIONS -> save(cfg.copy(dimensions = numberOf(text, 16384)))
                    KindField.BATCH -> save(cfg.copy(batchSize = numberOf(text, 2048)))
                    KindField.MAX_CHARS -> save(cfg.copy(maxChars = numberOf(text, 100000)))
                    KindField.TOP_N -> save(cfg.copy(topN = numberOf(text, 1000)))
                }
                dialogOn = false
            },
            onDismiss = { dialogOn = false },
        )

        IosAlertDialog(
            visible = resultOn,
            title = resultTitle,
            message = resultMessage,
            okText = "好",
            onDismiss = { resultOn = false },
        )

        IosToast(visible = toastOn, text = toastText, onDismiss = { toastOn = false })
    }
}
