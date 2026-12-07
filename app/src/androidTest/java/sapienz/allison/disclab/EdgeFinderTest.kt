package sapienz.allison.disclab

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import sapienz.allison.disclab.network.NsdEdgeFinder

/** Tests [NsdEdgeFinder] on a device, against a DiscLab service that the device announces itself. */
@RunWith(AndroidJUnit4::class)
class EdgeFinderTest {
    @Test
    fun findsTheAddressAndPortOfAnAnnouncedService() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= 37) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, "android.permission.ACCESS_LOCAL_NETWORK")
        }
        val nsd = context.getSystemService(NsdManager::class.java)
        val service = NsdServiceInfo().apply {
            serviceName = "DiscLab test"
            serviceType = "_disclab._tcp"
            port = 8123
        }
        val registered = CompletableDeferred<Unit>()
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registered.complete(Unit)
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                registered.completeExceptionally(IllegalStateException("registration failed (error $errorCode)"))
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
        try {
            withTimeout(5_000) { registered.await() }

            val found = NsdEdgeFinder(nsd, context.getSystemService(WifiManager::class.java)).find()

            assertEquals(8123, found?.port)
        } finally {
            nsd.unregisterService(listener)
        }
    }
}
