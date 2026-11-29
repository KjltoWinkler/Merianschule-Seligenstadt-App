package de.kjltowinkler.msapp.util

data class GeoPoint(
    val lat: Double,
    val lon: Double
)

expect object PlatformLocationProvider {
    fun hasLocationPermission(): Boolean
    fun requestLocationPermission(onResult: (Boolean) -> Unit)
    suspend fun getCurrentLocation(): GeoPoint?
}
