package com.island.phone.app.chat.conversation

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

// 对话页图片的解码和小缓存：按气泡大小缩小读，不把大图全读进内存；最多留 40 张，滚回来不用重新读
object ChatImageCache {
    private val cache = LruCache<String, ImageBitmap>(40)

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
