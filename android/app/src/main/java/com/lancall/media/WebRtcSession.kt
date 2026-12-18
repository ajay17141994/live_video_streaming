package com.lancall.media

import android.content.Context
import android.util.Log
import java.util.ArrayDeque
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.Executor

/**
 * Camera, microphone, and the WebRTC peer connection.
 *
 * Peer connection calls run on [executor]. Renderers are attached under
 * [sinkLock] so a view can bind from the UI thread without racing track creation.
 * ICE servers are intentionally empty: on one Wi-Fi or hotspot, host candidates
 * are enough and no STUN or TURN server is contacted.
 */
class WebRtcSession(
    context: Context,
    private val executor: Executor,
    private val events: Events,
) {
  interface Events {
    fun onLocalIce(candidate: IceCandidate)

    fun onLocalDescription(type: String, sdp: String)

    fun onRemoteVideoReady()

    fun onLocalVideoReady()

    fun onConnection(state: String)

    fun onIce(state: String)

    fun onError(message: String)

    fun onMediaChanged()
  }

  private val app = context.applicationContext
  private val eglBase: EglBase = EglBase.create()
  private val sinkLock = Any()

  private var factory: PeerConnectionFactory? = null
  private var audioModule: JavaAudioDeviceModule? = null
  private var peer: PeerConnection? = null
  private var generation = 0

  private var capturer: CameraVideoCapturer? = null
  private var captureHelper: SurfaceTextureHelper? = null
  private var videoSource: VideoSource? = null
  private var audioSource: AudioSource? = null
  private var localVideo: VideoTrack? = null
  private var localAudio: AudioTrack? = null
  private var remoteVideo: VideoTrack? = null
  private var remoteAudio: AudioTrack? = null

  private val localRenderers = LinkedHashSet<SurfaceViewRenderer>()
  private val remoteRenderers = LinkedHashSet<SurfaceViewRenderer>()
  private val pendingIce = ArrayDeque<IceCandidate>()
  private var remoteDescriptionSet = false

  var micEnabled: Boolean = true
    private set

  var cameraEnabled: Boolean = true
    private set

  var frontCamera: Boolean = true
    private set

  var audioInterrupted: Boolean = false
    private set

  val sharedContext: EglBase.Context
    get() = eglBase.eglBaseContext

  fun hasLocalMedia(): Boolean = localVideo != null || localAudio != null

  fun hasPeer(): Boolean = peer != null

  fun attach(stream: String, renderer: SurfaceViewRenderer) {
    synchronized(sinkLock) {
      if (stream == "local") {
        localRenderers.add(renderer)
        localVideo?.addSink(renderer)
        renderer.setMirror(frontCamera)
      } else {
        remoteRenderers.add(renderer)
        remoteVideo?.addSink(renderer)
        renderer.setMirror(false)
      }
    }
  }

  fun detach(stream: String, renderer: SurfaceViewRenderer) {
    synchronized(sinkLock) {
      if (stream == "local") {
        localRenderers.remove(renderer)
        localVideo?.removeSink(renderer)
      } else {
        remoteRenderers.remove(renderer)
        remoteVideo?.removeSink(renderer)
      }
    }
  }

  fun startLocalMedia() {
    ensureFactory()
    if (hasLocalMedia()) return
    val created = createCapturer(frontCamera)
        ?: throw IllegalStateException("No camera is available on this device")
    capturer = created
    val helper = SurfaceTextureHelper.create("LanCallCapture", eglBase.eglBaseContext)
    captureHelper = helper
    val source = factory!!.createVideoSource(created.isScreencast)
    videoSource = source
    created.initialize(helper, app, source.capturerObserver)
    startCapture(created)
    val video = factory!!.createVideoTrack("lancall-video", source)
    video.setEnabled(cameraEnabled)
    val audioConstraints = MediaConstraints()
    val audioSrc = factory!!.createAudioSource(audioConstraints)
    audioSource = audioSrc
    val audio = factory!!.createAudioTrack("lancall-audio", audioSrc)
    audio.setEnabled(micEnabled)
    synchronized(sinkLock) {
      localVideo = video
      localAudio = audio
      localRenderers.forEach { renderer ->
        video.addSink(renderer)
        renderer.setMirror(frontCamera)
      }
    }
    events.onLocalVideoReady()
  }

  fun createPeer() {
    closePeer()
    ensureFactory()
    val config =
        PeerConnection.RTCConfiguration(emptyList()).apply {
          sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
          iceTransportsType = PeerConnection.IceTransportsType.ALL
          continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
          bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
          rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
          tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED
          keyType = PeerConnection.KeyType.ECDSA
        }
    val token = generation
    val created =
        factory?.createPeerConnection(config, peerObserver(token))
            ?: throw IllegalStateException("Could not create the peer connection")
    peer = created
    localAudio?.let { created.addTrack(it, listOf(STREAM_ID)) }
    localVideo?.let { created.addTrack(it, listOf(STREAM_ID)) }
  }

  fun createOffer(iceRestart: Boolean = false) {
    val connection = peer ?: return
    val token = generation
    val constraints =
        MediaConstraints().apply {
          if (iceRestart) {
            mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
          }
        }
    connection.createOffer(
        object : SimpleSdpObserver() {
          override fun onCreateSuccess(description: SessionDescription?) {
            if (description == null) return
            executor.execute {
              if (token != generation) return@execute
              applyLocal(connection, description, token)
            }
          }

          override fun onCreateFailure(error: String?) {
            executor.execute { events.onError(error ?: "Could not create the offer") }
          }
        },
        constraints,
    )
  }

  fun acceptOffer(sdp: String) {
    val connection = peer ?: return
    val token = generation
    connection.setRemoteDescription(
        object : SimpleSdpObserver() {
          override fun onSetSuccess() {
            executor.execute {
              if (token != generation) return@execute
              flushIce()
              connection.createAnswer(
                  object : SimpleSdpObserver() {
                    override fun onCreateSuccess(description: SessionDescription?) {
                      if (description == null) return
                      executor.execute {
                        if (token != generation) return@execute
                        applyLocal(connection, description, token)
                      }
                    }

                    override fun onCreateFailure(error: String?) {
                      executor.execute { events.onError(error ?: "Could not create the answer") }
                    }
                  },
                  MediaConstraints(),
              )
            }
          }

          override fun onSetFailure(error: String?) {
            executor.execute { events.onError(error ?: "Could not apply the offer") }
          }
        },
        SessionDescription(SessionDescription.Type.OFFER, sdp),
    )
  }

  fun acceptAnswer(sdp: String) {
    val connection = peer ?: return
    val token = generation
    connection.setRemoteDescription(
        object : SimpleSdpObserver() {
          override fun onSetSuccess() {
            executor.execute {
              if (token != generation) return@execute
              flushIce()
            }
          }

          override fun onSetFailure(error: String?) {
            executor.execute { events.onError(error ?: "Could not apply the answer") }
          }
        },
        SessionDescription(SessionDescription.Type.ANSWER, sdp),
    )
  }

  fun addRemoteCandidate(mid: String?, index: Int, sdp: String) {
    val candidate = IceCandidate(mid, index, sdp)
    if (!remoteDescriptionSet || peer == null) {
      pendingIce.add(candidate)
      return
    }
    peer?.addIceCandidate(candidate)
  }

  fun setMicEnabled(enabled: Boolean) {
    micEnabled = enabled
    localAudio?.setEnabled(enabled)
    events.onMediaChanged()
  }

  fun setCameraEnabled(enabled: Boolean) {
    if (enabled == cameraEnabled) {
      localVideo?.setEnabled(enabled)
      events.onMediaChanged()
      return
    }
    cameraEnabled = enabled
    localVideo?.setEnabled(enabled)
    val camera = capturer
    if (camera != null) {
      try {
        if (enabled) startCapture(camera) else camera.stopCapture()
      } catch (error: Exception) {
        Log.w(TAG, "camera toggle failed", error)
        events.onError("Could not change the camera")
      }
    }
    events.onMediaChanged()
  }

  fun switchCamera() {
    val camera = capturer ?: throw IllegalStateException("Camera is not running")
    if (!cameraEnabled) throw IllegalStateException("Turn the camera on before switching it")
    camera.switchCamera(
        object : CameraVideoCapturer.CameraSwitchHandler {
          override fun onCameraSwitchDone(isFront: Boolean) {
            frontCamera = isFront
            synchronized(sinkLock) {
              localRenderers.forEach { it.setMirror(isFront) }
            }
            executor.execute { events.onMediaChanged() }
          }

          override fun onCameraSwitchError(error: String?) {
            executor.execute { events.onError(error ?: "Could not switch camera") }
          }
        },
    )
  }

  fun setRemoteAudioEnabled(enabled: Boolean) {
    audioInterrupted = !enabled
    remoteAudio?.setEnabled(enabled)
  }

  fun restartCapture() {
    val camera = capturer ?: return
    if (!cameraEnabled) return
    try {
      camera.stopCapture()
    } catch (error: Exception) {
      Log.w(TAG, "stop before resume failed", error)
    }
    try {
      startCapture(camera)
    } catch (error: Exception) {
      events.onError("Camera did not resume after returning to the app")
    }
  }

  fun closePeer() {
    generation += 1
    remoteDescriptionSet = false
    pendingIce.clear()
    synchronized(sinkLock) {
      remoteVideo?.let { track -> remoteRenderers.forEach { track.removeSink(it) } }
      remoteVideo = null
      remoteAudio = null
    }
    try {
      peer?.dispose()
    } catch (error: Exception) {
      Log.w(TAG, "peer dispose failed", error)
    }
    peer = null
  }

  fun releaseAll() {
    closePeer()
    synchronized(sinkLock) {
      localVideo?.let { track -> localRenderers.forEach { track.removeSink(it) } }
      localVideo = null
      localAudio = null
    }
    try {
      capturer?.stopCapture()
    } catch (error: Exception) {
      Log.w(TAG, "stop capture failed", error)
    }
    try {
      capturer?.dispose()
    } catch (error: Exception) {
      Log.w(TAG, "capturer dispose failed", error)
    }
    capturer = null
    try {
      videoSource?.dispose()
      audioSource?.dispose()
    } catch (error: Exception) {
      Log.w(TAG, "source dispose failed", error)
    }
    videoSource = null
    audioSource = null
    try {
      captureHelper?.dispose()
    } catch (error: Exception) {
      Log.w(TAG, "capture helper dispose failed", error)
    }
    captureHelper = null
    try {
      factory?.dispose()
    } catch (error: Exception) {
      Log.w(TAG, "factory dispose failed", error)
    }
    factory = null
    try {
      audioModule?.release()
    } catch (error: Exception) {
      Log.w(TAG, "audio module release failed", error)
    }
    audioModule = null
    micEnabled = true
    cameraEnabled = true
    frontCamera = true
    audioInterrupted = false
  }

  fun releaseEgl() {
    try {
      eglBase.release()
    } catch (error: Exception) {
      Log.w(TAG, "egl release failed", error)
    }
  }

  private fun applyLocal(connection: PeerConnection, description: SessionDescription, token: Int) {
    connection.setLocalDescription(
        object : SimpleSdpObserver() {
          override fun onSetSuccess() {
            executor.execute {
              if (token != generation) return@execute
              events.onLocalDescription(description.type.canonicalForm(), description.description)
            }
          }

          override fun onSetFailure(error: String?) {
            executor.execute { events.onError(error ?: "Could not set the local description") }
          }
        },
        description,
    )
  }

  private fun flushIce() {
    remoteDescriptionSet = true
    while (pendingIce.isNotEmpty()) {
      peer?.addIceCandidate(pendingIce.removeFirst())
    }
  }

  private fun ensureFactory() {
    if (factory != null) return
    PeerConnectionFactory.initialize(
        PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions(),
    )
    val audioDevice =
        JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
    audioModule = audioDevice
    factory =
        PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDevice)
            .setVideoEncoderFactory(
                DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true),
            )
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
  }

  private fun createCapturer(front: Boolean): CameraVideoCapturer? {
    val enumerator =
        if (Camera2Enumerator.isSupported(app)) {
          Camera2Enumerator(app)
        } else {
          Camera1Enumerator(true)
        }
    val names = enumerator.deviceNames
    val match =
        names.firstOrNull { name ->
          if (front) enumerator.isFrontFacing(name) else !enumerator.isFrontFacing(name)
        } ?: names.firstOrNull()
            ?: return null
    frontCamera = enumerator.isFrontFacing(match)
    return enumerator.createCapturer(match, cameraEvents) as? CameraVideoCapturer
  }

  private fun startCapture(camera: CameraVideoCapturer) {
    var last: Exception? = null
    for ((width, height, fps) in CAPTURE_ATTEMPTS) {
      try {
        camera.startCapture(width, height, fps)
        return
      } catch (error: Exception) {
        last = error
        Log.w(TAG, "capture $width x $height failed", error)
      }
    }
    throw last ?: IllegalStateException("Could not start the camera")
  }

  private fun peerObserver(token: Int): PeerConnection.Observer {
    return object : PeerConnection.Observer {
      override fun onSignalingChange(state: PeerConnection.SignalingState) {}

      override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
        executor.execute {
          if (token != generation) return@execute
          events.onIce(state.name.lowercase())
        }
      }

      override fun onIceConnectionReceivingChange(receiving: Boolean) {}

      override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}

      override fun onIceCandidate(candidate: IceCandidate) {
        executor.execute {
          if (token != generation) return@execute
          events.onLocalIce(candidate)
        }
      }

      override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}

      override fun onAddStream(stream: MediaStream) {}

      override fun onRemoveStream(stream: MediaStream) {}

      override fun onDataChannel(channel: DataChannel) {}

      override fun onRenegotiationNeeded() {}

      override fun onTrack(transceiver: RtpTransceiver) {
        val track = transceiver.receiver.track() ?: return
        executor.execute {
          if (token != generation) return@execute
          when (track) {
            is VideoTrack -> {
              synchronized(sinkLock) {
                remoteVideo = track
                remoteRenderers.forEach { track.addSink(it) }
              }
              events.onRemoteVideoReady()
            }
            is AudioTrack -> {
              remoteAudio = track
              track.setEnabled(!audioInterrupted)
            }
          }
        }
      }

      override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
        executor.execute {
          if (token != generation) return@execute
          events.onConnection(newState.name.lowercase())
        }
      }
    }
  }

  private val cameraEvents =
      object : CameraVideoCapturer.CameraEventsHandler {
        override fun onCameraError(error: String?) {
          executor.execute { events.onError(error ?: "Camera error") }
        }

        override fun onCameraDisconnected() {
          executor.execute {
            if (cameraEnabled) {
              events.onError("Camera was disconnected")
            }
          }
        }

        override fun onCameraFreezed(error: String?) {
          Log.w(TAG, "camera frozen: $error")
        }

        override fun onCameraOpening(cameraName: String?) {}

        override fun onFirstFrameAvailable() {
          executor.execute { events.onLocalVideoReady() }
        }

        override fun onCameraClosed() {}
      }

  private open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(description: SessionDescription?) {}

    override fun onSetSuccess() {}

    override fun onCreateFailure(error: String?) {}

    override fun onSetFailure(error: String?) {}
  }

  companion object {
    private const val TAG = "LanCall"
    private const val STREAM_ID = "lancall"
    private val CAPTURE_ATTEMPTS =
        listOf(Triple(1280, 720, 30), Triple(640, 480, 30), Triple(320, 240, 24))
  }
}
