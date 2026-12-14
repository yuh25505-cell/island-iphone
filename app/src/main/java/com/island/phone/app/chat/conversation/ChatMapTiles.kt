package com.island.phone.app.chat.conversation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

// 手机定位（GPS 坐标）换成国内地图用的坐标，不然地图上的点会偏几百米。国外不用换
object Gcj {
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    fun outOfChina(lat: Double, lng: Double): Boolean =
        lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271

    fun transform(lat: Double, lng: Double): Pair<Double, Double> {
        if (outOfChina(lat, lng)) return lat to lng
        var dLat = tLat(lng - 105.0, lat - 35.0)
        var dLng = tLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = dLat * 180.0 / (A * (1 - EE) / (magic * sqrtMagic) * PI)
        dLng = dLng * 180.0 / (A / sqrtMagic * cos(radLat) * PI)
        return (lat + dLat) to (lng + dLng)
    }

    private fun tLat(x: Double, y: Double): Double {
        var r = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        r += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        r += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        r += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return r
    }

    private fun tLng(x: Double, y: Double): Double {
        var r = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        r += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        r += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        r += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return r
    }
}

// 位置卡片上的真实地图缩略图：拼几块地图小方块，以定位点为正中间。
// 国内用高德的公开地图方块（不用开梯子），国外用 OpenStreetMap。拼好的图存在手机缓存里，下次不用再下载
object MapThumb {
    private const val ZOOM = 16
    private const val OUT_W = 720
    private const val OUT_H = 300

    fun key(lat: Double, lng: Double): String = "map:" + String.format(Locale.US, "%.4f,%.4f", lat, lng)

    suspend fun load(context: Context, lat: Double, lng: Double): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(CardImages.dir(context, "card_maps"), sha1Hex(key(lat, lng)) + ".jpg")
        if (file.exists() && file.length() > 0L) {
            val saved = BitmapFactory.decodeFile(file.path)
            if (saved != null) return@withContext saved
            file.delete()
        }
        val bitmap = render(lat, lng) ?: return@withContext null
        runCatching { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
        bitmap
    }

    private suspend fun render(lat: Double, lng: Double): Bitmap? {
        val china = !Gcj.outOfChina(lat, lng)
        val (glat, glng) = Gcj.transform(lat, lng)
        val n = (1 shl ZOOM).toDouble()
        val fx = (glng + 180.0) / 360.0 * n
        val rad = Math.toRadians(glat)
        val fy = (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n
        val cx = floor(fx).toInt()
        val cy = floor(fy).toInt()
        val center = tile(cx, cy, china) ?: return null
        val ts = center.width
        val left = fx * ts - OUT_W / 2.0
        val top = fy * ts - OUT_H / 2.0
        val x0 = floor(left / ts).toInt()
        val x1 = floor((left + OUT_W - 1) / ts).toInt()
        val y0 = floor(top / ts).toInt()
        val y1 = floor((top + OUT_H - 1) / ts).toInt()
        val wanted = ArrayList<Pair<Int, Int>>()
        for (ty in y0..y1) for (tx in x0..x1) if (!(tx == cx && ty == cy)) wanted.add(tx to ty)
        val others = coroutineScope {
            wanted.map { (tx, ty) -> async(Dispatchers.IO) { Triple(tx, ty, tile(tx, ty, china)) } }.awaitAll()
        }
        val out = Bitmap.createBitmap(OUT_W, OUT_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFFECEEF0.toInt())
        canvas.drawBitmap(center, (cx * ts - left).toFloat(), (cy * ts - top).toFloat(), null)
        others.forEach { (tx, ty, bitmap) ->
            if (bitmap != null) canvas.drawBitmap(bitmap, (tx * ts - left).toFloat(), (ty * ts - top).toFloat(), null)
        }
        return out
    }

    private fun tile(x: Int, y: Int, china: Boolean): Bitmap? {
        val url = if (china) {
            val server = 1 + ((x + y) % 4 + 4) % 4
            "https://webrd0$server.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=2&style=8&x=$x&y=$y&z=$ZOOM"
        } else {
            "https://tile.openstreetmap.org/$ZOOM/$x/$y.png"
        }
        val got = runCatching { CardNet.bytes(url, 1_000_000) }.getOrNull() ?: return null
        return BitmapFactory.decodeByteArray(got.second, 0, got.second.size)
    }
}
