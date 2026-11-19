"""Package and verify standalone MX Player APK with embedded MeloX glass bottom bar."""
import argparse
import hashlib
import io
import json
import re
import shutil
import struct
import zipfile
from pathlib import Path

from patch_dex import patch_classes7

ROOT = Path(__file__).resolve().parents[2]
WORK = ROOT / "build/mxplayer-standalone"
COMPONENT_APK = ROOT / "tools/mxplayer-standalone/component/build/outputs/apk/release/MxPlayerLiquidTabs-release-unsigned.apk"
COMPONENT_MAPPING = ROOT / "tools/mxplayer-standalone/component/build/outputs/mapping/release/mapping.txt"
ORIGINAL_APK = WORK / "original.apk"
RES_ASSET_PATH = "assets/liquidtab/mxplayer-res.apk"
EXPECTED_SIGNER_SHA256 = "c18894c788ecf87e43e37ad72b5d63786862661e85ac9ec4362a6635b2b5c8e9"


def is_signature(name: str) -> bool:
    return bool(re.fullmatch(r"META-INF/[^/]+\.(SF|RSA|DSA|EC|MF)", name, re.I))


def dex_classes(data: bytes) -> set[bytes]:
    strings_count, strings = struct.unpack_from("<II", data, 56)
    types_count, types = struct.unpack_from("<II", data, 64)
    count, definitions = struct.unpack_from("<II", data, 96)
    result: set[bytes] = set()
    for index in range(count):
        type_index = struct.unpack_from("<I", data, definitions + index * 32)[0]
        assert type_index < types_count
        string_index = struct.unpack_from("<I", data, types + type_index * 4)[0]
        assert string_index < strings_count
        start = struct.unpack_from("<I", data, strings + string_index * 4)[0]
        while data[start] & 128:
            start += 1
        start += 1
        result.add(data[start:data.index(0, start)])
    return result


def inspect_component() -> tuple[list[bytes], set[bytes], list[tuple[str, bytes]]]:
    assert COMPONENT_APK.is_file(), f"Missing component APK: {COMPONENT_APK}"
    with zipfile.ZipFile(COMPONENT_APK) as built:
        dex_names = sorted(n for n in built.namelist() if re.fullmatch(r"classes\d*\.dex", n))
        assert dex_names, "Component APK has no classes*.dex"
        component_dexes = [built.read(n) for n in dex_names]
        embedded_classes: set[bytes] = set()
        for data in component_dexes:
            embedded_classes.update(dex_classes(data))
        sos = [
            (n, built.read(n))
            for n in built.namelist()
            if n.startswith("lib/arm64-v8a/") and n.endswith(".so")
        ]
    return component_dexes, embedded_classes, sos


def check_collisions() -> set[bytes]:
    _, embedded_classes, _ = inspect_component()
    collisions: set[bytes] = set()
    with zipfile.ZipFile(ORIGINAL_APK) as orig:
        for name in orig.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
                collisions.update(embedded_classes & dex_classes(orig.read(name)))
    return collisions


def package() -> Path:
    WORK.mkdir(parents=True, exist_ok=True)
    assert ORIGINAL_APK.is_file(), f"Missing {ORIGINAL_APK}"
    collisions = check_collisions()
    assert not collisions, f"DEX class collisions with host APK: {sorted(c.decode() for c in collisions)[:20]}"

    with zipfile.ZipFile(ORIGINAL_APK) as orig:
        orig_names = set(orig.namelist())
        assert "classes10.dex" not in orig_names, "Unexpected classes10.dex in original APK"
        raw_classes7 = orig.read("classes7.dex")

    patched_classes7 = patch_classes7(raw_classes7)
    (WORK / "classes7.dex").write_bytes(patched_classes7)

    component_dexes, _, component_sos = inspect_component()
    assert len(component_dexes) == 1, f"Expected single R8 dex in component, found {len(component_dexes)}"
    (WORK / "classes10.dex").write_bytes(component_dexes[0])

    with zipfile.ZipFile(COMPONENT_APK) as built, zipfile.ZipFile(WORK / "mxplayer-res.apk", "w") as res_apk:
        services = []
        shaders = []
        for info in built.infolist():
            if info.filename in ("AndroidManifest.xml", "resources.arsc") or info.filename.startswith(("res/", "assets/shaders/")):
                # Keep resources.arsc uncompressed if stored in component APK for fast mmap/ResourcesLoader.
                compress = zipfile.ZIP_STORED if info.filename == "resources.arsc" else zipfile.ZIP_DEFLATED
                info_copy = zipfile.ZipInfo(info.filename, date_time=info.date_time)
                data = built.read(info)
                res_apk.writestr(info_copy, data, compress_type=compress)
                if info.filename.startswith("assets/shaders/"):
                    shaders.append((info.filename, data))
            elif info.filename.startswith("META-INF/services/"):
                services.append((info.filename, built.read(info)))
        assert shaders, "Expected AGSL shader assets in component APK"

    unsigned = WORK / "unsigned.apk"
    shutil.copyfile(ORIGINAL_APK, unsigned)
    with zipfile.ZipFile(unsigned, "a") as out:
        existing_names = set(out.namelist())
        out.filelist[:] = [
            i for i in out.filelist
            if not is_signature(i.filename) and i.filename != "classes7.dex"
        ]
        out.NameToInfo = {i.filename: i for i in out.filelist}
        out.write(WORK / "classes7.dex", "classes7.dex", compress_type=zipfile.ZIP_DEFLATED)
        out.write(WORK / "classes10.dex", "classes10.dex", compress_type=zipfile.ZIP_DEFLATED)
        out.write(WORK / "mxplayer-res.apk", RES_ASSET_PATH, compress_type=zipfile.ZIP_STORED)
        for sh_name, sh_bytes in shaders:
            assert sh_name not in existing_names, f"Shader asset collision: {sh_name}"
            out.writestr(sh_name, sh_bytes, compress_type=zipfile.ZIP_DEFLATED)
        for svc_name, svc_bytes in services:
            assert svc_name not in existing_names, f"Service file collision: {svc_name}"
            out.writestr(svc_name, svc_bytes, compress_type=zipfile.ZIP_DEFLATED)
        added_sos = []
        for so_name, so_bytes in component_sos:
            if so_name not in existing_names:
                out.writestr(so_name, so_bytes, compress_type=zipfile.ZIP_DEFLATED)
                added_sos.append(so_name)
    print(f"Packaged unsigned APK: {unsigned} (services={len(services)}, added_sos={added_sos})")
    return unsigned


