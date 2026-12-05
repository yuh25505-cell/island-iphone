package com.island.phone.app.settings.api

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsPage
import com.island.phone.app.settings.SettingsRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.data.settings.ImageGenOptions
import com.island.phone.data.settings.ImageGenSettings
import com.island.phone.data.settings.ImageGenStore
import com.island.phone.net.ApiErrorKind
import com.island.phone.net.ApiException
import com.island.phone.net.ImageClient
import com.island.phone.net.ImageRequest
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max

private enum class NameMode { NEW, RENAME }

// 测试生图每次从这里随机抽一个画面，不限制生什么。提示词里填的正面提示词会接在它后面
private val TEST_SUBJECTS = listOf(
    "A cute cat sitting by a window",
    "A quiet mountain lake at sunrise",
    "A bowl of steaming ramen on a wooden table",
    "A girl holding an umbrella in the rain at night",
    "A small lighthouse on a rocky cliff by the sea",
    "A cozy cabin in a snowy forest",
    "A red fox running through autumn leaves",
    "A busy street market full of lanterns",
    "A boy flying a kite on a green hill",
    "A tiny robot watering a flower",
    "A cup of coffee and an open book on a desk",
    "A whale swimming above the clouds",
    "A sunflower field under a big blue sky",
    "An old train crossing a stone bridge",
    "A castle floating on an island in the sky",
    "A panda eating bamboo in the morning mist",
    "A neon-lit city street after the rain",
    "A fisherman on a small boat at dusk",
    "A birthday cake with candles on a table",
    "A dragon sleeping on a pile of books",
    "A bicycle leaning against a flower-covered wall",
    "An astronaut standing on a quiet moon",
    "A rabbit reading a letter under a big tree",
    "A hot air balloon over a peaceful valley",
)

@Composable
private fun rememberImageGen(store: ImageGenStore): State<ImageGenSettings> =
    store.settings.collectAsState(initial = remember { runBlocking { store.settings.first() } })

private fun promptPreview(text: String): String =
    if (text.isBlank()) "未填写" else shortText(text.replace("\n", " "), 12)

// 把图片缩到不太大再显示，免得占太多内存
private fun decodeSampled(bytes: ByteArray, maxSide: Int = 1600): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

