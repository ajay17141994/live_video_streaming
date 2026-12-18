package com.lancall

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.ModuleSpec
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.lancall.codegen.NativeLanCallSpec
import com.lancall.video.RtcVideoViewManager
import javax.inject.Provider

class NativeLanCallPackage : BaseReactPackage() {
  override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? =
      if (name == NativeLanCallSpec.NAME) NativeLanCallModule(reactContext) else null

  override fun getReactModuleInfoProvider(): ReactModuleInfoProvider =
      ReactModuleInfoProvider {
        mapOf(
            NativeLanCallSpec.NAME to
                ReactModuleInfo(
                    NativeLanCallSpec.NAME,
                    NativeLanCallSpec.NAME,
                    false,
                    false,
                    false,
                    true,
                ),
        )
      }

  override fun getViewManagers(reactContext: ReactApplicationContext): List<ModuleSpec> =
      listOf(ModuleSpec.viewManagerSpec(Provider { RtcVideoViewManager() }))
}
