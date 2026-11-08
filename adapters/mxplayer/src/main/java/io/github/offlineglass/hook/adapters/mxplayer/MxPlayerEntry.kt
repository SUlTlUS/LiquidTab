package io.github.offlineglass.hook.adapters.mxplayer

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.IXposedHookZygoteInit
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.offlineglass.hook.HookEntry

/** Capture the module APK independently of the target's package visibility. */
class MxPlayerEntry : IXposedHookZygoteInit, IXposedHookLoadPackage {
    override fun initZygote(startupParam: IXposedHookZygoteInit.StartupParam) {
        MxPlayerModuleContext.startupApkPath = startupParam.modulePath
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        HookEntry().handleLoadPackage(lpparam)
    }
}
