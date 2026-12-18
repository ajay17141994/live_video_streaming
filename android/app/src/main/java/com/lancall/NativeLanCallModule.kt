package com.lancall

import android.util.Log
import android.view.WindowManager
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.lancall.codegen.NativeLanCallSpec
import com.lancall.engine.CallEngine
import com.lancall.engine.CallException
import com.lancall.engine.EngineListener
import com.lancall.engine.SessionSnapshot
import com.lancall.engine.toWritableMap
import com.lancall.protocol.EventNames

class NativeLanCallModule(reactContext: ReactApplicationContext) :
    NativeLanCallSpec(reactContext), EngineListener {
  private val engine = CallEngine.get(reactContext)

  init {
    engine.setListener(this)
  }

  override fun onSession(snapshot: SessionSnapshot) {
    try {
      emitOnSessionEvent(snapshot.toWritableMap())
    } catch (error: Throwable) {
      Log.w(TAG, "event dropped", error)
    }
    val keepOn =
        snapshot.type == EventNames.CALL_ACCEPTED ||
            snapshot.type == EventNames.OUTGOING ||
            snapshot.type == EventNames.INCOMING ||
            snapshot.type == EventNames.RECONNECTING ||
            snapshot.type == EventNames.RECONNECTED ||
            snapshot.type == EventNames.REMOTE_VIDEO
    val release =
        snapshot.type == EventNames.CALL_ENDED ||
            snapshot.type == EventNames.CALL_REJECTED ||
            snapshot.type == EventNames.SERVER_STOPPED ||
            snapshot.type == EventNames.CONNECTION_FAILED
    if (keepOn) setKeepScreenOn(true)
    if (release) setKeepScreenOn(false)
  }

  override fun invalidate() {
    setKeepScreenOn(false)
    engine.setListener(null)
    engine.shutdown()
    super.invalidate()
  }

  override fun startLocalServer(promise: Promise) = guard(promise) { engine.startLocalServer() }

  override fun stopLocalServer(promise: Promise) = guard(promise) { engine.stopLocalServer() }

  override fun connectToHost(ip: String, port: Double, roomId: String, promise: Promise) =
      guard(promise) { engine.connectToHost(ip, port.toInt(), roomId) }

  override fun disconnect(promise: Promise) = guard(promise) { engine.disconnect() }

  override fun startDiscovery(promise: Promise) = guard(promise) { engine.startDiscovery() }

  override fun stopDiscovery(promise: Promise) = guard(promise) { engine.stopDiscovery() }

  override fun startVideoCall(promise: Promise) = guard(promise) { engine.startVideoCall() }

  override fun acceptCall(promise: Promise) = guard(promise) { engine.acceptCall() }

  override fun rejectCall(promise: Promise) = guard(promise) { engine.rejectCall() }

  override fun switchCamera(promise: Promise) = guard(promise) { engine.switchCamera() }

  override fun toggleMicrophone(enabled: Boolean, promise: Promise) =
      guard(promise) { engine.toggleMicrophone(enabled) }

  override fun toggleCamera(enabled: Boolean, promise: Promise) =
      guard(promise) { engine.toggleCamera(enabled) }

  override fun endCall(promise: Promise) = guard(promise) { engine.endCall() }

  override fun getSnapshot(promise: Promise) {
    try {
      promise.resolve(engine.snapshot().toWritableMap())
    } catch (error: Throwable) {
      reject(promise, error)
    }
  }

  private fun guard(promise: Promise, block: () -> SessionSnapshot) {
    try {
      promise.resolve(block().toWritableMap())
    } catch (error: Throwable) {
      reject(promise, error)
    }
  }

  private fun reject(promise: Promise, error: Throwable) {
    val code = (error as? CallException)?.code ?: "INTERNAL"
    promise.reject(code, error.message ?: "LanCall failed", error)
  }

  private fun setKeepScreenOn(enabled: Boolean) {
    val activity = reactApplicationContext.currentActivity ?: return
    activity.runOnUiThread {
      if (enabled) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      } else {
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      }
    }
  }

  companion object {
    private const val TAG = "LanCall"
  }
}
