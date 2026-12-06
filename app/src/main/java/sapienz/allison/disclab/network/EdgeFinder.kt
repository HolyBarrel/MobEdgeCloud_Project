package sapienz.allison.disclab.network

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Finds the edge PC on the local network. */
fun interface EdgeFinder {
    /**
     * Returns the address of the first DiscLab server announced on the local network, or null when
     * none is found in time; throws [IOException] when the search can't run.
     */
    suspend fun find(): EdgeAddress?
}

/**
 * [EdgeFinder] on Android's network service discovery: browses over mDNS for services of the type
 * [SERVICE_TYPE] for at most [SEARCH_MS] ms and resolves the first one found to its IPv4 address
 * and port. Holds a multicast lock of [wifi], when there is one, while it searches.
 */
class NsdEdgeFinder(private val nsd: NsdManager, private val wifi: WifiManager?) : EdgeFinder {
    override suspend fun find(): EdgeAddress? {
        val lock = wifi?.createMulticastLock(LOCK_TAG)?.apply {
            setReferenceCounted(false)
            acquire()
        }
        try {
            return withTimeoutOrNull(SEARCH_MS) { resolve(discover()) }
        } finally {
            lock?.release()
        }
    }

    /** Returns the first service found; the discovery stops when this returns or is cancelled. */
    private suspend fun discover(): NsdServiceInfo {
        lateinit var listener: NsdManager.DiscoveryListener
        try {
            return suspendCancellableCoroutine { continuation ->
                listener = object : NsdManager.DiscoveryListener {
                    override fun onServiceFound(service: NsdServiceInfo) {
                        if (continuation.isActive) continuation.resume(service)
                    }

                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(IOException("the search failed to start (error $errorCode)"))
                        }
                    }

                    override fun onDiscoveryStarted(serviceType: String) = Unit

                    override fun onServiceLost(service: NsdServiceInfo) = Unit

                    override fun onDiscoveryStopped(serviceType: String) = Unit

                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                }
                try {
                    nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
                } catch (e: SecurityException) {
                    continuation.resumeWithException(IOException("the search isn't permitted: ${e.message}", e))
                }
            }
        } finally {
            // Fails when the discovery never started or has already stopped.
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    /** Returns the IPv4 address and port of [service]; null when it resolves without an IPv4 address. */
    private suspend fun resolve(service: NsdServiceInfo): EdgeAddress? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) resolveByCallback(service) else resolveOnce(service)

    /** Resolves [service] once with a resolve listener. */
    @Suppress("DEPRECATION")
    private suspend fun resolveOnce(service: NsdServiceInfo): EdgeAddress? = suspendCancellableCoroutine { continuation ->
        nsd.resolveService(
            service,
            object : NsdManager.ResolveListener {
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    if (continuation.isActive) continuation.resume(edgeAddress(listOfNotNull(resolved.host), resolved.port))
                }

                override fun onResolveFailed(failed: NsdServiceInfo, errorCode: Int) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(IOException("the PC's address wasn't resolved (error $errorCode)"))
                    }
                }
            },
        )
    }

    /** Resolves [service] with a service info callback, waiting for an update with an IPv4 address. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun resolveByCallback(service: NsdServiceInfo): EdgeAddress {
        lateinit var callback: NsdManager.ServiceInfoCallback
        try {
            return suspendCancellableCoroutine { continuation ->
                callback = object : NsdManager.ServiceInfoCallback {
                    override fun onServiceUpdated(updated: NsdServiceInfo) {
                        val address = edgeAddress(updated.hostAddresses, updated.port)
                        if (address != null && continuation.isActive) continuation.resume(address)
                    }

                    override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(IOException("the PC's address wasn't resolved (error $errorCode)"))
                        }
                    }

                    override fun onServiceLost() = Unit

                    override fun onServiceInfoCallbackUnregistered() = Unit
                }
                nsd.registerServiceInfoCallback(service, Executor { it.run() }, callback)
            }
        } finally {
            // Fails when the callback was never registered.
            runCatching { nsd.unregisterServiceInfoCallback(callback) }
        }
    }

    private companion object {
        /** DNS-SD type of the services that the edge PC announces. */
        const val SERVICE_TYPE = "_disclab._tcp"

        /** Longest time in ms that a search runs. */
        const val SEARCH_MS = 5_000L

        /** Tag of the multicast lock. */
        const val LOCK_TAG = "DiscLab search"

        /** Returns the first IPv4 address in [addresses] with [port]; null without one. */
        fun edgeAddress(addresses: List<InetAddress>, port: Int): EdgeAddress? =
            addresses.firstOrNull { it is Inet4Address }?.hostAddress?.let { EdgeAddress.parse("$it:$port") }
    }
}
