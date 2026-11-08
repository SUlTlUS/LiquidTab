"""Snapshot the real LiquidTab component into the isolated embedding build."""
from pathlib import Path
import hashlib
import json
import subprocess

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "tools/cainiao-standalone/component/src/main/java"
BASE = ROOT / "common/src/main/java"
records = []

def emit(path, text):
    dest = OUT / path
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_text(text, encoding="utf-8")

def source(path, historical=False):
    rel = "io/github/offlineglass/" + path
    data = subprocess.check_output(["git", "show", "HEAD:app/src/main/java/"+rel], cwd=ROOT) if historical else (BASE / rel).read_bytes()
    records.append(dict(path=rel, historical=historical, sha256=hashlib.sha256(data).hexdigest()))
    return data.decode("utf-8-sig").replace("\r\n", "\n")

for path in ["hook/GlassHostLayout.kt", "hook/NavigationFinder.kt", "hook/adapters/OpticalSurfaceRenderQueue.kt",
             "config/GlassConfig.kt", "config/ConfigContract.kt", "targets/AppCatalog.kt", "rendering/NativeBackdropBlur.kt"]:
    text = source(path)
    if path == "hook/GlassHostLayout.kt":
        text = text.replace("import de.robv.android.xposed.XC_MethodHook", "")
        text = text.replace("import de.robv.android.xposed.XposedHelpers", "import io.github.liquidtab.cainiao.DirectReflect as XposedHelpers")
        text = text.replace("import de.robv.android.xposed.XposedBridge", "import io.github.liquidtab.cainiao.ComponentLog as XposedBridge")
        text = text.replace("        registerConfigSyncBroadcast()", "        // Embedded component: configuration is local; no module broadcasts.")
    if path == "config/ConfigContract.kt":
        text = text.replace("io.github.offlineglass.BuildConfig.APPLICATION_ID", '"com.cainiao.wireless"')
    emit("io/github/offlineglass/" + path, text)

text = source("hook/adapters/TargetAdapter.kt")
text = text.replace("import de.robv.android.xposed.callbacks.XC_LoadPackage", "")
text = text.replace("package io.github.offlineglass.hook.adapters", "package io.github.offlineglass.hook.adapters\nimport io.github.offlineglass.hook.adapters.cainiao.CainiaoAdapter", 1)
text = text.replace("private val custom = AppAdaptation.adapters.associateBy(TargetAdapter::key)", "private val custom = listOf(CainiaoAdapter).associateBy(TargetAdapter::key)")
text = text.replace("    fun installHooks(lpparam: XC_LoadPackage.LoadPackageParam, spec: TargetSpec) = Unit", "")
emit("io/github/offlineglass/hook/adapters/TargetAdapter.kt", text)

for file in ["CainiaoAdapter.kt", "CainiaoArtworkCapture.kt", "CainiaoFrameCopyScheduler.kt", "CainiaoNavigationState.kt", "TargetSpec.kt"]:
    text = source("hook/adapters/cainiao/" + file, historical=True)
    text = text.replace("import de.robv.android.xposed.XposedHelpers", "import io.github.liquidtab.cainiao.DirectReflect as XposedHelpers")
    emit("io/github/offlineglass/hook/adapters/cainiao/" + file, text)

installer = source("hook/GlassInstaller.kt")
geometry = installer[installer.index("private const val COOLAPK_REFERENCE_SCREEN_HEIGHT_PX"):installer.index("object GlassInstaller")]
emit("io/github/offlineglass/hook/ComponentGeometry.kt", """package io.github.offlineglass.hook
import android.view.View
import io.github.offlineglass.config.GlassConfig
import io.github.offlineglass.hook.adapters.TargetAdapterRegistry
import kotlin.math.min
import kotlin.math.roundToInt
""" + geometry)
(OUT.parent.parent.parent / "component-provenance.json").write_text(json.dumps(records, indent=2), encoding="utf-8")
print("Prepared real component: shared renderer + dedicated Cainiao adapter")
