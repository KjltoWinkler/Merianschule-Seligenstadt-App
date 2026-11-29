package de.kjltowinkler.msapp.util

actual object PlatformLocationProvider {
    actual fun hasLocationPermission(): Boolean = false
    actual fun requestLocationPermission(onResult: (Boolean) -> Unit) = onResult(false)
    actual suspend fun getCurrentLocation(): GeoPoint? = null
}
