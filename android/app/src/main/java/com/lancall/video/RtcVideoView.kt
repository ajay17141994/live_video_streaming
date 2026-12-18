package com.lancall.video

import android.content.Context
import android.graphics.Color
import android.widget.FrameLayout
import com.lancall.engine.CallEngine
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * Hosts a WebRTC surface. Local preview is a media overlay so it draws above
 * the remote surface; call controls stay outside the video bounds.
 */
class RtcVideoView(context: Context) : FrameLayout(context) {
  val renderer = SurfaceViewRenderer(context)
  private var stream = "remote"
  private var ready = false

  init {
    setBackgroundColor(Color.BLACK)
    addView(
        renderer,
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
    )
  }

  fun initRenderer() {
    if (ready) return
    renderer.init(CallEngine.get(context).sharedEgl(), null)
    renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
    renderer.setEnableHardwareScaler(false)
    ready = true
    bind()
  }

  fun setStream(next: String?) {
    val value = if (next == "local") "local" else "remote"
    if (value == stream) {
      renderer.setZOrderMediaOverlay(value == "local")
      return
    }
    if (ready) CallEngine.get(context).detachRenderer(stream, renderer)
    stream = value
    renderer.setZOrderMediaOverlay(value == "local")
    if (ready) bind()
  }

  fun setMirror(mirror: Boolean) {
    renderer.setMirror(mirror)
  }

  fun releaseRenderer() {
    if (ready) {
      CallEngine.get(context).detachRenderer(stream, renderer)
      renderer.release()
      ready = false
    }
  }

  private fun bind() {
    renderer.setMirror(stream == "local")
    CallEngine.get(context).attachRenderer(stream, renderer)
  }

  override fun requestLayout() {
    super.requestLayout()
    post(layoutRunnable)
  }

  private val layoutRunnable = Runnable {
    measure(
        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
    )
    layout(left, top, right, bottom)
  }
}
