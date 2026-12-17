package co.gps.app.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import co.gps.core.geo.LatLon
import co.gps.core.nav.Fix
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Posición del GNSS del teléfono (GPS, GLONASS, Galileo, BeiDou) a 1 Hz, sin Google Play Services.
 * No usa Internet: funciona en modo avión.
 */
class GnssLocation(context: Context) {
    private val lm = context.getSystemService(LocationManager::class.java)

    fun isEnabled() = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)

    @SuppressLint("MissingPermission")
    fun lastKnown(): Fix? = runCatching {
        (lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER))
            ?.toFix()
    }.getOrNull()

    /** Lecturas cada segundo. El permiso ACCESS_FINE_LOCATION debe estar concedido. */
    @SuppressLint("MissingPermission")
    fun fixes(intervalMs: Long = 1000): Flow<Fix> = callbackFlow {
        val listener = LocationListener { loc -> trySend(loc.toFix()) }
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, intervalMs, 0f, listener, Looper.getMainLooper())
        awaitClose { lm.removeUpdates(listener) }
    }
}

fun Location.toFix() = Fix(
    position = LatLon(latitude, longitude),
    accuracyM = if (hasAccuracy()) accuracy.toDouble() else 30.0,
    speedMps = if (hasSpeed()) speed.toDouble() else null,
    bearingDeg = if (hasBearing() && hasSpeed() && speed > 1.5f) bearing.toDouble() else null,
    timeMs = time,
)
