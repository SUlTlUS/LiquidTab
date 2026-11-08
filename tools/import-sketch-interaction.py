"""Copy the operator's local Sketch interaction sources without changing any bytes."""
import hashlib
import json
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1]
check = "--check" in sys.argv
source = Path("C:/IDE/Android/liquidglass_sketch/liquidglass/src/main/java")
vendor = root / "third_party/liquidglass-sketch-interaction/src/main/kotlin"
package = "com/zeaze/tianyinwallpaper/catalog/"
files = [package + "utils/InteractiveHighlight.kt", package + "utils/DragGestureInspector.kt",
         package + "components/LiquidGlassStyles.kt"]
records = []
for relative in files:
    data = (source / relative).read_bytes()
    target = vendor / relative
    if check:
        assert target.read_bytes() == data, f"Source changed: {target}"
    else:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)
    records.append({"source": str(source / relative), "target": str(target.relative_to(root)),
                    "sha256": hashlib.sha256(data).hexdigest()})

core = (source / (package + "components/LiquidButtonCore.kt")).read_bytes()
start = core.index(b"                        val width = size.width")
end = core.index(b"                    }\r\n                } else null,", start) if b"\r\n" in core else core.index(b"                    }\n                } else null,", start)
body = core[start:end]
header = b'''package io.github.offlineglass.rendering

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.lerp
import com.zeaze.tianyinwallpaper.catalog.components.LiquidButtonStyle
import com.zeaze.tianyinwallpaper.catalog.utils.InteractiveHighlight
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh

// Only the signature/imports are native bridge code. The body is copied byte-for-byte.
internal fun GraphicsLayerScope.applyOriginalSketchButtonMotion(
    interactiveHighlight: InteractiveHighlight,
    style: LiquidButtonStyle = LiquidButtonStyle.Default,
) {
'''
target = root / "common/src/main/java/io/github/offlineglass/rendering/OriginalSketchButtonMotion.kt"
if check:
    assert target.read_bytes() == header + body + b"}\n", "Original layerBlock body changed"
else:
    target.write_bytes(header + body + b"}\n")
records.append({"source": str(source / (package + "components/LiquidButtonCore.kt")),
                "target": str(target.relative_to(root)), "body_sha256": hashlib.sha256(body).hexdigest()})
manifest = root / "third_party/liquidglass-sketch-interaction/provenance.json"
if check:
    assert json.loads(manifest.read_text(encoding="utf-8")) == records, "Provenance changed"
    print("PASS: 3 source files and LiquidButtonCore layerBlock body are byte-identical to the local original.")
else:
    manifest.write_text(json.dumps(records, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print("Copied 3 unchanged source files and the unchanged LiquidButtonCore layerBlock body.")
