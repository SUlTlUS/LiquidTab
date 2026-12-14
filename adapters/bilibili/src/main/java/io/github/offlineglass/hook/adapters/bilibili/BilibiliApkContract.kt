package io.github.offlineglass.hook.adapters.bilibili

import android.content.Context
import android.content.res.Resources
import android.view.View
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Raw DEX identities verified against 9.16.1 and 9.17.0; resource IDs are not stable. */
internal object BilibiliApkContract {
    private val idResources = WeakHashMap<Resources, MutableMap<String, Int>>()
    private val resources = WeakHashMap<Resources, MutableMap<String, Int>>()

    // Package identity scopes the adapter; each feature resolves its own live DEX/view contract.
    fun isTarget(context: Context) = context.packageName == "tv.danmaku.bili"

    @Synchronized
    fun resource(context: Context, name: String, type: String = "id"): Int {
        val res = context.resources
        if (type == "id") {
            return idResources.getOrPut(res) { mutableMapOf() }.getOrPut(name) {
                res.getIdentifier(name, "id", "tv.danmaku.bili")
            }
        }
        return resources.getOrPut(res) { mutableMapOf() }.getOrPut("$type/$name") {
            res.getIdentifier(name, type, "tv.danmaku.bili")
        }
    }

    fun resolveClass(loader: ClassLoader, names: List<String>, matches: (Class<*>) -> Boolean): Class<*> =
        names.firstNotNullOfOrNull { name ->
            runCatching { XposedHelpers.findClass(name, loader) }.getOrNull()?.takeIf(matches)
        } ?: error("Unsupported Bilibili DEX contract: $names")

    fun backgroundDraw(loader: ClassLoader): Method = listOf(
        Triple("androidx.compose.foundation.p", "e", "V0.P"),
        Triple("androidx.compose.foundation.o", "j", "V0.T"),
    ).firstNotNullOfOrNull { (owner, method, scope) ->
        runCatching {
            XposedHelpers.findClass(owner, loader).getDeclaredMethod(method, XposedHelpers.findClass(scope, loader))
        }.getOrNull()?.takeIf { it.returnType == Void.TYPE }
    } ?: error("Unsupported Bilibili Compose background draw contract")
}

internal fun View.biliId(name: String): Int =
    BilibiliApkContract.resource(context, name).takeIf { it != 0 } ?: View.NO_ID
