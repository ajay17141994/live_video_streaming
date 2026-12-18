package com.lancall.net

import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI

object NetAddresses {
  private val skipped =
      listOf("rmnet", "ccmni", "pdp", "dummy", "tun", "lo", "usb", "rndis")

  /** Prefer a Wi-Fi or hotspot address over any other IPv4 on the device. */
  fun preferredIpv4(): String {
    val wifi = mutableListOf<String>()
    val other = mutableListOf<String>()
    val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "0.0.0.0"
    for (intf in interfaces) {
      if (!intf.isUp || intf.isLoopback) continue
      val name = intf.name.lowercase()
      if (skipped.any { name.startsWith(it) }) continue
      for (addr in intf.inetAddresses) {
        if (addr !is Inet4Address || addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
        val host = addr.hostAddress ?: continue
        val wireless =
            name.startsWith("wlan") ||
                name.startsWith("ap") ||
                name.startsWith("swlan") ||
                name.startsWith("softap") ||
                name.contains("wifi")
        if (wireless) wifi.add(host) else other.add(host)
      }
    }
    return wifi.firstOrNull() ?: other.firstOrNull() ?: "0.0.0.0"
  }

  fun websocketUri(ip: String, port: Int): URI {
    val host = if (ip.contains(':') && !ip.startsWith('[')) "[$ip]" else ip
    return URI("ws://$host:$port")
  }

  fun normalizeRoom(raw: String): String = raw.trim().uppercase()

  fun isRoomCode(raw: String): Boolean {
    val room = normalizeRoom(raw)
    return room.length == 6 && room.all { it.isLetterOrDigit() }
  }
}
