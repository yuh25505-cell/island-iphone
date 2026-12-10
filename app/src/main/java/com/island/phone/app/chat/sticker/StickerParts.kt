package com.island.phone.app.chat.sticker

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.island.phone.core.theme.IslandTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// 表情包的图片零件和居中弹窗外壳（P9-1d）

// 宫格里的小图缓存：按显示大小缩小读，最多留 200 张
object StickerImageCache {
    private val cache = LruCache<String, ImageBitmap>(200)

    private fun key(path: String, targetPx: Int) = "$path#$targetPx"

    fun peek(path: String?, targetPx: Int): ImageBitmap? {
        if (path.isNullOrEmpty()) return null
        return cache.get(key(path, targetPx))
    }

    // 在后台线程里调用
    fun load(path: String, targetPx: Int): ImageBitmap? {
        peek(path, targetPx)?.let { return it }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= targetPx) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = BitmapFactory.decodeFile(path, options) ?: return null
            val image = bitmap.asImageBitmap()
            cache.put(key(path, targetPx), image)
            image
        } catch (e: Exception) {
            null
        }
    }
}

// 静态缩略图（动图只显示第一帧），用在表情面板和管理页的宫格里
@Composable
fun StickerThumb(path: String?, targetSize: Dp, modifier: Modifier = Modifier) {
    val targetPx = with(LocalDensity.current) { targetSize.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(initialValue = StickerImageCache.peek(path, targetPx), path, targetPx) {
        if (value == null && !path.isNullOrEmpty()) {
            value = withContext(Dispatchers.IO) { StickerImageCache.load(path, targetPx) }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// 聊天里的表情包：安卓 9 及以上动图会动，更低的系统显示第一帧
@Composable
fun StickerAnimatedImage(path: String?, targetSize: Dp, modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        StickerAnimatedApi28(path, targetSize, modifier)
    } else {
        StickerThumb(path, targetSize, modifier)
    }
}

@RequiresApi(Build.VERSION_CODES.P)
@Composable
private fun StickerAnimatedApi28(path: String?, targetSize: Dp, modifier: Modifier) {
    val maxPx = with(LocalDensity.current) { targetSize.roundToPx() } * 2
    val drawable by produceState<Drawable?>(initialValue = null, path, maxPx) {
        value = if (path.isNullOrEmpty()) null else withContext(Dispatchers.IO) { loadDrawable(path, maxPx) }
    }
    val current = drawable
    if (current != null) {
        AndroidView(
            modifier = modifier,
            factory = { context -> ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
            update = { view ->
                view.setImageDrawable(current)
                if (current is AnimatedImageDrawable) {
                    current.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    current.start()
                }
            },
        )
    }
}

@RequiresApi(Build.VERSION_CODES.P)
private fun loadDrawable(path: String, maxPx: Int): Drawable? = try {
    ImageDecoder.decodeDrawable(ImageDecoder.createSource(File(path))) { decoder, info, _ ->
        val w = info.size.width
        val h = info.size.height
        val longest = maxOf(w, h)
        if (longest > maxPx) {
            val scale = maxPx.toFloat() / longest
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
        }
    }
} catch (e: Exception) {
    null
}

// 苹果样式的居中卡片外壳：灰色遮罩加圆角卡片，点遮罩等于关闭
@Composable
fun StickerCenterCard(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(250)),
            exit = fadeOut(tween(200)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(250)) + scaleIn(tween(250), initialScale = 1.1f),
                exit = fadeOut(tween(200)) + scaleOut(tween(200), targetScale = 0.96f),
            ) {
                Column(
                    Modifier
                        .width(300.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.secondaryBackground)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun StickerCardDivider() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(IslandTheme.colors.separator))
}

@Composable
fun StickerCardButton(text: String, color: Color, bold: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(if (pressed) colors.fill else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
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

// 小尺寸占位，避免调用方为了一个尺寸到处写 size
@Composable
fun StickerSquare(size: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) { content() }
}
