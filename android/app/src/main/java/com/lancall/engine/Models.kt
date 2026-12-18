package com.lancall.engine

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.WritableMap

enum class Role {
  NONE,
  HOST,
  CLIENT,
}

enum class Phase {
  IDLE,
  HOSTING,
  CLIENT_CONNECTING,
  JOINED,
  INCOMING,
  OUTGOING,
  IN_CALL,
  RECONNECTING,
}

data class SessionSnapshot(
    val type: String,
    val state: String,
    val role: String,
    val roomId: String = "",
    val ip: String = "",
    val port: Int = 0,
    val deviceName: String = "",
    val reason: String = "",
    val micEnabled: Boolean = true,
    val cameraEnabled: Boolean = true,
    val usingFrontCamera: Boolean = true,
)

fun SessionSnapshot.toWritableMap(): WritableMap =
    Arguments.createMap().apply {
      putString("type", type)
      putString("state", state)
      putString("role", role)
      putString("roomId", roomId)
      putString("ip", ip)
      putDouble("port", port.toDouble())
      putString("deviceName", deviceName)
      putString("reason", reason)
      putBoolean("micEnabled", micEnabled)
      putBoolean("cameraEnabled", cameraEnabled)
      putBoolean("usingFrontCamera", usingFrontCamera)
    }

class CallException(val code: String, message: String) : Exception(message)

interface EngineListener {
  fun onSession(snapshot: SessionSnapshot)
}