@Composable
fun ImageGenScreen(onBack: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current.applicationContext
    val store = remember { ImageGenStore(context) }
    val apiStore = remember { ApiStore(context) }
    val scope = rememberCoroutineScope()
    val settings by rememberImageGen(store)
    val active = settings.activePreset

    var sizeDialog by remember { mutableStateOf(false) }
    var qualityDialog by remember { mutableStateOf(false) }
    var presetDialog by remember { mutableStateOf(false) }
    var positiveDialog by remember { mutableStateOf(false) }
    var negativeDialog by remember { mutableStateOf(false) }
    var nameDialog by remember { mutableStateOf(false) }
    var nameMode by remember { mutableStateOf(NameMode.NEW) }
    var deleteDialog by remember { mutableStateOf(false) }
    var alertOn by remember { mutableStateOf(false) }
    var alertTitle by remember { mutableStateOf("") }
    var alertMessage by remember { mutableStateOf("") }
    var toastOn by remember { mutableStateOf(false) }
    var toastText by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    // 测试出来的图只放在内存里，离开这个页面就没了，不会保存
    var testImage by remember { mutableStateOf<ImageBitmap?>(null) }

    val showAlert: (String, String) -> Unit = { title, message ->
        alertTitle = title
        alertMessage = message
        alertOn = true
    }
    val toast: (String) -> Unit = {
        toastText = it
        toastOn = true
    }
    val change: ((ImageGenSettings) -> ImageGenSettings) -> Unit = { f ->
        scope.launch { store.update(f) }
    }

    val runTest: () -> Unit = {
        testJob = scope.launch {
            testing = true
            try {
                val config = apiStore.configFor(ApiKind.IMAGE)
                if (config == null || config.baseUrl.isBlank()) {
                    showAlert("无法生图", "接口地址还没填")
                    return@launch
                }
                if (config.apiKey.isBlank()) {
                    showAlert("无法生图", "密钥还没填")
                    return@launch
                }
                if (config.model.isBlank()) {
                    showAlert("无法生图", "模型名还没填")
                    return@launch
                }
                val now = store.current()
                val subject = TEST_SUBJECTS.random()
                val prompt = if (now.positive.isBlank()) {
                    subject
                } else {
                    subject + "\n" + now.positive.trim()
                }
                val bytes = ImageClient().generate(
                    config,
                    ImageRequest(
                        prompt = prompt,
                        negative = now.negative,
                        size = now.size,
                        quality = now.quality,
                    ),
                )
                val image = withContext(Dispatchers.Default) { decodeSampled(bytes) }
                if (image == null) {
                    showAlert("生图失败", "返回的图片打不开")
                } else {
                    testImage = image
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                showAlert("生图失败", describeApiError(e))
            } catch (e: Exception) {
                showAlert("生图失败", describeApiError(ApiException(ApiErrorKind.NETWORK, null, e.message.orEmpty())))
            } finally {
                testing = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        SettingsPage(title = "生成设定", largeTitle = false, backText = "生图", onBack = onBack) {
            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SettingsRow(
                    title = "图片尺寸",
                    value = ImageGenOptions.sizeLabel(settings.size),
                ) { sizeDialog = true }
                SettingsRow(
                    title = "图片质量",
                    value = ImageGenOptions.qualityLabel(settings.quality),
                    divider = false,
                ) { qualityDialog = true }
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(
                    title = "正面提示词",
                    value = promptPreview(settings.positive),
                ) { positiveDialog = true }
                SettingsRow(
                    title = "负面提示词",
                    value = promptPreview(settings.negative),
                    divider = false,
                ) { negativeDialog = true }
            }
            SettingsGap()
            SettingsGroup {
                SettingsRow(
                    title = "提示词预设",
                    value = if (active != null) shortText(active.name.ifBlank { "未命名" }, 12) else "自定义",
                    divider = active != null,
                ) { presetDialog = true }
                if (active != null) {
                    SettingsActionRow(title = "重命名当前预设", divider = true) {
                        nameMode = NameMode.RENAME
                        nameDialog = true
                    }
                    SettingsActionRow(title = "删除当前预设", color = colors.red) {
                        deleteDialog = true
                    }
                }
            }
            SettingsGap()
            SettingsGroup {
                SettingsActionRow(
                    title = if (testing) "生成中，点击取消" else "测试生图",
                    divider = testImage != null,
                ) {
                    if (testing) testJob?.cancel() else runTest()
                }
                val image = testImage
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(image.width.toFloat() / image.height.toFloat()),
                    )
                    SettingsActionRow(title = "清除图片", color = colors.red) { testImage = null }
                }
            }
        }

        IosChoiceDialog(
            visible = sizeDialog,
            title = "图片尺寸",
            items = ImageGenOptions.sizes.map { (value, label) ->
                ChoiceItem(title = label, selected = settings.size == value) {
                    sizeDialog = false
                    change { it.copy(size = value) }
                }
            },
            cancelText = "取消",
            onDismiss = { sizeDialog = false },
        )

        IosChoiceDialog(
            visible = qualityDialog,
            title = "图片质量",
            items = ImageGenOptions.qualities.map { (value, label) ->
                ChoiceItem(title = label, selected = settings.quality == value) {
                    qualityDialog = false
                    change { it.copy(quality = value) }
                }
            },
            cancelText = "取消",
            onDismiss = { qualityDialog = false },
        )

        IosChoiceDialog(
            visible = presetDialog,
            title = "提示词预设",
            items = buildList {
                add(
                    ChoiceItem(title = "自定义", selected = active == null) {
                        presetDialog = false
                        change { it.clearActive() }
                    },
                )
                settings.presets.forEach { p ->
                    add(
                        ChoiceItem(title = p.name.ifBlank { "未命名" }, selected = p.id == settings.activePresetId) {
                            presetDialog = false
                            change { it.usePreset(p.id) }
                        },
                    )
                }
                add(
                    ChoiceItem(title = "新建预设") {
                        presetDialog = false
                        nameMode = NameMode.NEW
                        nameDialog = true
                    },
                )
            },
            cancelText = "取消",
            onDismiss = { presetDialog = false },
        )

        IosLongTextDialog(
            visible = positiveDialog,
            title = "正面提示词",
            text = settings.positive,
            maxLength = 2000,
            saveText = "保存",
            cancelText = "取消",
            resetText = if (settings.positive.isNotEmpty()) "清空" else null,
            onSave = { text ->
                positiveDialog = false
                change { it.withPositive(text.trim()) }
            },
            onReset = {
                positiveDialog = false
                change { it.withPositive("") }
            },
            onDismiss = { positiveDialog = false },
        )

        IosLongTextDialog(
            visible = negativeDialog,
            title = "负面提示词",
            text = settings.negative,
            maxLength = 2000,
            saveText = "保存",
            cancelText = "取消",
            resetText = if (settings.negative.isNotEmpty()) "清空" else null,
            onSave = { text ->
                negativeDialog = false
                change { it.withNegative(text.trim()) }
            },
            onReset = {
                negativeDialog = false
                change { it.withNegative("") }
            },
            onDismiss = { negativeDialog = false },
        )

        IosFormDialog(
            visible = nameDialog,
            title = if (nameMode == NameMode.NEW) "新建预设" else "重命名预设",
            fields = listOf(FormField(label = "预设名称", maxLength = 30)),
            values = listOf(if (nameMode == NameMode.RENAME) active?.name.orEmpty() else ""),
            saveText = "保存",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                nameDialog = false
                if (text.isNotBlank()) {
                    if (nameMode == NameMode.NEW) {
                        change { it.addPreset(text) }
                        toast("已保存预设")
                    } else {
                        change { it.renameActive(text) }
                    }
                }
            },
            onDismiss = { nameDialog = false },
        )

        IosConfirmDialog(
            visible = deleteDialog,
            title = "删除当前预设",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                deleteDialog = false
                change { it.deleteActive() }
            },
            onDismiss = { deleteDialog = false },
        )

        IosAlertDialog(
            visible = alertOn,
            title = alertTitle,
            message = alertMessage,
            okText = "好",
            onDismiss = { alertOn = false },
        )

        IosToast(visible = toastOn, text = toastText, onDismiss = { toastOn = false })
    }
}
