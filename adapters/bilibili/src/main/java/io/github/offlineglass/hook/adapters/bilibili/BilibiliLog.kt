package io.github.offlineglass.hook.adapters.bilibili

import android.util.Log
import de.robv.android.xposed.XposedBridge

/**
 * XposedBridge.log is swallowed by some legacy bridges (LSPatch's
 * VectorLegacyBridge writes it somewhere other than logcat), which makes
 * on-device verification impossible. Mirror the diagnostics to logcat under a
 * dedicated tag so `adb logcat -s LiquidTabBili` always shows them.
 */
internal object BilibiliLog {
    private const val TAG = "LiquidTabBili"

    fun i(message: String) {
        runCatching { Log.i(TAG, message) }
        XposedBridge.log("[LiquidTab][Bilibili] $message")
    }
}
