"""Build the app-local LiquidBottomTabs source overlay; upstream stays untouched."""
from pathlib import Path
import hashlib
import io
import json
import zipfile

ROOT = Path(__file__).resolve().parents[2]
MODULE = ROOT / "tools/cainiao-standalone/liquidbottomtabs"
SOURCE = Path("C:/IDE/Android/liquidglass_sketch/liquidglass")
AAR = SOURCE / "build/outputs/aar/liquidglass-debug.aar"
WORK = ROOT / "build/cainiao-standalone"
PREFIX = "com/zeaze/tianyinwallpaper/catalog/components/"
records = []
for name in ["LiquidBottomTabs.kt", "LiquidBottomTab.kt"]:
    original = (SOURCE / "src/main/java" / PREFIX / name).read_bytes()
    text = original.decode("utf-8-sig").replace("\r\n", "\n")
    if name == "LiquidBottomTabs.kt":
        target = ".graphicsLayer(colorFilter = ColorFilter.tint(style.accentColor))"
        assert text.count(target) == 2
        text = text.replace(target, "// Native artwork already carries its selected colours.")
        # The removed modifier was followed by the Row argument separator.
        text = text.replace("// Native artwork already carries its selected colours.,", ", // Keep original app colours in the selected reference.")
    dest = MODULE / "src/main/java" / PREFIX / name
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_text(text, encoding="utf-8")
    records.append(dict(file=name, baseline_sha256=hashlib.sha256(original).hexdigest(),
                        merged_sha256=hashlib.sha256(dest.read_bytes()).hexdigest(),
                        change="remove selected-reference monochrome tint only" if name == "LiquidBottomTabs.kt" else "namespace and source unchanged"))
with zipfile.ZipFile(AAR) as aar, zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as source, zipfile.ZipFile(WORK / "liquidglass-native-tabs.jar", "w") as output:
    removed = []
    for info in source.infolist():
        if any(info.filename.startswith(PREFIX + part) for part in ("LiquidBottomTabsKt", "LiquidBottomTabKt")):
            removed.append(info.filename)
        else:
            output.writestr(info, source.read(info))
    assert removed
(MODULE / "native-tabs-changes.json").write_text(json.dumps(dict(source_aar=str(AAR),
    source_aar_sha256=hashlib.sha256(AAR.read_bytes()).hexdigest(), files=records,
    removed_classes=removed), indent=2), encoding="utf-8")
print("Prepared native-colour LiquidBottomTabs source overlay")
