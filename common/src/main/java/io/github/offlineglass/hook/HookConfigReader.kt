package io.github.offlineglass.hook

import android.content.Context
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XSharedPreferences
import io.github.offlineglass.config.ConfigContract
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.config.BottomBarStyle
import io.github.offlineglass.config.TopGlassConfig
import io.github.offlineglass.config.PageHookConfig
import io.github.offlineglass.config.SearchBlurConfig
import io.github.offlineglass.config.ConfigRequestReceiver
import io.github.offlineglass.targets.AppCatalog
import io.github.offlineglass.hook.adapters.TargetAdapterRegistry

object HookConfigReader {
    // Separate from the compositor worker: slow provider IPC must not hold up frames.
    private val refreshExecutor = java.util.concurrent.ThreadPoolExecutor(
        0, 1, 10L, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue<Runnable>(),
        java.util.concurrent.ThreadFactory { task ->
            Thread(task, "LiquidTab-Config").apply { isDaemon = true }
        },
    )
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val readBatches = HookConfigReadBatches<GlassConfig?>()

    fun readFreshAsync(context: Context, packageName: String, complete: (GlassConfig?) -> Unit) {
        val appContext = context.applicationContext ?: context
        val key = canonicalPackage(packageName)
        if (!readBatches.enqueue(key, complete)) return
        refreshExecutor.execute {
            val value = runCatching { readFresh(appContext, packageName) }.getOrNull()
            mainHandler.post {
                // A newer broadcast may arrive while this callback waits in the UI queue.
                val latest = snapshots.get(key)?.config ?: value
                readBatches.take(key).forEach { callback ->
                    runCatching { callback(latest) }.onFailure {
                        XposedBridge.log("[LiquidTab][ConfigSync] refresh callback failed: $it")
                    }
                }
            }
        }
    }

    private data class Cached(val packageName: String, val config: GlassConfig, val time: Long)
    @Volatile private var cached: Cached? = null
    @Volatile private var qqProcessConfig: GlassConfig? = null
    private val snapshots = HookConfigSnapshots()
    private val listeners = HookConfigListeners()
    private val syncReceivers = mutableMapOf<String, BroadcastReceiver>()
    private val requestTimes = mutableMapOf<String, Long>()

    private fun canonicalPackage(packageName: String) = AppCatalog.forPackage(packageName)?.packageName ?: packageName

    /** Main-thread notifications for custom UI hosts that do not own a GlassHostLayout. */
    fun observe(context: Context, packageName: String, changed: (GlassConfig) -> Unit): AutoCloseable {
        val key = canonicalPackage(packageName)
        val subscription = listeners.add(key) { value ->
            runCatching { changed(value) }.onFailure {
                XposedBridge.log("[LiquidTab][ConfigSync] UI notification failed: $it")
            }
        }
        runCatching { ensureConfigSync(context) }
        notifyConfigChanged(key)
        return subscription
    }

    private fun notifyConfigChanged(packageName: String) {
        mainHandler.post {
            snapshots.get(packageName)?.let { listeners.publish(packageName, it.config) }
        }
    }

