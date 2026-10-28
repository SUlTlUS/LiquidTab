"""Preserve all original APK members except the patched activity dex and signatures."""
import argparse
import hashlib
import json
import re
import shutil
import struct
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / "build/cainiao-standalone"
ACTIVITY = WORK / "decoded/smali_classes15/com/cainiao/wireless/homepage/view/activity/HomePageActivity.smali"
HOOK = """
.method protected onPostResume()V
    .locals 0
    invoke-super {p0}, Lcom/cainiao/wireless/mvp/activities/base/BaseFragmentActivity;->onPostResume()V
    invoke-static {p0}, Lio/github/liquidtab/cainiao/BottomGlass;->attach(Landroid/app/Activity;)V
    return-void
.end method
"""

def patch():
    text = ACTIVITY.read_text(encoding="utf-8")
    if "Lio/github/liquidtab/cainiao/BottomGlass;->attach" in text:
        print("Lifecycle entry already patched")
        return
    assert "onPostResume()V" not in text, "Existing override requires manual review"
    assert ".method public native onCreate(Landroid/os/Bundle;)V" in text
    with ACTIVITY.open("a", encoding="utf-8", newline="\n") as handle:
        handle.write(HOOK)
    print("Added post-resume entry; native lifecycle methods preserved")

def signature(name):
    return bool(re.fullmatch(r"META-INF/[^/]+\.(SF|RSA|DSA|EC|MF)", name, re.I))

def read_original(archive, info):
    if isinstance(info, str):
        info = archive.getinfo(info)
    # The supplied APK deliberately aliases entries inside this stored nested APK.
    # Its complete payload is within the file and passes zipfile's CRC check.
    # Permit this one known overlapping member; retain all other ZIP checks.
    if info.filename == "cxapk.apk":
        assert info.compress_type == zipfile.ZIP_STORED
        assert info.header_offset + info.compress_size < (WORK / "original.apk").stat().st_size
        info._end_offset = None
    return archive.read(info)

def package(liquidbottomtabs=False):
    shutil.copyfile(WORK / "original.apk", WORK / "unsigned.apk")
    with zipfile.ZipFile(WORK / "unsigned.apk", "a") as output:
        assert "classes16.dex" not in output.namelist()
        # Keep the original local records and shared nested-APK payload in place.
        # Rewrite only the central directory and append the two changed DEX files.
        output.filelist[:] = [i for i in output.filelist if not signature(i.filename) and i.filename != "classes15.dex"]
        output.NameToInfo = {i.filename: i for i in output.filelist}
        output.write(WORK / "classes15.dex", "classes15.dex", compress_type=zipfile.ZIP_DEFLATED)
        output.write(WORK / "dex/classes.dex", "classes16.dex", compress_type=zipfile.ZIP_DEFLATED)
        if liquidbottomtabs:
            source = ROOT / "tools/cainiao-standalone/liquidbottomtabs/build/outputs/apk/release/CainiaoLiquidBottomTabs-release-unsigned.apk"
            with zipfile.ZipFile(source) as built, zipfile.ZipFile(WORK / "liquidbottomtabs-res.apk", "w") as resources:
                assert [n for n in built.namelist() if re.fullmatch(r"classes\d*\.dex", n)] == ["classes.dex"]
                for info in built.infolist():
                    if info.filename == "AndroidManifest.xml" or info.filename == "resources.arsc" or info.filename.startswith("res/"):
                        resources.writestr(info, built.read(info))
                    elif info.filename.startswith("lib/") and info.filename.endswith(".so"):
                        abi = info.filename.split("/")[1]
                        if not any(n.startswith(f"lib/{abi}/") for n in output.namelist()): continue
                        assert info.filename not in output.namelist(), info.filename
                        output.writestr(info.filename, built.read(info), compress_type=zipfile.ZIP_DEFLATED)
            output.write(WORK / "liquidbottomtabs-res.apk", "assets/liquidtab/liquidbottomtabs-res.apk", compress_type=zipfile.ZIP_DEFLATED)
    print("Packed compact unsigned.apk")

def copy_v1(path):
    shutil.copyfile(WORK / "unsigned.apk", WORK / "compact-v1.apk")
    with zipfile.ZipFile(path) as donor, zipfile.ZipFile(WORK / "compact-v1.apk", "a") as compact:
        for name in donor.namelist():
            if signature(name):
                compact.writestr(name, donor.read(name), compress_type=zipfile.ZIP_DEFLATED)
    print("Copied SDK-generated v1 signatures to shared-payload APK")

def dex_classes(data):
    strings_count, strings = struct.unpack_from("<II", data, 56)
    types_count, types = struct.unpack_from("<II", data, 64)
    count, definitions = struct.unpack_from("<II", data, 96)
    result = set()
    for index in range(count):
        type_index = struct.unpack_from("<I", data, definitions + index * 32)[0]
        assert type_index < types_count
        string_index = struct.unpack_from("<I", data, types + type_index * 4)[0]
        assert string_index < strings_count
        start = struct.unpack_from("<I", data, strings + string_index * 4)[0]
        while data[start] & 128: start += 1
        start += 1
        result.add(data[start:data.index(0, start)])
    return result

