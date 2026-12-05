package dev.rustmusic.android.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.net.Inet6Address

data class DiscoveredServer(val name: String, val url: String)

/** Serveurs RustMusic annoncés sur le réseau local (mDNS `_rustmusic._tcp`). */
fun discoverServers(context: Context): Flow<List<DiscoveredServer>> = callbackFlow {
    val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    val lock = wifi.createMulticastLock("rustmusic-discovery").apply { setReferenceCounted(false); acquire() }
    val found = linkedMapOf<String, DiscoveredServer>()

    fun publish() { trySend(found.values.toList()) }

    fun onResolved(info: NsdServiceInfo) {
        val host = if (Build.VERSION.SDK_INT >= 34) {
            info.hostAddresses.firstOrNull { it !is Inet6Address } ?: info.hostAddresses.firstOrNull()
        } else {
            @Suppress("DEPRECATION") info.host
        } ?: return
        val address = if (host is Inet6Address) "[${host.hostAddress?.substringBefore('%')}]" else host.hostAddress
        val txtName = info.attributes["name"]?.let { String(it) }
        val name = txtName ?: info.serviceName
        found[info.serviceName] = DiscoveredServer(name, "http://$address:${info.port}")
        publish()
    }

    fun resolve(info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= 34) {
            nsd.registerServiceInfoCallback(info, context.mainExecutor, object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    onResolved(serviceInfo)
                    runCatching { nsd.unregisterServiceInfoCallback(this) }
                }
                override fun onServiceLost() {}
                override fun onServiceInfoCallbackUnregistered() {}
            })
        } else {
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) = onResolved(serviceInfo)
            })
        }
    }

    val listener = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { publish() }
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onDiscoveryStarted(serviceType: String) { publish() }
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onServiceFound(serviceInfo: NsdServiceInfo) = resolve(serviceInfo)
        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            found.remove(serviceInfo.serviceName); publish()
        }
    }

    runCatching { nsd.discoverServices("_rustmusic._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }

    awaitClose {
        runCatching { nsd.stopServiceDiscovery(listener) }
        runCatching { lock.release() }
    }
}
