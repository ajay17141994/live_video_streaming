package com.lancall.video

import com.facebook.react.module.annotations.ReactModule
import com.facebook.react.uimanager.SimpleViewManager
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.ViewManagerDelegate
import com.facebook.react.uimanager.annotations.ReactProp
import com.facebook.react.viewmanagers.RtcVideoViewManagerDelegate
import com.facebook.react.viewmanagers.RtcVideoViewManagerInterface

@ReactModule(name = RtcVideoViewManager.NAME)
class RtcVideoViewManager :
    SimpleViewManager<RtcVideoView>(), RtcVideoViewManagerInterface<RtcVideoView> {
  private val delegate = RtcVideoViewManagerDelegate(this)

  override fun getDelegate(): ViewManagerDelegate<RtcVideoView> = delegate

  override fun getName(): String = NAME

  override fun createViewInstance(reactContext: ThemedReactContext): RtcVideoView {
    return RtcVideoView(reactContext).also { it.initRenderer() }
  }

  @ReactProp(name = "stream")
  override fun setStream(view: RtcVideoView, value: String?) {
    view.setStream(value)
  }

  @ReactProp(name = "mirror")
  override fun setMirror(view: RtcVideoView, value: Boolean) {
    view.setMirror(value)
  }

  override fun onDropViewInstance(view: RtcVideoView) {
    view.releaseRenderer()
    super.onDropViewInstance(view)
  }

  companion object {
    const val NAME = "RtcVideoView"
  }
}
