package com.lancall.engine

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.lancall.audio.AudioFocusGuard
import com.lancall.discovery.NsdCoordinator
import com.lancall.media.WebRtcSession
import com.lancall.net.NetAddresses
import com.lancall.net.NetworkWatcher
import com.lancall.protocol.EventNames
import com.lancall.protocol.Wire
import com.lancall.service.LanCallService
import com.lancall.signaling.SignalingClient
import com.lancall.signaling.SignalingServer
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.java_websocket.WebSocket
import org.json.JSONObject
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.SurfaceViewRenderer

/**
 * Owns host/client mode, the local signaling socket, discovery, and the
 * WebRTC session. Public methods block the caller until the engine thread
 * finishes so React Native promises resolve with the real result.
 *
 * The engine thread never waits on the JS queue, so the latch cannot deadlock.
 */
class CallEngine private constructor(private val app: Application) {
  private val executor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "lancall-engine").apply { isDaemon = true }
  }
  private val main = Handler(Looper.getMainLooper())
  private val nsd = NsdCoordinator(app)
  private val media =
      WebRtcSession(
          app,
          executor,
          object : WebRtcSession.Events {
            override fun onLocalIce(candidate: IceCandidate) {
              send(
                  Wire.encode(Wire.ICE) {
                    put("sdpMid", candidate.sdpMid ?: "")
                    put("sdpMLineIndex", candidate.sdpMLineIndex)
                    put("candidate", candidate.sdp)
                  },
              )
            }

            override fun onLocalDescription(type: String, sdp: String) {
              val messageType = if (type == "offer") Wire.OFFER else Wire.ANSWER
              send(Wire.encode(messageType) { put("sdp", sdp) })
            }

            override fun onRemoteVideoReady() {
              emit(EventNames.REMOTE_VIDEO, reason = "Remote video is live")
            }

            override fun onLocalVideoReady() {
              emit(EventNames.LOCAL_VIDEO, reason = "Camera is live")
            }

            override fun onConnection(state: String) {
              emit(EventNames.CONNECTION, reason = "Peer connection $state")
              if (state == "failed") onMediaPathFailed()
            }

            override fun onIce(state: String) {
              emit(EventNames.CONNECTION, reason = "ICE $state")
              if (state == "failed") onMediaPathFailed()
            }

            override fun onError(message: String) {
              emit(EventNames.ERROR, reason = message)
            }

            override fun onMediaChanged() {
              emit(EventNames.MEDIA)
            }
          },
      )
  private val audio =
      AudioFocusGuard(
          app,
          onInterrupted = { executor.execute { media.setRemoteAudioEnabled(false) } },
          onResumed = { executor.execute { media.setRemoteAudioEnabled(true) } },
      )
  private val network =
      NetworkWatcher(app) { available ->
        executor.execute {
          if (!available && (phase == Phase.IN_CALL || phase == Phase.JOINED)) {
            emit(EventNames.CONNECTION, reason = "Wi-Fi dropped")
          } else if (available && phase == Phase.RECONNECTING && role == Role.CLIENT) {
            cancelRetry()
            connectInternal()
          }
        }
      }

  private var listener: EngineListener? = null
  private var role = Role.NONE
  private var phase = Phase.IDLE
  private var roomId = ""
  private var ip = ""
  private var port = 0
  private var peerName = ""
  private var server: SignalingServer? = null
  private var serverSocket: WebSocket? = null
  private var client: SignalingClient? = null
  private var acceptPeerEvents = false
  private var shouldReconnect = false
  private var reconnectAttempt = 0
  private var retry: Runnable? = null
  private var grace: Runnable? = null
  private var iceRestarts = 0
  private var inBackground = false
  private var lifecycleHooked = false

  fun setListener(next: EngineListener?) {
    listener = next
  }

  fun snapshot(): SessionSnapshot = runSync { quiet(EventNames.SNAPSHOT) }

  fun sharedEgl(): EglBase.Context = media.sharedContext

  fun startLocalServer(): SessionSnapshot =
      runSync {
        if (role == Role.CLIENT) disconnectInternal(notify = false)
        nsd.stopDiscovery()
        if (server != null) return@runSync current(EventNames.SERVER_STARTED)
        val generated = newRoomId()
        val bound = bindServer(generated)
        roomId = generated
        port = bound
        ip = NetAddresses.preferredIpv4()
        role = Role.HOST
        phase = Phase.HOSTING
        acceptPeerEvents = true
        shouldReconnect = false
        nsd.register(roomId, port)
        network.start()
        hookLifecycle()
        refreshService()
        Log.i(TAG, "hosting $roomId at $ip:$port")
        current(EventNames.SERVER_STARTED, reason = "Room is open on this Wi-Fi")
      }

  fun stopLocalServer(): SessionSnapshot =
      runSync {
        stopServerInternal()
        current(EventNames.SERVER_STOPPED, reason = "Room closed")
      }

  fun connectToHost(host: String, hostPort: Int, room: String): SessionSnapshot =
      runSync {
        val normalized = NetAddresses.normalizeRoom(room)
        if (!NetAddresses.isRoomCode(normalized)) {
          throw CallException("ROOM", "Enter the 6 character room code shown on the host")
        }
        if (host.isBlank() || hostPort !in 1..65535) {
          throw CallException("ADDRESS", "Enter the host IP address and port")
        }
        if (server != null) stopServerInternal()
        nsd.stopDiscovery()
        ip = host.trim()
        port = hostPort
        roomId = normalized
        role = Role.CLIENT
        shouldReconnect = true
        reconnectAttempt = 0
        network.start()
        hookLifecycle()
        phase = Phase.CLIENT_CONNECTING
        emit(EventNames.CONNECTION, reason = "Connecting to $ip")
        connectInternal()
        current(EventNames.CONNECTION, reason = "Connecting to $ip")
      }

  fun disconnect(): SessionSnapshot =
      runSync {
        disconnectInternal(notify = true)
        current(EventNames.PEER_LEFT, reason = "Disconnected")
      }

  fun startDiscovery(): SessionSnapshot =
      runSync {
        if (!hasDiscoveryPermission()) {
          emit(
              EventNames.PERMISSION,
              reason = "Nearby-device permission is required to scan for hosts",
          )
          throw CallException(
              "PERMISSION",
              "Allow nearby devices so LanCall can find the host on this Wi-Fi",
          )
        }
        nsd.discover(
            onFound = { found ->
              executor.execute {
                emit(
                    EventNames.HOST_FOUND,
                    roomId = found.roomId,
                    ip = found.ip,
                    port = found.port,
                    deviceName = found.name,
                    reason = "Host found",
                )
              }
            },
            onLost = { name ->
              executor.execute {
                emit(EventNames.HOST_LOST, deviceName = name, reason = "Host left")
              }
            },
        )
        current(EventNames.CONNECTION, reason = "Searching this Wi-Fi")
      }

  fun stopDiscovery(): SessionSnapshot =
      runSync {
        nsd.stopDiscovery()
        current(EventNames.CONNECTION, reason = "Search stopped")
      }

  fun startVideoCall(): SessionSnapshot =
      runSync {
        ensureCallPermissions()
        if (role != Role.CLIENT || phase != Phase.JOINED || client?.isOpen != true) {
          throw CallException("STATE", "Join the host before starting a call")
        }
        send(Wire.encode(Wire.CALL_INVITE) { put("deviceName", deviceLabel()) })
        phase = Phase.OUTGOING
        current(EventNames.OUTGOING, reason = "Waiting for the host to answer")
      }

  fun acceptCall(): SessionSnapshot =
      runSync {
        if (role != Role.HOST || phase != Phase.INCOMING) {
          throw CallException("STATE", "There is no incoming call to accept")
        }
        try {
          ensureCallPermissions()
          media.startLocalMedia()
          media.createPeer()
          audio.acquire()
        } catch (error: CallException) {
          send(Wire.encode(Wire.CALL_REJECT) { put("reason", "Camera permission is required") })
          phase = if (serverSocket?.isOpen == true) Phase.JOINED else Phase.HOSTING
          throw error
        } catch (error: Exception) {
          send(Wire.encode(Wire.CALL_REJECT) { put("reason", "Camera could not start") })
          phase = if (serverSocket?.isOpen == true) Phase.JOINED else Phase.HOSTING
          throw CallException("CAMERA", error.message ?: "Camera could not start")
        }
        send(Wire.encode(Wire.CALL_ACCEPT))
        phase = Phase.IN_CALL
        iceRestarts = 0
        refreshService()
        current(EventNames.CALL_ACCEPTED, reason = "Connecting video")
      }

  fun rejectCall(): SessionSnapshot =
      runSync {
        if (phase != Phase.INCOMING) {
          throw CallException("STATE", "There is no incoming call to decline")
        }
        send(Wire.encode(Wire.CALL_REJECT) { put("reason", "Declined") })
        phase = if (serverSocket?.isOpen == true) Phase.JOINED else Phase.HOSTING
        current(EventNames.CALL_REJECTED, reason = "Call declined")
      }

  fun switchCamera(): SessionSnapshot =
      runSync {
        media.switchCamera()
        current(EventNames.MEDIA, reason = if (media.frontCamera) "Front camera" else "Rear camera")
      }

  fun toggleMicrophone(enabled: Boolean): SessionSnapshot =
      runSync {
        media.setMicEnabled(enabled)
        current(EventNames.MEDIA)
      }

  fun toggleCamera(enabled: Boolean): SessionSnapshot =
      runSync {
        media.setCameraEnabled(enabled)
        current(EventNames.MEDIA)
      }

  fun endCall(): SessionSnapshot =
      runSync {
        finishCall(reason = "Call ended", notifyPeer = true)
        current(EventNames.CALL_ENDED, reason = "Call ended")
      }

  fun attachRenderer(stream: String, renderer: SurfaceViewRenderer) {
    media.attach(stream, renderer)
  }

  fun detachRenderer(stream: String, renderer: SurfaceViewRenderer) {
    media.detach(stream, renderer)
  }

  fun shutdown() {
    runSync {
      stopServerInternal()
      disconnectInternal(notify = false)
      nsd.shutdown()
      network.stop()
      role = Role.NONE
      phase = Phase.IDLE
    }
  }

  private fun bindServer(room: String): Int {
    val openPort = findOpenPort()
    val created = SignalingServer(openPort, serverListener)
    created.start()
    server = created
    Log.i(TAG, "bound signaling for $room on $openPort")
    return openPort
  }

  private fun findOpenPort(): Int {
    var candidate = DEFAULT_PORT
    var last: Exception? = null
    while (candidate < DEFAULT_PORT + 8) {
      try {
        ServerSocket().use { probe ->
          probe.reuseAddress = true
          probe.bind(InetSocketAddress("0.0.0.0", candidate))
        }
        return candidate
      } catch (error: Exception) {
        last = error
        candidate += 1
      }
    }
    throw CallException("SERVER", last?.message ?: "Could not open a local port")
  }

  private val serverListener =
      object : SignalingServer.Listener {
        override fun onClientOpen(socket: WebSocket) {
          executor.execute {
            if (!acceptPeerEvents) {
              socket.close(1001, "room closed")
              return@execute
            }
            val existing = serverSocket
            if (existing != null && existing.isOpen && existing !== socket) {
              socket.close(1008, "room occupied")
              return@execute
            }
            serverSocket = socket
            Log.i(TAG, "client socket open")
          }
        }

        override fun onClientMessage(socket: WebSocket, text: String) {
          executor.execute {
            if (socket !== serverSocket) return@execute
            handleMessage(text)
          }
        }

        override fun onClientClosed(socket: WebSocket, reason: String) {
          executor.execute {
            if (socket !== serverSocket) return@execute
            serverSocket = null
            if (!acceptPeerEvents) return@execute
            handlePeerDropped(reason)
          }
        }

        override fun onServerError(message: String) {
          executor.execute { emit(EventNames.ERROR, reason = message) }
        }
      }

  private val clientListener =
      object : SignalingClient.Listener {
        override fun onOpen(opened: SignalingClient) {
          executor.execute {
            if (opened !== client) return@execute
            reconnectAttempt = 0
            cancelGrace()
            val resuming = media.hasLocalMedia() && phase == Phase.RECONNECTING
            if (resuming) {
              send(Wire.encode(Wire.RESUME) { put("roomId", roomId) })
              emit(EventNames.RECONNECTING, reason = "Renegotiating video")
            } else {
              send(
                  Wire.encode(Wire.JOIN) {
                    put("roomId", roomId)
                    put("deviceName", deviceLabel())
                  },
              )
            }
            refreshService()
          }
        }

        override fun onMessage(opened: SignalingClient, text: String) {
          executor.execute {
            if (opened !== client) return@execute
            handleMessage(text)
          }
        }

        override fun onClosed(opened: SignalingClient, reason: String) {
          executor.execute {
            if (opened !== client) return@execute
            client = null
            if (!shouldReconnect) return@execute
            handlePeerDropped(reason)
          }
        }

        override fun onFailure(opened: SignalingClient, message: String) {
          executor.execute {
            if (opened !== client && client != null) return@execute
            emit(EventNames.ERROR, reason = message)
          }
        }
      }

  private fun connectInternal() {
    cancelRetry()
    val previous = client
    client = null
    previous?.close()
    val socket = SignalingClient(NetAddresses.websocketUri(ip, port), clientListener)
    client = socket
    val opened =
        try {
          socket.connectBlocking(8, TimeUnit.SECONDS)
        } catch (error: Exception) {
          Log.w(TAG, "connect failed", error)
          false
        }
    if (!opened && client === socket) {
      client = null
      try {
        socket.close()
      } catch (_: Exception) {}
      if (shouldReconnect) scheduleReconnect()
      else throw CallException("NETWORK", "Could not reach $ip:$port")
    }
  }

  private fun handleMessage(raw: String) {
    val json =
        try {
          Wire.parse(raw)
        } catch (error: Exception) {
          Log.w(TAG, "bad signaling payload", error)
          return
        }
    when (json.optString("type")) {
      Wire.JOIN -> onJoin(json)
      Wire.JOINED -> {
        peerName = json.optString("deviceName", "Host")
        phase = Phase.JOINED
        refreshService()
        emit(EventNames.PEER_JOINED, reason = "Joined room $roomId")
      }
      Wire.JOIN_REJECTED -> {
        shouldReconnect = false
        val why = json.optString("reason", "The host rejected the room code")
        disconnectInternal(notify = false)
        emit(EventNames.CONNECTION_FAILED, reason = why)
      }
      Wire.CALL_INVITE -> {
        if (role == Role.HOST && (phase == Phase.JOINED || phase == Phase.HOSTING)) {
          peerName = json.optString("deviceName", peerName)
          phase = Phase.INCOMING
          emit(EventNames.INCOMING, reason = "$peerName is calling")
        }
      }
      Wire.CALL_ACCEPT -> onCallAccepted()
      Wire.CALL_REJECT -> {
        phase = Phase.JOINED
        emit(EventNames.CALL_REJECTED, reason = json.optString("reason", "Call declined"))
      }
      Wire.OFFER -> onRemoteOffer(json.optString("sdp"))
      Wire.ANSWER -> media.acceptAnswer(json.optString("sdp"))
      Wire.ICE ->
          media.addRemoteCandidate(
              json.optString("sdpMid").ifBlank { null },
              json.optInt("sdpMLineIndex"),
              json.optString("candidate"),
          )
      Wire.CALL_END -> finishCall(json.optString("reason", "The other device ended the call"), false)
      Wire.RESUME -> onResumeRequest()
      Wire.RESUME_OK -> onResumeOk()
      Wire.ICE_RESTART -> if (role == Role.CLIENT && media.hasPeer()) media.createOffer(iceRestart = true)
    }
  }

  private fun onJoin(json: JSONObject) {
    val requested = NetAddresses.normalizeRoom(json.optString("roomId"))
    if (requested != roomId) {
      send(Wire.encode(Wire.JOIN_REJECTED) { put("reason", "Room code does not match") })
      serverSocket?.close(1008, "room mismatch")
      return
    }
    cancelGrace()
    peerName = json.optString("deviceName", "Guest")
    phase = Phase.JOINED
    send(
        Wire.encode(Wire.JOINED) {
          put("roomId", roomId)
          put("deviceName", deviceLabel())
        },
    )
    emit(EventNames.PEER_JOINED, reason = "$peerName joined")
  }

  private fun onCallAccepted() {
    if (role != Role.CLIENT) return
    try {
      media.startLocalMedia()
      media.createPeer()
      audio.acquire()
      media.createOffer()
    } catch (error: Exception) {
      send(Wire.encode(Wire.CALL_END) { put("reason", "Camera could not start") })
      media.releaseAll()
      audio.release()
      phase = Phase.JOINED
      emit(EventNames.ERROR, reason = error.message ?: "Camera could not start")
      return
    }
    phase = Phase.IN_CALL
    iceRestarts = 0
    refreshService()
    emit(EventNames.CALL_ACCEPTED, reason = "Connecting video")
  }

  private fun onRemoteOffer(sdp: String) {
    if (sdp.isBlank()) return
    if (!media.hasPeer()) {
      try {
        if (!media.hasLocalMedia()) media.startLocalMedia()
        media.createPeer()
      } catch (error: Exception) {
        emit(EventNames.ERROR, reason = error.message ?: "Could not accept the offer")
        return
      }
    }
    media.acceptOffer(sdp)
    if (phase == Phase.RECONNECTING) {
      phase = Phase.IN_CALL
      refreshService()
      emit(EventNames.RECONNECTED, reason = "Video restored")
    }
  }

  private fun onResumeRequest() {
    if (role != Role.HOST || (phase != Phase.RECONNECTING && phase != Phase.IN_CALL)) return
    cancelGrace()
    try {
      if (!media.hasLocalMedia()) media.startLocalMedia()
      media.createPeer()
    } catch (error: Exception) {
      emit(EventNames.ERROR, reason = error.message ?: "Could not resume the call")
      return
    }
    phase = Phase.IN_CALL
    send(Wire.encode(Wire.RESUME_OK))
    refreshService()
    emit(EventNames.RECONNECTED, reason = "Peer is back")
  }

  private fun onResumeOk() {
    if (role != Role.CLIENT) return
    try {
      if (!media.hasLocalMedia()) media.startLocalMedia()
      media.createPeer()
      media.createOffer(iceRestart = true)
    } catch (error: Exception) {
      emit(EventNames.ERROR, reason = error.message ?: "Could not resume the call")
      return
    }
    phase = Phase.IN_CALL
    refreshService()
    emit(EventNames.RECONNECTED, reason = "Rejoined the call")
  }

  private fun onMediaPathFailed() {
    if (phase != Phase.IN_CALL && phase != Phase.RECONNECTING) return
    if (iceRestarts >= 2) {
      emit(EventNames.ERROR, reason = "Video could not be restored on this network")
      return
    }
    iceRestarts += 1
    if (role == Role.CLIENT && client?.isOpen == true) {
      media.createOffer(iceRestart = true)
      emit(EventNames.RECONNECTING, reason = "Restarting the media path")
    } else if (role == Role.HOST && serverSocket?.isOpen == true) {
      send(Wire.encode(Wire.ICE_RESTART))
      emit(EventNames.RECONNECTING, reason = "Restarting the media path")
    }
  }

  private fun handlePeerDropped(reason: String) {
    val wasCall =
        phase == Phase.IN_CALL ||
            phase == Phase.OUTGOING ||
            phase == Phase.INCOMING ||
            phase == Phase.RECONNECTING ||
            media.hasPeer()
    if (role == Role.CLIENT && shouldReconnect) {
      if (wasCall) {
        phase = Phase.RECONNECTING
        emit(EventNames.RECONNECTING, reason = "Connection lost. Rejoining…")
      }
      scheduleReconnect()
      return
    }
    if (role == Role.HOST && wasCall) {
      phase = Phase.RECONNECTING
      emit(EventNames.RECONNECTING, reason = "The other device dropped. Waiting…")
      armGrace {
        if (phase != Phase.RECONNECTING) return@armGrace
        finishCall("The other device did not reconnect", notifyPeer = false)
        phase = Phase.HOSTING
        emit(EventNames.PEER_LEFT, reason = reason.ifBlank { "Peer disconnected" })
      }
      return
    }
    peerName = ""
    phase = if (role == Role.HOST && server != null) Phase.HOSTING else Phase.IDLE
    emit(EventNames.PEER_LEFT, reason = reason.ifBlank { "Peer disconnected" })
  }

  private fun finishCall(reason: String, notifyPeer: Boolean) {
    cancelGrace()
    if (notifyPeer) {
      send(Wire.encode(Wire.CALL_END) { put("reason", reason) })
    }
    media.releaseAll()
    audio.release()
    iceRestarts = 0
    peerName = if (serverSocket?.isOpen == true || client?.isOpen == true) peerName else ""
    phase =
        when {
          role == Role.HOST && server != null && serverSocket?.isOpen == true -> Phase.JOINED
          role == Role.HOST && server != null -> Phase.HOSTING
          role == Role.CLIENT && client?.isOpen == true -> Phase.JOINED
          role == Role.CLIENT && shouldReconnect -> Phase.CLIENT_CONNECTING
          else -> Phase.IDLE
        }
    refreshService()
    emit(EventNames.CALL_ENDED, reason = reason)
  }

  private fun scheduleReconnect() {
    if (!shouldReconnect || role != Role.CLIENT) return
    if (retry != null) return
    if (reconnectAttempt >= MAX_RECONNECT) {
      shouldReconnect = false
      media.releaseAll()
      audio.release()
      phase = Phase.IDLE
      role = Role.NONE
      refreshService()
      emit(EventNames.CONNECTION_FAILED, reason = "Could not reach the host")
      return
    }
    val delay = 1000L shl reconnectAttempt.coerceAtMost(3)
    reconnectAttempt += 1
    phase = Phase.RECONNECTING
    emit(EventNames.RECONNECTING, reason = "Trying again (${reconnectAttempt}/$MAX_RECONNECT)")
    val task =
        Runnable {
          retry = null
          executor.execute {
            if (shouldReconnect) connectInternal()
          }
        }
    retry = task
    main.postDelayed(task, delay)
  }

  private fun stopServerInternal() {
    acceptPeerEvents = false
    cancelGrace()
    cancelRetry()
    nsd.unregister()
    val socket = serverSocket
    serverSocket = null
    try {
      socket?.close(1001, "host closed")
    } catch (_: Exception) {}
    val running = server
    server = null
    try {
      running?.stop(400)
    } catch (error: Exception) {
      Log.w(TAG, "server stop failed", error)
    }
    media.releaseAll()
    audio.release()
    if (role == Role.HOST) {
      role = Role.NONE
      phase = Phase.IDLE
      roomId = ""
      port = 0
    }
    refreshService()
    if (role == Role.NONE && !shouldReconnect) network.stop()
  }

  private fun disconnectInternal(notify: Boolean) {
    shouldReconnect = false
    cancelGrace()
    cancelRetry()
    if (notify && (phase == Phase.IN_CALL || phase == Phase.OUTGOING || phase == Phase.RECONNECTING)) {
      send(Wire.encode(Wire.CALL_END) { put("reason", "Disconnected") })
    }
    val socket = client
    client = null
    try {
      socket?.close()
    } catch (_: Exception) {}
    media.releaseAll()
    audio.release()
    if (role == Role.CLIENT) {
      role = Role.NONE
      phase = Phase.IDLE
      peerName = ""
    }
    refreshService()
    if (server == null) network.stop()
  }

  private fun send(text: String) {
    val hostSocket = serverSocket
    if (role == Role.HOST && hostSocket != null) {
      server?.sendTo(hostSocket, text)
      return
    }
    val guest = client
    if (guest != null && guest.isOpen) guest.send(text)
  }

  private fun ensureCallPermissions() {
    val missing = mutableListOf<String>()
    if (!granted(Manifest.permission.CAMERA)) missing.add("camera")
    if (!granted(Manifest.permission.RECORD_AUDIO)) missing.add("microphone")
    if (missing.isEmpty()) return
    emit(EventNames.PERMISSION, reason = "Allow the ${missing.joinToString(" and ")} to place a call")
    throw CallException("PERMISSION", "Camera and microphone permission are required")
  }

  private fun hasDiscoveryPermission(): Boolean {
    return if (Build.VERSION.SDK_INT >= 33) {
      granted(Manifest.permission.NEARBY_WIFI_DEVICES)
    } else {
      granted(Manifest.permission.ACCESS_FINE_LOCATION)
    }
  }

  private fun granted(permission: String): Boolean {
    return ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
  }

  private fun refreshService() {
    val notificationsGranted =
        Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
    if (!notificationsGranted) {
      if (phase == Phase.IN_CALL || phase == Phase.HOSTING || phase == Phase.JOINED) {
        emit(
            EventNames.PERMISSION,
            reason = "Allow notifications so Android does not stop the call in the background",
        )
      }
      return
    }
    when {
      phase == Phase.IN_CALL || phase == Phase.RECONNECTING || phase == Phase.OUTGOING ->
          LanCallService.start(app, LanCallService.MODE_CALL, roomId)
      role == Role.HOST && server != null -> LanCallService.start(app, LanCallService.MODE_HOST, roomId)
      role == Role.CLIENT && client?.isOpen == true ->
          LanCallService.start(app, LanCallService.MODE_CONNECTED, roomId)
      else -> LanCallService.stop(app)
    }
  }

  private fun hookLifecycle() {
    if (lifecycleHooked) return
    lifecycleHooked = true
    main.post {
      try {
        ProcessLifecycleOwner.get().lifecycle.addObserver(
          object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
              executor.execute {
                val wasBackground = inBackground
                inBackground = false
                emit(EventNames.LIFECYCLE, reason = "foreground")
                if (wasBackground && media.hasLocalMedia()) media.restartCapture()
              }
            }

            override fun onStop(owner: LifecycleOwner) {
              executor.execute {
                inBackground = true
                emit(EventNames.LIFECYCLE, reason = "background")
              }
            }
          },
        )
      } catch (error: RuntimeException) {
        Log.w(TAG, "lifecycle observer failed", error)
      }
    }
  }

  private fun armGrace(block: () -> Unit) {
    cancelGrace()
    val task = Runnable { executor.execute(block) }
    grace = task
    main.postDelayed(task, GRACE_MS)
  }

  private fun cancelGrace() {
    grace?.let { main.removeCallbacks(it) }
    grace = null
  }

  private fun cancelRetry() {
    retry?.let { main.removeCallbacks(it) }
    retry = null
  }

  private fun emit(
      type: String,
      reason: String = "",
      roomId: String = this.roomId,
      ip: String = this.ip,
      port: Int = this.port,
      deviceName: String = peerName,
  ) {
    val snapshot =
        SessionSnapshot(
            type = type,
            state = phase.name,
            role = role.name.lowercase(),
            roomId = roomId,
            ip = ip,
            port = port,
            deviceName = deviceName,
            reason = reason,
            micEnabled = media.micEnabled,
            cameraEnabled = media.cameraEnabled,
            usingFrontCamera = media.frontCamera,
        )
    listener?.onSession(snapshot)
  }

  private fun current(type: String, reason: String = ""): SessionSnapshot {
    val snapshot = quiet(type, reason)
    listener?.onSession(snapshot)
    return snapshot
  }

  private fun quiet(type: String, reason: String = ""): SessionSnapshot {
    return SessionSnapshot(
        type = type,
        state = phase.name,
        role = role.name.lowercase(),
        roomId = roomId,
        ip = ip,
        port = port,
        deviceName = peerName,
        reason = reason,
        micEnabled = media.micEnabled,
        cameraEnabled = media.cameraEnabled,
        usingFrontCamera = media.frontCamera,
    )
  }

  private fun deviceLabel(): String {
    val configured =
        if (Build.VERSION.SDK_INT >= 25) {
          try {
            Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME)
          } catch (_: Exception) {
            null
          }
        } else {
          null
        }
    return configured?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Android"
  }

  private fun newRoomId(): String {
    val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    return buildString(6) { repeat(6) { append(alphabet[Random.nextInt(alphabet.length)]) } }
  }

  private fun <T> runSync(block: () -> T): T {
    val latch = CountDownLatch(1)
    var value: T? = null
    var error: Throwable? = null
    executor.execute {
      try {
        value = block()
      } catch (thrown: Throwable) {
        error = thrown
      } finally {
        latch.countDown()
      }
    }
    if (!latch.await(20, TimeUnit.SECONDS)) {
      throw CallException("TIMEOUT", "The local network task timed out")
    }
    error?.let { throw it }
    @Suppress("UNCHECKED_CAST")
    return value as T
  }

  companion object {
    private const val TAG = "LanCall"
    private const val DEFAULT_PORT = 9090
    private const val GRACE_MS = 20_000L
    private const val MAX_RECONNECT = 5

    @Volatile private var instance: CallEngine? = null

    fun get(context: Context): CallEngine {
      val existing = instance
      if (existing != null) return existing
      return synchronized(this) {
        instance ?: CallEngine(context.applicationContext as Application).also { instance = it }
      }
    }
  }
}