    @Synchronized private fun ensureConfigSync(context: Context) {
        val owner = context.applicationContext ?: context
        val targetPackage = owner.packageName
        if (targetPackage in syncReceivers || AppCatalog.forPackage(targetPackage) == null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != ConfigContract.ACTION_CONFIG_RESPONSE) return
                val bundle = intent.extras ?: return
                if (bundle.getString(ConfigContract.KEY_PACKAGE) != targetPackage) return
                rememberSnapshot(owner, canonicalPackage(targetPackage), HookConfigSnapshot(
                    GlassConfig.fromBundle(bundle), bundle.getLong(ConfigContract.KEY_REVISION, 0L),
                ))
            }
        }
        owner.registerReceiver(receiver, IntentFilter(ConfigContract.ACTION_CONFIG_RESPONSE),
            ConfigContract.CONFIG_SYNC_PERMISSION, null, Context.RECEIVER_EXPORTED)
        syncReceivers[targetPackage] = receiver
    }

    /** Explicit component uses the code namespace, which differs from the APK applicationId. */
    @Synchronized fun requestConfig(context: Context) {
        val targetPackage = context.packageName
        if (AppCatalog.forPackage(targetPackage) == null) return
        runCatching { ensureConfigSync(context) }.onFailure {
            XposedBridge.log("[LiquidTab][ConfigSync] receiver registration failed: $it")
        }
        val now = android.os.SystemClock.elapsedRealtime()
        requestTimes[targetPackage]?.let { if (now - it < PROVIDER_FAILURE_BACKOFF_MS) return }
        requestTimes[targetPackage] = now
        runCatching {
            context.sendBroadcast(Intent(ConfigContract.ACTION_CONFIG_REQUEST)
                .setComponent(ComponentName(MODULE_PACKAGE, ConfigRequestReceiver::class.java.name))
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra(ConfigContract.EXTRA_REQUEST_PACKAGE, targetPackage))
        }.onFailure { XposedBridge.log("[LiquidTab][ConfigSync] request failed: $it") }
    }

    private fun rememberSnapshot(context: Context, packageName: String, snapshot: HookConfigSnapshot): GlassConfig {
        val config = acceptSnapshot(packageName, snapshot.config, snapshot.revision)
        if (snapshots.pendingSave(packageName) != null) refreshExecutor.execute {
            // Recheck on the single writer so a queued older reply cannot overwrite a newer push.
            val latest = snapshots.get(packageName) ?: return@execute
            runCatching { HookConfigSnapshotStore.save(context, packageName, latest) }
                .onSuccess { saved -> if (!saved) {
                    snapshots.saveFailed(packageName, latest)
                    XposedBridge.log("[LiquidTab][ConfigSync] snapshot commit failed")
                } }
                .onFailure {
                    snapshots.saveFailed(packageName, latest)
                    XposedBridge.log("[LiquidTab][ConfigSync] snapshot save failed: $it")
                }
        }
        return config
    }

    /** Back off failed IPC; bootstrap XML is cached separately from confirmed snapshots. */
    @Volatile private var providerFailedAt = 0L
    @Volatile private var fallbackCache: Cached? = null

    /**
     * Process-load gate for the per-app master switch. This is intentionally
     * evaluated before any target-specific method hook is installed: a
     * disabled app must run with its completely native navigation and layout,
     * not merely with the GlassHost hidden after mutations have begun.
     */
    fun isAppEnabledAtProcessLoad(packageName: String): Boolean =
        readThroughLsposed(packageName).enabled

    fun read(context: Context, packageName: String): GlassConfig {
        val canonical = canonicalPackage(packageName)
        if (canonical != packageName) return read(context, canonical)
        TargetAdapterRegistry.forPackage(packageName)?.pushedConfig()?.let { return it }
        if (packageName == QQ_PACKAGE) {
            qqProcessConfig?.let { return it }
            return synchronized(this) {
                qqProcessConfig ?: readCurrent(context, packageName).also { qqProcessConfig = it }
            }
        }
        val now = System.currentTimeMillis()
        cached?.takeIf { it.packageName == packageName && now - it.time < 2_000L }?.let {
            return snapshots.get(packageName)?.config ?: it.config
        }

        val value = readCurrent(context, packageName)
        cached = Cached(packageName, value, now)
        return value
    }

    /** Bypasses the short process-local cache for an already attached glass host. */
    fun readFresh(context: Context, packageName: String): GlassConfig {
        val canonical = canonicalPackage(packageName)
        if (canonical != packageName) return readFresh(context, canonical)
        TargetAdapterRegistry.forPackage(packageName)?.pushedConfig()?.let { return it }
        if (packageName == QQ_PACKAGE) return read(context, packageName)
        val value = readCurrent(context, packageName)
        cached = Cached(packageName, value, System.currentTimeMillis())
        return value
    }

    fun acceptPushedConfig(context: Context, packageName: String, config: GlassConfig, revision: Long): GlassConfig =
        rememberSnapshot(context.applicationContext ?: context, canonicalPackage(packageName),
            HookConfigSnapshot(config, revision))

    private fun acceptSnapshot(packageName: String, config: GlassConfig, revision: Long): GlassConfig {
        val key = canonicalPackage(packageName)
        if (AppCatalog.forPackage(key) == null) return config
        val previous = snapshots.get(key)?.config
        val value = snapshots.accept(key, HookConfigSnapshot(config.normalized(), revision)).config
        // Adapter-owned storage is optional, not a prerequisite for accepting
        // a committed module snapshot. Otherwise most adapters discarded the
        // push here and the next poll/rebind restored an older fallback value.
        TargetAdapterRegistry.forPackage(key)?.acceptPushedConfig(value)
        val snapshot = Cached(key, value, System.currentTimeMillis())
        cached = snapshot
        fallbackCache = snapshot
        providerFailedAt = 0L
        if (previous != value) notifyConfigChanged(key)
        return value
    }

    /**
     * Prefer live module IPC. When the manager cannot start, keep the last confirmed
     * snapshot (including across host restarts) instead of replacing it with old/default XML.
     * XSharedPreferences is only a bootstrap source until a confirmed snapshot exists.
     */
    private fun readCurrent(context: Context, packageName: String): GlassConfig {
        runCatching { ensureConfigSync(context) }
        if (snapshots.get(packageName) == null) {
            HookConfigSnapshotStore.load(context, packageName)?.let { snapshots.accept(packageName, it) }
        }
        val now = System.currentTimeMillis()
        if (AppCatalog.forPackage(packageName) != null &&
            now - providerFailedAt >= PROVIDER_FAILURE_BACKOFF_MS
        ) {
            val viaProvider = readThroughProvider(context, packageName)
            if (viaProvider != null) {
                providerFailedAt = 0L
                return viaProvider
            }
            providerFailedAt = now
            requestConfig(context)
            XposedBridge.log(
                "[OfflineGlass][CfgDiag] provider unavailable for $packageName, " +
                    "keeping confirmed snapshot or trying bootstrap XML",
            )
        }
        return snapshots.fallback(packageName) {
            fallbackCache?.takeIf {
                it.packageName == packageName && now - it.time < PROVIDER_FAILURE_BACKOFF_MS
            }?.let { return@fallback it.config }
            val value = readThroughLsposed(packageName)
            XposedBridge.log(
                "[OfflineGlass][CfgDiag] bootstrap XML for $packageName: blur=${value.blurRadius} " +
                    "liquid=${value.liquidGlassEnabled} enabled=${value.enabled}",
            )
            fallbackCache = Cached(packageName, value, now)
            value
        }
    }

    private fun readThroughProvider(context: Context, packageName: String): GlassConfig? =
        runCatching {
            val bundle = context.contentResolver.call(
                ConfigContract.URI,
                ConfigContract.METHOD_GET,
                packageName,
                null,
            )
            if (bundle == null) {
                XposedBridge.log("[OfflineGlass][CfgDiag] provider call returned null bundle")
                return@runCatching null
            }
            if (bundle.getString(ConfigContract.KEY_PACKAGE) != packageName) {
                XposedBridge.log(
                    "[OfflineGlass][CfgDiag] provider package mismatch: " +
                        bundle.getString(ConfigContract.KEY_PACKAGE),
                )
                return@runCatching null
            }
            val parsed = rememberSnapshot(context, packageName, HookConfigSnapshot(
                GlassConfig.fromBundle(bundle), bundle.getLong(ConfigContract.KEY_REVISION, 0L),
            ))
            XposedBridge.log(
                "[OfflineGlass][CfgDiag] provider read for $packageName: " +
                    "blur=${parsed.blurRadius} enabled=${parsed.enabled} " +
                    "top=${parsed.topGlass.style.value} bottom=${parsed.bottomBarStyle.value}",
            )
            parsed
        }.onFailure {
            XposedBridge.log("[OfflineGlass][CfgDiag] provider call threw: $it")
        }.getOrNull()

    fun reportActive(context: Context, packageName: String) {
        // No extra cross-package wake-up for activity reporting. Config synchronization
        // independently refreshes live IPC and restores host-private confirmed snapshots.
    }

    private fun readThroughLsposed(packageName: String): GlassConfig = runCatching {
        val p = XSharedPreferences(MODULE_PACKAGE, PREF_FILE)
        p.reload()
        val global = readConfig(p, GLOBAL, GlassConfig())
            .copy(
                liquidGlassEnabled = p.getBoolean(ConfigContract.KEY_LIQUID_GLASS_ENABLED, true),
                bottomGradientBlurEnabled = false,
                solidBarEnabled = p.getBoolean(ConfigContract.KEY_SOLID_BAR_ENABLED, false),
                outlineEnabled = p.getBoolean(ConfigContract.KEY_OUTLINE_ENABLED, true),
            )
        val spec = AppCatalog.forPackage(packageName)
        val canonicalPackage = spec?.packageName ?: packageName
        val defaults = global.copy(
            iconOnly = (spec?.defaultIconOnly == true) || global.iconOnly,
            customAccentColor = spec?.defaultAccentColor ?: global.customAccentColor,
        )
        val config = if (p.getBoolean("appcfg_${canonicalPackage}_override", false)) {
            readConfig(p, "appcfg_${canonicalPackage}_", defaults)
        } else {
            defaults
        }
        config.copy(
            enabled = p.getBoolean("app_$canonicalPackage", true),
            blurRadius = global.blurRadius,
            cornerRadiusPercent = 50f,
            cornerSmoothing = global.cornerSmoothing,
            barHeight = global.barHeight,
            lightAlpha = global.lightAlpha,
            darkAlpha = global.darkAlpha,
            darkBarHighlightStrength = global.darkBarHighlightStrength,
            bottomBarStyle = global.bottomBarStyle,
            topGlass = global.topGlass,
            bottomGradientBlurEnabled = false,
        ).normalized()
    }.getOrElse { GlassConfig() }

    private fun readConfig(p: XSharedPreferences, prefix: String, defaults: GlassConfig): GlassConfig = GlassConfig(
        classicNavigation = if (prefix == GLOBAL) p.getBoolean(GLOBAL + ConfigContract.KEY_CLASSIC_NAVIGATION, false) else defaults.classicNavigation,
        enabled = defaults.enabled,
        themeMode = p.getInt(prefix + ConfigContract.KEY_THEME_MODE, defaults.themeMode),
        tabWidth = p.getFloat(prefix + ConfigContract.KEY_TAB_WIDTH, defaults.tabWidth),
        bottomPadding = p.getFloat(prefix + ConfigContract.KEY_BOTTOM_PADDING, defaults.bottomPadding),
        blurRadius = p.getFloat(prefix + ConfigContract.KEY_BLUR_RADIUS, defaults.blurRadius),
        cornerRadiusPercent = p.getFloat(prefix + ConfigContract.KEY_CORNER_RADIUS_PERCENT, defaults.cornerRadiusPercent),
        cornerSmoothing = p.getFloat(prefix + ConfigContract.KEY_CORNER_SMOOTHING, defaults.cornerSmoothing),
        barHeight = p.getFloat(prefix + ConfigContract.KEY_BAR_HEIGHT, defaults.barHeight),
        lightAlpha = p.getFloat(prefix + ConfigContract.KEY_LIGHT_ALPHA, defaults.lightAlpha),
        darkAlpha = p.getFloat(prefix + ConfigContract.KEY_DARK_ALPHA, defaults.darkAlpha),
        darkBarHighlightStrength = p.getFloat(prefix + ConfigContract.KEY_DARK_BAR_HIGHLIGHT_STRENGTH, defaults.darkBarHighlightStrength),
        bottomBarStyle = BottomBarStyle.read(defaults.bottomBarStyle) { key, fallback -> p.getInt(prefix + key, fallback) },
        iconScale = p.getFloat(prefix + ConfigContract.KEY_ICON_SCALE, defaults.iconScale),
        textSize = p.getFloat(prefix + ConfigContract.KEY_TEXT_SIZE, defaults.textSize),
        iconOnly = p.getBoolean(prefix + ConfigContract.KEY_ICON_ONLY, defaults.iconOnly),
        hiddenMask = p.getInt(prefix + ConfigContract.KEY_HIDDEN_MASK, defaults.hiddenMask),
        showPostButton = p.getBoolean(prefix + ConfigContract.KEY_SHOW_POST, defaults.showPostButton),
        customAccentEnabled = p.getBoolean(prefix + ConfigContract.KEY_CUSTOM_ACCENT_ENABLED, defaults.customAccentEnabled),
        customAccentColor = p.getInt(prefix + ConfigContract.KEY_CUSTOM_ACCENT_COLOR, defaults.customAccentColor),
        showChannel = p.getBoolean(prefix + ConfigContract.KEY_SHOW_CHANNEL, defaults.showChannel),
        backdropCapture = p.getBoolean(prefix + ConfigContract.KEY_BACKDROP_CAPTURE, defaults.backdropCapture),
        nativeBlur = p.getBoolean(prefix + ConfigContract.KEY_NATIVE_BLUR, defaults.nativeBlur),
        selectedAccent = p.getBoolean(prefix + ConfigContract.KEY_SELECTED_ACCENT, defaults.selectedAccent),
        liquidGlassEnabled = defaults.liquidGlassEnabled,
        bottomGradientBlurEnabled = defaults.bottomGradientBlurEnabled,
        solidBarEnabled = defaults.solidBarEnabled,
        outlineEnabled = defaults.outlineEnabled,
        topGlass = TopGlassConfig.read(
            { k, d -> p.getInt(prefix + k, d) }),
        pageHooks = PageHookConfig.read({ k, d -> p.getBoolean(prefix + k, d) }, defaults.pageHooks),
        searchBlur = SearchBlurConfig.read({ k, d -> p.getInt(prefix + k, d) }, defaults.searchBlur),
    ).normalized()

    private const val MODULE_PACKAGE = ConfigContract.MODULE_PACKAGE
    private const val QQ_PACKAGE = "com.tencent.mobileqq"
    private const val PREF_FILE = "offline_glass"
    private const val GLOBAL = "glass_"
    private const val PROVIDER_FAILURE_BACKOFF_MS = 5_000L
}
