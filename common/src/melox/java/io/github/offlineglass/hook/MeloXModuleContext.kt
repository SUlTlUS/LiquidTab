package io.github.offlineglass.hook

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Resources
import de.robv.android.xposed.XposedHelpers
import io.github.offlineglass.config.ConfigContract
import java.io.File

/** Compose must resolve module resources through the module's own class loader. */
internal object MeloXModuleContext {
    @Volatile var startupApkPath: String? = null

    fun create(host: Context): Context {
        val module = runCatching {
            host.createPackageContext(ConfigContract.MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
        }.getOrNull()
        val resources = module?.resources ?: fromApk(host)
        resources.getString(com.lladlam.melox.R.string.tab_home)
        android.util.Log.i("LiquidTabMeloX", "resources ready source=${if (module != null) "package" else "apk"}")
        return object : ContextWrapper(host) {
            override fun getResources(): Resources = resources
            override fun getAssets(): AssetManager = resources.assets
            override fun getClassLoader(): ClassLoader = MeloXModuleContext::class.java.classLoader!!
        }
    }

    @Suppress("DEPRECATION")
    private fun fromApk(host: Context): Resources {
        val loader = MeloXModuleContext::class.java.classLoader!!
        val startup = startupApkPath?.takeIf { File(it).isFile }
        val urls = if (startup != null) emptyList() else runCatching {
            loader.getResources("META-INF/melox-tabbar/provenance.json").toList().map { it.toString() }
        }.getOrDefault(emptyList())
        val path = meloXModulePath(startup, urls)
            ?: error("Module APK unavailable for MeloX resources")
        check(File(path).isFile) { "Module APK path is not a readable file" }
        org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/content/res/AssetManager;")
        val assets = AssetManager::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        try {
            check((XposedHelpers.callMethod(assets, "addAssetPath", path) as? Int ?: 0) != 0)
            return Resources(assets, host.resources.displayMetrics, host.resources.configuration)
        } catch (failure: Throwable) {
            assets.close()
            throw failure
        }
    }
}
