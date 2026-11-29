package de.kjltowinkler.msapp.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

actual object PlatformLocationProvider {

    var permissionRequester: (((Boolean) -> Unit) -> Unit)? = null

    actual fun hasLocationPermission(): Boolean {
        val context = AppContextProvider.context ?: return false
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    actual fun requestLocationPermission(onResult: (Boolean) -> Unit) {
        if (hasLocationPermission()) {
            onResult(true)
            return
        }
        val requester = permissionRequester
        if (requester != null) {
            requester(onResult)
        } else {
            onResult(false)
        }
    }

    @SuppressLint("MissingPermission")
    actual suspend fun getCurrentLocation(): GeoPoint? {
        if (!hasLocationPermission()) return null
        val context = AppContextProvider.context ?: return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null

        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )

        var bestLast: Location? = null
        for (provider in providers) {
            runCatching {
                if (lm.isProviderEnabled(provider)) {
                    val loc = lm.getLastKnownLocation(provider)
                    if (loc != null && (bestLast == null || loc.time > bestLast!!.time)) {
                        bestLast = loc
                    }
                }
            }
        }

        // Wenn ein frischer Last-Known-Standort (< 5 Min.) vorliegt, direkt nutzen
        val fiveMinAgo = System.currentTimeMillis() - 5 * 60 * 1000L
        if (bestLast != null && bestLast!!.time >= fiveMinAgo) {
            return GeoPoint(bestLast!!.latitude, bestLast!!.longitude)
        }

        val activeProvider = providers.firstOrNull { provider ->
            runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
        }

        val fresh = if (activeProvider != null) {
            withTimeoutOrNull(4000L) {
                suspendCancellableCoroutine<GeoPoint?> { cont ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        runCatching {
                            lm.getCurrentLocation(
                                activeProvider,
                                null,
                                context.mainExecutor
                            ) { loc ->
                                if (cont.isActive) {
                                    cont.resume(loc?.let { GeoPoint(it.latitude, it.longitude) })
                                }
                            }
                        }.onFailure {
                            if (cont.isActive) cont.resume(null)
                        }
                    } else {
                        val listener = object : LocationListener {
                            override fun onLocationChanged(location: Location) {
                                lm.removeUpdates(this)
                                if (cont.isActive) {
                                    cont.resume(GeoPoint(location.latitude, location.longitude))
                                }
                            }
                            @Deprecated("Deprecated in Java")
                            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                            override fun onProviderEnabled(provider: String) {}
                            override fun onProviderDisabled(provider: String) {}
                        }
                        runCatching {
                            @Suppress("DEPRECATION")
                            lm.requestSingleUpdate(activeProvider, listener, Looper.getMainLooper())
                            cont.invokeOnCancellation { lm.removeUpdates(listener) }
                        }.onFailure {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                }
            }
        } else null

        return fresh ?: bestLast?.let { GeoPoint(it.latitude, it.longitude) }
    }
}
