package com.island.phone.app.chat.sticker

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.R
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.sticker.StickerNames
import com.island.phone.data.sticker.StickerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 从系统选图添加表情包（P9-1d）：一次选好几张，逐张弹一个居中弹窗填名字，保存或跳过后接着下一张。
// 表情面板和管理页各用一份。存进哪个分组由开始时传入
class StickerAddState(
    private val context: Context,
    private val repo: StickerRepository,
    private val scope: CoroutineScope,
) {
    private var queue by mutableStateOf<List<Uri>>(emptyList())
    private var index by mutableStateOf(0)
    private var group = 0L

    var busy by mutableStateOf(false)
        private set

    val current: Uri? get() = queue.getOrNull(index)
    val position: Int get() = index + 1
    val total: Int get() = queue.size

    fun start(uris: List<Uri>, groupId: Long) {
        if (uris.isEmpty()) return
        group = groupId
        index = 0
        queue = uris
    }

    fun skip() {
        advance()
    }

    fun cancelAll() {
        queue = emptyList()
        index = 0
    }

    fun save(name: String) {
        val uri = current ?: return
        if (busy) return
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) {
                val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                if (bytes != null) repo.addImage(bytes, name, "", group, "")
            }
            busy = false
            advance()
        }
    }

    private fun advance() {
        if (index + 1 >= queue.size) cancelAll() else index += 1
    }

    // 弹窗里的预览缩略图
    fun preview(uri: Uri, targetPx: Int): ImageBitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetPx) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?.asImageBitmap()
    } catch (e: Exception) {
        null
    }
}

// 每张图一个居中弹窗：缩略图、名字输入框、保存、跳过。名字里不能有「｜」、英文双引号、换行，输入时直接拦住
@Composable
fun StickerAddDialog(state: StickerAddState) {
    val colors = IslandTheme.colors
    val uri = state.current
    val visible = uri != null
    var name by remember(uri) { mutableStateOf("") }
    val preview by produceState<ImageBitmap?>(initialValue = null, uri) {
        value = if (uri == null) null else withContext(Dispatchers.IO) { state.preview(uri, 300) }
    }
    BackHandler(enabled = visible) { state.cancelAll() }

    StickerCenterCard(visible = visible, onDismiss = { state.cancelAll() }) {
        Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 14.dp), contentAlignment = Alignment.Center) {
            BasicText(
                text = stringResource(R.string.sticker_add_title, state.position, state.total),
                style = TextStyle(
                    color = colors.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                ),
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.tertiaryBackground),
                contentAlignment = Alignment.Center,
            ) {
                val image = preview
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(96.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.tertiaryBackground)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (name.isEmpty()) {
                    BasicText(
                        text = stringResource(R.string.sticker_name_label),
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp),
                    )
                }
                BasicTextField(
                    value = name,
                    onValueChange = { name = StickerNames.filterTyping(it) },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.label, fontSize = 17.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        StickerCardDivider()
        StickerCardButton(
            text = stringResource(R.string.sticker_save),
            color = colors.accent,
            bold = true,
            onClick = { state.save(name) },
        )
        StickerCardDivider()
        StickerCardButton(
            text = stringResource(R.string.sticker_skip),
            color = colors.accent,
            bold = false,
            onClick = { state.skip() },
        )
    }
}
