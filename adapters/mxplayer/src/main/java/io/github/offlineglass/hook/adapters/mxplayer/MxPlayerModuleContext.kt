package io.github.offlineglass.hook.adapters.mxplayer

import android.app.Activity
import android.content.Context
import io.github.offlineglass.hook.MeloXModuleContext

internal object MxPlayerModuleContext {
    var startupApkPath: String?
        get() = MeloXModuleContext.startupApkPath
        set(value) { MeloXModuleContext.startupApkPath = value }

    fun create(activity: Activity): Context = MeloXModuleContext.create(activity)
}
