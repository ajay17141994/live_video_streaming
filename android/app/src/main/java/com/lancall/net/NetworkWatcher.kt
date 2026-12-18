package com.lancall.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log

/** Reports Wi-Fi availability. Socket close remains the source of truth for a dropped peer. */
class NetworkWatcher(
    context: Context,
    private val onChanged: (available: Boolean) -> Unit,
) {
  private val connectivity =
      context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
          as ConnectivityManager
  private var registered = false

  private val callback =
      object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
          onChanged(true)
        }

        override fun onLost(network: Network) {
          onChanged(false)
        }
      }

  fun start() {
    if (registered) return
    val request =
        NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
    try {
      connectivity.registerNetworkCallback(request, callback)
      registered = true
    } catch (error: RuntimeException) {
      Log.w(TAG, "network callback failed", error)
    }
  }

  fun stop() {
    if (!registered) return
    try {
      connectivity.unregisterNetworkCallback(callback)
    } catch (error: RuntimeException) {
      Log.w(TAG, "network callback unregister failed", error)
    }
    registered = false
  }

  companion object {
    private const val TAG = "LanCall"
  }
}
