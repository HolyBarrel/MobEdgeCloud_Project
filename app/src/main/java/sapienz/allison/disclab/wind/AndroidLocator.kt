package sapienz.allison.disclab.wind

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Returns true when the app may read the phone's approximate location. */
fun Context.mayLocate(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * [Locator] on Android's location service in [context], with the approximate location permission
 * only: the newest location at most [MAX_AGE_MS] old, or else a new one from the first provider that
 * finds it. Cancelling the calling coroutine cancels the request.
 */
class AndroidLocator(private val context: Context) : Locator {
    // The permission is checked before the location service is asked.
    @SuppressLint("MissingPermission")
    override suspend fun approximate(): Fix {
        if (!context.mayLocate()) return Fix.None(NoWind.REFUSED)
        val manager = context.getSystemService(LocationManager::class.java) ?: return Fix.None(NoWind.NO_FIX)
        if (!LocationManagerCompat.isLocationEnabled(manager)) return Fix.None(NoWind.LOCATION_OFF)
        val providers = providers().filter { it in manager.allProviders && manager.isProviderEnabled(it) }
        return try {
            val recent = providers.mapNotNull(manager::getLastKnownLocation).minByOrNull(::ageMs)?.takeIf { ageMs(it) <= MAX_AGE_MS }
            val location = recent ?: providers.firstNotNullOfOrNull { request(manager, it) }
            location?.let { Fix.At(Coordinates(it.latitude, it.longitude)) } ?: Fix.None(NoWind.NO_FIX)
        } catch (_: SecurityException) {
            // The permission was withdrawn after the check.
            Fix.None(NoWind.REFUSED)
        }
    }

    /** Returns the providers that the approximate permission allows, the preferred first. */
    private fun providers(): List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
    } else {
        listOf(LocationManager.NETWORK_PROVIDER)
    }

    /** Asks [provider] for the phone's current location; null when it finds none. */
    @SuppressLint("MissingPermission")
    private suspend fun request(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) {
                if (continuation.isActive) continuation.resume(it)
            }
        }

    /** Returns the time in ms since [location] was found, on the phone's monotonic clock. */
    private fun ageMs(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    private companion object {
        /** Largest age in ms of a location that is used without asking for a new one. */
        const val MAX_AGE_MS = 15 * 60_000L
    }
}
