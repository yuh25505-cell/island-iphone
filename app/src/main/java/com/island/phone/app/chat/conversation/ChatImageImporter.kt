package com.island.phone.app.chat.conversation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.island.phone.data.files.mediaDir
import java.io.ByteArrayInputStream
import java.io.File

// 把用户选的图片存进软件自己的图片文件夹（在备份范围内，导出导入备份会一起带上）。
// 按照片自带的方向转正，边太长的缩到 2048 像素，转成普通的 jpg（透明底的 png 保留为 png）
object ChatImageImporter {
    class Imported(val path: String, val sizeText: String)

    private const val MAX_EDGE = 2048

    fun import(context: Context, uri: Uri, index: Int): Imported? {
        return try {
            val resolver = context.contentResolver
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE * 2) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            var bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null

            val longest = maxOf(bitmap.width, bitmap.height)
            if (longest > MAX_EDGE) {
                val scale = MAX_EDGE.toFloat() / longest
                bitmap = Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            }
            val degrees = readRotation(bytes)
            if (degrees != 0) {
                val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
                bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            }

            val png = resolver.getType(uri) == "image/png"
            val dir = File(context.mediaDir(), "chat").apply { mkdirs() }
            val file = File(dir, "${System.currentTimeMillis()}_$index.${if (png) "png" else "jpg"}")
            file.outputStream().use { out ->
                if (png) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } else {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
            }
            Imported(file.absolutePath, "${bitmap.width}x${bitmap.height}")
        } catch (e: Exception) {
            null
        }
    }

    private fun readRotation(bytes: ByteArray): Int {
        return try {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } catch (e: Exception) {
            0
        }
    }
}
