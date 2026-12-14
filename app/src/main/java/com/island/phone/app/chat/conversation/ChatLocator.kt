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

// 用手机自带定位拿现在的位置，返回地址文字；查不到地址就返回经纬度，定位不到返回 null
@Suppress("DEPRECATION", "MissingPermission")
suspend fun currentPlace(context: Context): String? {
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
    val spot = fresh ?: providers
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time } ?: return null
    val address = withContext(Dispatchers.IO) {
        runCatching {
            Geocoder(context, Locale.CHINA).getFromLocation(spot.latitude, spot.longitude, 1)
                ?.firstOrNull()?.getAddressLine(0)
        }.getOrNull()
    }
    return address?.takeIf { it.isNotBlank() }?.take(60)
        ?: "纬度 %.5f，经度 %.5f".format(spot.latitude, spot.longitude)
}
