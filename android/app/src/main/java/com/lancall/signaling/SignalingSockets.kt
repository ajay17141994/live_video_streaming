package com.lancall.signaling

import android.util.Log
import java.net.InetSocketAddress
import java.net.URI
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.handshake.ServerHandshake
import org.java_websocket.server.WebSocketServer

/**
 * WebSocket server that runs inside the host app. There is no cloud relay:
 * the client dials this process directly on the LAN.
 */
class SignalingServer(
    port: Int,
    private val events: Listener,
) : WebSocketServer(InetSocketAddress("0.0.0.0", port)) {
  interface Listener {
    fun onClientOpen(socket: WebSocket)

    fun onClientMessage(socket: WebSocket, text: String)

    fun onClientClosed(socket: WebSocket, reason: String)

    fun onServerError(message: String)
  }

  init {
    isReuseAddr = true
    connectionLostTimeout = 6
  }

  override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
    events.onClientOpen(conn)
  }

  override fun onMessage(conn: WebSocket, message: String) {
    events.onClientMessage(conn, message)
  }

  override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
    events.onClientClosed(conn, reason.ifBlank { "closed" })
  }

  override fun onError(conn: WebSocket?, ex: Exception) {
    Log.w(TAG, "signaling server error", ex)
    events.onServerError(ex.message ?: "Signaling server error")
  }

  override fun onStart() {
    Log.i(TAG, "signaling server listening on $port")
  }

  fun sendTo(socket: WebSocket?, text: String): Boolean {
    if (socket == null || !socket.isOpen) return false
    socket.send(text)
    return true
  }

  companion object {
    private const val TAG = "LanCall"
  }
}

class SignalingClient(
    uri: URI,
    private val events: Listener,
) : org.java_websocket.client.WebSocketClient(uri) {
  interface Listener {
    fun onOpen(client: SignalingClient)

    fun onMessage(client: SignalingClient, text: String)

    fun onClosed(client: SignalingClient, reason: String)

    fun onFailure(client: SignalingClient, message: String)
  }

  init {
    connectionLostTimeout = 6
    isTcpNoDelay = true
  }

  override fun onOpen(handshakedata: ServerHandshake) {
    events.onOpen(this)
  }

  override fun onMessage(message: String) {
    events.onMessage(this, message)
  }

  override fun onClose(code: Int, reason: String, remote: Boolean) {
    events.onClosed(this, reason.ifBlank { "closed" })
  }

  override fun onError(ex: Exception) {
    Log.w(TAG, "signaling client error", ex)
    events.onFailure(this, ex.message ?: "Could not reach the host")
  }

  companion object {
    private const val TAG = "LanCall"
  }
}
