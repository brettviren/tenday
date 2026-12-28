package io.github.brettviren.tenday

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/** Finds the phone, roughly: the forecast doesn't need better than a couple of kilometres. */
object Locator {
    private const val RECENT = 30 * 60_000L

    fun allowed(context: Context) = context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED
    fun allowedInBackground(context: Context) =
        allowed(context) && context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PERMISSION_GRANTED

    /**
     * Where the phone is, or was last found. Blocks for up to 20 seconds.
     *
     * Without background permission Android gives no location unless the app is open, so
     * then this is the place where the app, or a widget's settings, was last used.
     */
    fun find(context: Context): Place? {
        val shared = Shared(context)
        val location = (if (allowed(context)) locate(context) else null) ?: return shared.lastLocation
        val lat = (location.latitude * 100).roundToInt() / 100.0
        val lon = (location.longitude * 100).roundToInt() / 100.0
        shared.lastLocation?.let { if (it.lat == lat && it.lon == lon && it.name != UNNAMED) return it }
        return Place(name(context, lat, lon) ?: UNNAMED, lat, lon).also { shared.lastLocation = it }
    }

    @SuppressLint("MissingPermission") // checked by the caller, and permission can go away at any time anyway
    private fun locate(context: Context): Location? = try {
        val manager = context.getSystemService(LocationManager::class.java)
        val providers = manager.getProviders(true)
        val last = providers.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        if (last != null && abs(System.currentTimeMillis() - last.time) < RECENT) last
        else listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { it in providers }?.let { request(context, manager, it) } ?: last
    } catch (e: SecurityException) {
        null
    }

    @SuppressLint("MissingPermission")
    private fun request(context: Context, manager: LocationManager, provider: String): Location? {
        var found: Location? = null
        val done = CountDownLatch(1)
        val cancel = CancellationSignal()
        manager.getCurrentLocation(provider, cancel, { it.run() }) { found = it; done.countDown() }
        if (!done.await(20, TimeUnit.SECONDS)) cancel.cancel()
        return found
    }

    @Suppress("DEPRECATION") // the replacement needs Android 13
    private fun name(context: Context, lat: Double, lon: Double): String? = try {
        if (Geocoder.isPresent()) Geocoder(context).getFromLocation(lat, lon, 1)?.firstOrNull()
            ?.let { it.locality ?: it.subAdminArea ?: it.adminArea } else null
    } catch (e: IOException) {
        null
    }

    const val UNNAMED = "Current location"
}
