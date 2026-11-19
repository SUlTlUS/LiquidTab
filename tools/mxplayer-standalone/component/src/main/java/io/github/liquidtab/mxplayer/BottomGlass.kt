package io.github.liquidtab.mxplayer

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.offlineglass.hook.adapters.AdapterNavigationSearch
import io.github.offlineglass.hook.adapters.mxplayer.MxPlayerCapabilities
import io.github.offlineglass.hook.adapters.mxplayer.MxPlayerMeloXHost
import io.github.offlineglass.hook.adapters.mxplayer.MxPlayerNativeViews
import io.github.offlineglass.hook.adapters.mxplayer.MxPlayerSpec
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.WeakHashMap

/** Standalone APK entry invoked from ActivityWelcomeMX.onResume(). */
object BottomGlass {
    private const val TAG = "LiquidTabMX"
    private val hosts = WeakHashMap<Activity, WeakReference<MxPlayerMeloXHost>>()
    private val pending = WeakHashMap<Activity, Boolean>()
    private val attachCooldownAt = WeakHashMap<Activity, Long>()
    private var callbacksInstalled = false
    private var capabilityLogged = false

    @JvmStatic
    fun attach(activity: Activity) {
        if (Build.VERSION.SDK_INT < 33) return
        val existing = hosts[activity]?.get()
        if (existing != null && existing.sourceAttached) {
            existing.sync()
            return
        }
        existing?.dispose()
        hosts.remove(activity)
        if (!capabilityLogged) {
            capabilityLogged = true
            val hasPlayGetter = MxPlayerCapabilities.playGetter(activity.javaClass) != null
            val hasThemeContract = runCatching {
                val type = Class.forName("yri", false, activity.classLoader)
                MxPlayerCapabilities.theme(type) != null
            }.getOrDefault(false)
            Log.i(TAG, "capabilities: nativeDark=$hasThemeContract playButton=$hasPlayGetter")
        }
        if (!callbacksInstalled) {
            activity.application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(target: Activity) {
                    val current = hosts[target]?.get()
                    if (current != null && current.sourceAttached) {
                        current.sync()
                    } else if (target.javaClass.name == "com.mxtech.videoplayer.ad.ActivityWelcomeMX") {
                        attach(target)
                    }
                }

                override fun onActivityPaused(target: Activity) {
                    hosts[target]?.get()?.stop()
                }

                override fun onActivityStopped(target: Activity) {
                    hosts[target]?.get()?.stop()
                }

                override fun onActivityDestroyed(target: Activity) {
                    hosts.remove(target)?.get()?.dispose()
                    pending.remove(target)
                    attachCooldownAt.remove(target)
                }

                override fun onActivityCreated(target: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(target: Activity) = Unit
                override fun onActivitySaveInstanceState(target: Activity, outState: Bundle) = Unit
            })
            callbacksInstalled = true
        }
        if (pending[activity] == true) return
        val now = SystemClock.uptimeMillis()
        val lastAttempt = attachCooldownAt[activity] ?: 0L
        if (now - lastAttempt < 120L) return
        attachCooldownAt[activity] = now
        pending[activity] = true
        val ref = WeakReference(activity)
        val decor = activity.window?.decorView
        if (decor == null) {
            pending.remove(activity)
            return
        }

        fun tryMount(remaining: Int) {
            val owner = ref.get() ?: return
            if (owner.isDestroyed || owner.isFinishing) {
                pending.remove(owner)
                return
            }
            if (mount(owner)) {
                pending.remove(owner)
                return
            }
            if (remaining > 0) {
                decor.postDelayed({ tryMount(remaining - 1) }, 50L)
            } else {
                pending.remove(owner)
            }
        }
        tryMount(40)
    }

    private fun mount(activity: Activity): Boolean {
        val current = hosts[activity]?.get()
        if (current != null && current.sourceAttached) {
            current.sync()
            return true
        }
        val root = activity.window?.decorView ?: return false
        val navigation = AdapterNavigationSearch.findFirst(root) { group ->
            group.isShown &&
                AdapterNavigationSearch.resourceEntryName(group) == "online_bottom_layout" &&
                MxPlayerNativeViews.tabs(group).size in MxPlayerSpec.PREFERRED_SLOTS
        } ?: return false
        var sceneParent: View? = navigation.parent as? View
        var scene: ViewGroup? = null
        while (sceneParent is ViewGroup) {
            if (AdapterNavigationSearch.resourceEntryName(sceneParent) == "toolbar_activity_layout") {
                scene = sceneParent
                break
            }
            sceneParent = sceneParent.parent as? View
        }
        val resolvedScene = scene ?: return false
        val content = resolvedScene.parent as? FrameLayout ?: return false
        hosts[activity] = WeakReference(MxPlayerMeloXHost(activity, content, resolvedScene, navigation))
        return true
    }
}

/** Package 0x7e keeps Compose/MeloX resources isolated from MX Player's obfuscated 0x7f resources. */
internal class EmbeddedResources(activity: Activity) {
    private val loader = ResourcesLoader()
    private val provider: ResourcesProvider
    private val res: Resources
    val context: Context

    init {
        val data = activity.assets.open("liquidtab/mxplayer-res.apk").use { it.readBytes() }
        val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        val archive = File(activity.codeCacheDir, "liquidtab-mx-$hash.apk")
        if (!archive.exists()) archive.writeBytes(data)
        provider = ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_ONLY).use {
            ResourcesProvider.loadFromApk(it)
        }
        loader.addProvider(provider)
        res = activity.createConfigurationContext(Configuration(activity.resources.configuration)).resources
        res.addLoaders(loader)
        val theme = res.newTheme().apply { setTo(activity.theme) }
        context = object : ContextWrapper(activity) {
            override fun getResources(): Resources = res
            override fun getAssets() = res.assets
            override fun getTheme() = theme
            override fun getClassLoader(): ClassLoader = BottomGlass::class.java.classLoader!!
        }
    }

    fun close() {
        runCatching { res.removeLoaders(loader) }
        runCatching { loader.removeProvider(provider) }
        runCatching { provider.close() }
    }
}

/** Save and suppress click/focus touch capture without blocking programmatic performClick(). */
internal class ViewTouchSuppression {
    private data class Saved(val clickable: Boolean, val longClickable: Boolean, val focusable: Int)
    private val saved = WeakHashMap<View, Saved>()

    fun apply(root: View, suppress: Boolean) {
        if (suppress) suppressTree(root) else restoreAll()
    }

    private fun suppressTree(view: View) {
        if (!saved.containsKey(view)) {
            saved[view] = Saved(view.isClickable, view.isLongClickable, view.focusable)
        }
        if (view.isClickable) view.isClickable = false
        if (view.isLongClickable) view.isLongClickable = false
        if (view.focusable != View.NOT_FOCUSABLE) view.focusable = View.NOT_FOCUSABLE
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                suppressTree(view.getChildAt(i))
            }
        }
    }

    fun restoreAll() {
        for ((view, state) in saved) {
            view.isClickable = state.clickable
            view.isLongClickable = state.longClickable
            view.focusable = state.focusable
        }
        saved.clear()
    }
}
