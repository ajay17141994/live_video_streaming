package com.lancall.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import java.net.Inet4Address
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

data class HostAdvertisement(
    val name: String,
    val ip: String,
    val port: Int,
    val roomId: String,
)

/**
 * Registers the host with Android NSD and resolves hosts the client finds.
 * Resolves are serialized because NsdManager only allows one at a time.
 */
class NsdCoordinator(context: Context) {
  private val app = context.applicationContext
  private val nsd = app.getSystemService(Context.NSD_SERVICE) as NsdManager
  private val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager

  private var registration: NsdManager.RegistrationListener? = null
  private var discovery: NsdManager.DiscoveryListener? = null
  private var multicast: WifiManager.MulticastLock? = null
  private val resolveInFlight = AtomicBoolean(false)
  private val pending = ArrayDeque<NsdServiceInfo>()
  private var onFound: ((HostAdvertisement) -> Unit)? = null
  private var onLost: ((String) -> Unit)? = null

  fun register(roomId: String, port: Int) {
    unregister()
    val info =
        NsdServiceInfo().apply {
          serviceName = "LanCall-$roomId"
          serviceType = SERVICE_TYPE
          setPort(port)
          setAttribute("room", roomId)
        }
    val listener =
        object : NsdManager.RegistrationListener {
          override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
            Log.i(TAG, "NSD registered ${serviceInfo.serviceName}")
          }

          override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            Log.w(TAG, "NSD registration failed: $errorCode")
          }

          override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}

          override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
    registration = listener
    nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
  }

  fun unregister() {
    val listener = registration ?: return
    registration = null
    try {
      nsd.unregisterService(listener)
    } catch (error: IllegalArgumentException) {
      Log.w(TAG, "NSD unregister ignored", error)
    }
  }

  fun discover(onFound: (HostAdvertisement) -> Unit, onLost: (String) -> Unit) {
    stopDiscovery()
    this.onFound = onFound
    this.onLost = onLost
    acquireMulticast()
    val listener =
        object : NsdManager.DiscoveryListener {
          override fun onDiscoveryStarted(serviceType: String) {
            Log.i(TAG, "NSD discovery started")
          }

          override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            val type = serviceInfo.serviceType ?: return
            if (!type.contains("_lancall._tcp")) return
            enqueue(serviceInfo)
          }

          override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            onLost(serviceInfo.serviceName ?: return)
          }

          override fun onDiscoveryStopped(serviceType: String) {}

          override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            Log.w(TAG, "NSD start failed: $errorCode")
          }

          override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
    discovery = listener
    nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
  }

  fun stopDiscovery() {
    val listener = discovery
    discovery = null
    onFound = null
    onLost = null
    if (listener != null) {
      try {
        nsd.stopServiceDiscovery(listener)
      } catch (error: IllegalArgumentException) {
        Log.w(TAG, "NSD stop ignored", error)
      }
    }
    synchronized(pending) { pending.clear() }
    resolveInFlight.set(false)
    releaseMulticast()
  }

  fun shutdown() {
    stopDiscovery()
    unregister()
  }

  private fun enqueue(info: NsdServiceInfo) {
    synchronized(pending) { pending.add(info) }
    drain()
  }

  private fun drain() {
    if (!resolveInFlight.compareAndSet(false, true)) return
    val next =
        synchronized(pending) {
          if (pending.isEmpty()) null else pending.removeFirst()
        }
    if (next == null) {
      resolveInFlight.set(false)
      return
    }
    @Suppress("DEPRECATION")
    nsd.resolveService(
        next,
        object : NsdManager.ResolveListener {
          override fun onServiceResolved(resolved: NsdServiceInfo) {
            publish(resolved)
            resolveInFlight.set(false)
            drain()
          }

          override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            Log.w(TAG, "NSD resolve failed: $errorCode")
            resolveInFlight.set(false)
            drain()
          }
        },
    )
  }

  private fun publish(resolved: NsdServiceInfo) {
    val ip = hostAddress(resolved) ?: return
    val roomBytes = resolved.attributes?.get("room")
    val room =
        roomBytes?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
            ?: resolved.serviceName.removePrefix("LanCall-")
    onFound?.invoke(
        HostAdvertisement(
            name = resolved.serviceName,
            ip = ip,
            port = resolved.port,
            roomId = room,
        ),
    )
  }

  private fun hostAddress(info: NsdServiceInfo): String? {
    if (Build.VERSION.SDK_INT >= 34) {
      val addresses = info.hostAddresses
      val v4 = addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull()
      return v4?.hostAddress?.substringBefore('%')
    }
    @Suppress("DEPRECATION")
    return info.host?.hostAddress?.substringBefore('%')
  }

  private fun acquireMulticast() {
    if (multicast?.isHeld == true) return
    multicast =
        wifi.createMulticastLock("lancall-nsd").apply {
          setReferenceCounted(false)
          acquire()
        }
  }

  private fun releaseMulticast() {
    try {
      if (multicast?.isHeld == true) multicast?.release()
    } catch (error: RuntimeException) {
      Log.w(TAG, "multicast lock release failed", error)
    }
    multicast = null
  }

  companion object {
    private const val TAG = "LanCall"
    const val SERVICE_TYPE = "_lancall._tcp."
  }
}
