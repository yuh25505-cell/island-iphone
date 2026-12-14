package com.island.phone.app.chat.conversation

import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

// 现在所在的位置：经纬度、地点名、地址
class Spot(val lat: Double, val lng: Double, val name: String, val address: String)

// 用手机自带定位拿现在的位置，定位不到返回 null
@Suppress("DEPRECATION", "MissingPermission")
private suspend fun fix(context: Context): Location? {
    val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = manager.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
    val fresh = withTimeoutOrNull(10_000) {
        suspendCancellableCoroutine<Location?> { cont ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    manager.removeUpdates(this)
                    if (cont.isActive) cont.resume(location)
                }

                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            val started = providers.count {
                runCatching { manager.requestSingleUpdate(it, listener, Looper.getMainLooper()) }.isSuccess
            }
            if (started == 0) cont.resume(null)
            cont.invokeOnCancellation { manager.removeUpdates(listener) }
        }
    }
    return fresh ?: providers
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

// 用手机自带定位拿现在的位置，返回地址文字；查不到地址就返回经纬度，定位不到返回 null
@Suppress("DEPRECATION")
suspend fun currentPlace(context: Context): String? {
    val spot = fix(context) ?: return null
    val address = withContext(Dispatchers.IO) {
        runCatching {
            Geocoder(context, Locale.CHINA).getFromLocation(spot.latitude, spot.longitude, 1)
                ?.firstOrNull()?.getAddressLine(0)
        }.getOrNull()
    }
    return address?.takeIf { it.isNotBlank() }?.take(60)
        ?: "纬度 %.5f，经度 %.5f".format(spot.latitude, spot.longitude)
}

// 现在的位置，带经纬度（位置卡片要画真实地图）。地点名和地址先问手机自带的地址查询，
// 手机查不到（国产手机常见）再问 OpenStreetMap，都不行就用「我的位置」加经纬度
suspend fun currentSpot(context: Context): Spot? {
    val spot = fix(context) ?: return null
    val named = withContext(Dispatchers.IO) { reverse(context, spot.latitude, spot.longitude) }
    return Spot(spot.latitude, spot.longitude, named.first, named.second)
}

@Suppress("DEPRECATION")
private fun reverse(context: Context, lat: Double, lng: Double): Pair<String, String> {
    val found = runCatching { Geocoder(context, Locale.CHINA).getFromLocation(lat, lng, 1)?.firstOrNull() }.getOrNull()
    if (found != null) {
        val line = found.getAddressLine(0).orEmpty()
        val name = listOf(found.featureName.orEmpty(), found.thoroughfare.orEmpty(), found.subLocality.orEmpty())
            .firstOrNull { text -> text.isNotBlank() && !text.all { it.isDigit() || it == '-' } }
            ?: "我的位置"
        return name.take(30) to line.take(60)
    }
    val online = runCatching { nominatim(lat, lng) }.getOrNull()
    if (online != null) return online
    return "我的位置" to "纬度 %.5f，经度 %.5f".format(lat, lng)
}

private fun nominatim(lat: Double, lng: Double): Pair<String, String>? {
    val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&addressdetails=1" +
        "&accept-language=zh-CN&lat=$lat&lon=$lng"
    val json = CardNet.json(url, agent = "IslandPhone/1.0 (island-iphone)") ?: return null
    val addr = json.optJSONObject("address")
    val parts = listOf("state", "city", "county", "city_district", "district", "suburb", "road")
        .mapNotNull { addr?.optString(it)?.takeIf { text -> text.isNotBlank() } }
        .distinct()
    val address = parts.joinToString("")
    val name = json.optString("name").ifBlank { addr?.optString("road").orEmpty() }
    if (name.isBlank() && address.isBlank()) return null
    return name.ifBlank { "我的位置" }.take(30) to address.take(60)
}