def verify(apk_path: Path) -> None:
    with zipfile.ZipFile(ORIGINAL_APK) as orig, zipfile.ZipFile(apk_path) as final:
        assert final.testzip() is None, "ZIP CRC verification failed"
        names = final.namelist()
        assert len(names) == len(set(names)), "Duplicate ZIP entries"
        kept = [n for n in orig.namelist() if not is_signature(n)]
        added = {n for n in set(names) - set(orig.namelist()) if not is_signature(n)}
        assert "classes10.dex" in added and RES_ASSET_PATH in added, added

        changed = [
            n for n in kept
            if hashlib.sha256(orig.read(n)).digest() != hashlib.sha256(final.read(n)).digest()
        ]
        assert changed == ["classes7.dex"], f"Unexpected changed entries: {changed}"

        # Byte-identical manifest, resources.arsc, and pre-existing native libs guaranteed by changed == ['classes7.dex']
        dex7 = final.read("classes7.dex")
        dex10 = final.read("classes10.dex")
        assert b"Lio/github/liquidtab/mxplayer/BottomGlass;" in dex7
        assert b"Lio/github/liquidtab/mxplayer/BottomGlass;" in dex10
        assert b"de/robv/android/xposed" not in dex10

        embedded = dex_classes(dex10)
        collisions: set[bytes] = set()
        for n in kept:
            if re.fullmatch(r"classes\d*\.dex", n):
                collisions.update(embedded & dex_classes(final.read(n)))
        assert not collisions, f"DEX collisions: {collisions}"

        with zipfile.ZipFile(COMPONENT_APK) as built, zipfile.ZipFile(io.BytesIO(final.read(RES_ASSET_PATH))) as res_apk:
            assert res_apk.testzip() is None
            expected_shaders = sorted(n for n in built.namelist() if n.startswith("assets/shaders/"))
            assert expected_shaders and all(
                n in res_apk.namelist() and built.read(n) == res_apk.read(n) and n in names and final.read(n) == built.read(n)
                for n in expected_shaders
            ), "Missing or mismatched shader assets"
            table = res_apk.read("resources.arsc")
            offset = struct.unpack_from("<H", table, 2)[0]
            packages = []
            while offset < len(table):
                chunk_type, _, size = struct.unpack_from("<HHI", table, offset)
                assert size > 0
                if chunk_type == 0x0200:
                    packages.append(struct.unpack_from("<I", table, offset + 8)[0])
                offset += size
            assert packages == [0x7E], f"Unexpected resource package IDs: {packages}"

        mapping = COMPONENT_MAPPING.read_text(encoding="utf-8")
        for req in [
            "io.github.liquidtab.mxplayer.BottomGlass",
            "io.github.offlineglass.hook.adapters.mxplayer.MxPlayerMeloXHost",
            "io.github.offlineglass.hook.Sketch27TabBarKt",
        ]:
            matches = re.findall(r"^" + re.escape(req) + r"(?:\$[^ ]*)? -> ([^:]+):$", mapping, re.M)
            assert matches, f"Missing from mapping: {req}"
            assert any(("L" + m.replace(".", "/") + ";").encode() in embedded for m in matches), req

        report = {
            "apk": str(apk_path),
            "sha256": hashlib.sha256(apk_path.read_bytes()).hexdigest(),
            "bytes": apk_path.stat().st_size,
            "original_bytes": ORIGINAL_APK.stat().st_size,
            "preserved_members": len(kept) - 1,
            "changed_members": changed,
            "added_members": sorted(added),
            "embedded_classes": len(embedded),
            "class_collisions": 0,
            "device_verification": "not performed: no ADB device attached",
        }
        (WORK / "verification.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
        print(json.dumps(report, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("check-collisions")
    sub.add_parser("package")
    v = sub.add_parser("verify")
    v.add_argument("path")
    args = parser.parse_args()
    if args.cmd == "check-collisions":
        cols = check_collisions()
        print("collisions:", len(cols), sorted(c.decode() for c in cols)[:20])
    elif args.cmd == "package":
        package()
    elif args.cmd == "verify":
        verify(Path(args.path))
