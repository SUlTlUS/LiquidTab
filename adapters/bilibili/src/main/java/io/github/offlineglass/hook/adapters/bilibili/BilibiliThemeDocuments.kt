package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import android.content.Intent
import android.net.Uri
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import java.util.WeakHashMap

/** The system picker owns file access; no storage permissions or host file paths are needed. */
internal object BilibiliThemeDocuments {
    private const val REQUEST_IMPORT = 0x6C31
    private const val REQUEST_EXPORT = 0x6C32
    private data class Pending(val code: Int, val receive: (Uri) -> Unit)
    private val pending = WeakHashMap<Activity, Pending>()
    private val hooked = HashSet<Class<*>>()

    fun importFile(activity: Activity, receive: (Uri) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        open(activity, REQUEST_IMPORT, intent, receive)
    }

    fun exportFile(activity: Activity, name: String, receive: (Uri) -> Unit) {
        val safe = name.replace(Regex("[^\\p{L}\\p{N}_. -]"), "_").take(64).ifBlank { "LiquidTab-skin" }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "$safe.zip")
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        open(activity, REQUEST_EXPORT, intent, receive)
    }

    private fun open(activity: Activity, code: Int, intent: Intent, receive: (Uri) -> Unit) {
        require(pending[activity] == null) { "已有文件操作正在进行" }
        val type = generateSequence(activity.javaClass as Class<*>?) { it.superclass }
            .firstOrNull { clazz ->
                clazz.declaredMethods.any { method ->
                    method.name == "onActivityResult" && method.parameterTypes.contentEquals(
                        arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java))
                }
            } ?: Activity::class.java
        if (hooked.add(type)) {
            runCatching {
                XposedBridge.hookAllMethods(type, "onActivityResult", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val owner = param.thisObject as? Activity ?: return
                        val request = param.args.getOrNull(0) as? Int ?: return
                        val pendingRequest = pending[owner]?.takeIf { it.code == request } ?: return
                        pending.remove(owner)
                        if ((param.args.getOrNull(1) as? Int) != Activity.RESULT_OK) return
                        val uri = (param.args.getOrNull(2) as? Intent)?.data ?: return
                        pendingRequest.receive(uri)
                    }
                })
            }.onFailure { hooked.remove(type); throw it }
        }
        pending[activity] = Pending(code, receive)
        try {
            activity.startActivityForResult(intent, code)
        } catch (failure: Exception) {
            pending.remove(activity)
            throw failure
        }
    }

    fun cancel(activity: Activity) { pending.remove(activity) }
}