def verify(path):
    with zipfile.ZipFile(WORK / "original.apk") as original, zipfile.ZipFile(path) as final:
        assert len(final.namelist()) == len(set(final.namelist())), "Duplicate ZIP entry names"
        kept = [n for n in original.namelist() if not signature(n)]
        added = set(final.namelist()) - set(original.namelist())
        liquidbottomtabs = "assets/liquidtab/liquidbottomtabs-res.apk" in added
        expected_added = {"classes16.dex"}
        if liquidbottomtabs:
            expected_added.add("assets/liquidtab/liquidbottomtabs-res.apk")
            with zipfile.ZipFile(ROOT / "tools/cainiao-standalone/liquidbottomtabs/build/outputs/apk/release/CainiaoLiquidBottomTabs-release-unsigned.apk") as component_apk:
                for n in component_apk.namelist():
                    if n.startswith("lib/") and n.endswith(".so") and any(p.startswith(f"lib/{n.split('/')[1]}/") for p in original.namelist()):
                        expected_added.add(n)
                        assert component_apk.read(n) == final.read(n)
        assert {n for n in added if not signature(n)} == expected_added, added
        changed = [n for n in kept if hashlib.sha256(read_original(original, n)).digest() != hashlib.sha256(read_original(final, n)).digest()]
        assert changed == ["classes15.dex"], changed
        dex = final.read("classes16.dex")
        assert b"Lio/github/liquidtab/cainiao/BottomGlass;" in dex
        assert b"de/robv/android/xposed" not in dex
        assert b"Lio/github/liquidtab/cainiao/BottomGlass;" in final.read("classes15.dex")
        embedded_classes = dex_classes(dex)
        collisions = set()
        for name in kept:
            if re.fullmatch(r"classes\d*\.dex", name):
                collisions.update(embedded_classes.intersection(dex_classes(final.read(name))))
            if name != "classes15.dex":
                assert original.getinfo(name).header_offset == final.getinfo(name).header_offset, name
        assert not collisions, collisions
        assert Path(path).stat().st_size < (WORK / "original.apk").stat().st_size + 5_000_000
        component = "liquidbottomtabs" if liquidbottomtabs else "component"
        mapping = (ROOT / f"tools/cainiao-standalone/{component}/build/outputs/mapping/release/mapping.txt").read_text(encoding="utf-8")
        required_classes = ["io.github.offlineglass.hook.GlassHostLayout", "io.github.offlineglass.hook.adapters.cainiao.CainiaoAdapter",
                            "io.github.offlineglass.hook.adapters.cainiao.CainiaoArtworkCapture"]
        if liquidbottomtabs:
            required_classes = ["com.zeaze.tianyinwallpaper.catalog.components.LiquidBottomTabsKt", "io.github.liquidtab.cainiao.TabsHost",
                                "io.github.liquidtab.cainiao.CainiaoArtworkCapture"]
            assert "io.github.offlineglass.hook.GlassHostLayout -> " not in mapping
            import io
            with zipfile.ZipFile(io.BytesIO(final.read("assets/liquidtab/liquidbottomtabs-res.apk"))) as resource_apk:
                assert resource_apk.testzip() is None
                table = resource_apk.read("resources.arsc")
                offset = struct.unpack_from("<H", table, 2)[0]
                packages = []
                while offset < len(table):
                    chunk_type, _, size = struct.unpack_from("<HHI", table, offset)
                    assert size > 0
                    if chunk_type == 0x0200: packages.append(struct.unpack_from("<I", table, offset + 8)[0])
                    offset += size
                assert packages == [0x7e], packages
        for required in required_classes:
            matches = re.findall(r"^" + re.escape(required) + r"(?:\$[^ ]*)? -> ([^:]+):$", mapping, re.M)
            assert any(("L" + name.replace(".", "/") + ";").encode() in embedded_classes for name in matches), required
        report = dict(apk=str(path), sha256=hashlib.sha256(Path(path).read_bytes()).hexdigest(),
                      preserved_members=len(kept)-1, changed_members=changed, added_dex="classes16.dex",
                      manifest_resources_native_libraries="byte-identical", external_module_required=False,
                      bytes=Path(path).stat().st_size, original_bytes=(WORK / "original.apk").stat().st_size,
                      renderer="LiquidBottomTabs" if liquidbottomtabs else "LiquidTab GlassHostLayout + dedicated Cainiao adapter",
                      embedded_classes=len(embedded_classes), class_collisions=0,
                      original_zip_offsets_and_native_alignment="preserved",
                      device_verification="not performed: ADB device offline")
        (WORK / "verification.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
        print(json.dumps(report, indent=2))

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["patch", "package", "copy-v1", "verify"])
    parser.add_argument("path", nargs="?")
    parser.add_argument("--liquidbottomtabs", action="store_true")
    args = parser.parse_args()
    if args.mode == "patch": patch()
    elif args.mode == "package": package(args.liquidbottomtabs)
    elif args.mode == "copy-v1": copy_v1(args.path)
    else: verify(args.path)
