"""Verify package identity, target scopes and bytecode isolation of split Debug APKs."""
import argparse
from pathlib import Path
import subprocess
from zipfile import ZipFile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--aapt2', required=True)
args = parser.parse_args()
root = Path(__file__).resolve().parents[1]
for flavor, package, target, adapter in [
    ('bilibili', 'io.github.liquidtab.bilibili', 'tv.danmaku.bili', 'BilibiliAdapter'),
    ('netease', 'io.github.liquidtab.netease', 'com.netease.cloudmusic', 'NeteaseAdapter'),
]:
    apk = root / f'app/build/outputs/apk/{flavor}/debug/app-{flavor}-debug.apk'
    other = 'netease' if flavor == 'bilibili' else 'bilibili'
    with ZipFile(apk) as archive:
        for scope in ['assets/xposed_scope', 'META-INF/xposed/scope.list']:
            assert archive.read(scope).decode().split() == [target], (flavor, scope)
        dex = b''.join(archive.read(n) for n in archive.namelist() if n.endswith('.dex'))
        assert f'Lio/github/offlineglass/hook/adapters/{flavor}/{adapter};'.encode() in dex
        assert f'Lio/github/offlineglass/hook/adapters/{other}/'.encode() not in dex
        assert (b'Lcom/lladlam/melox/' in dex) == (flavor == 'netease')
        if flavor == 'bilibili':
            assert not any('melox' in n.lower() for n in archive.namelist())
    badging = subprocess.check_output([args.aapt2, 'dump', 'badging', str(apk)], encoding='utf-8')
    assert f"package: name='{package}'" in badging
    assert "versionCode='310'" in badging
    manifest = subprocess.check_output(
        [args.aapt2, 'dump', 'xmltree', '--file', 'AndroidManifest.xml', str(apk)], encoding='utf-8')
    assert package + '.settings' in manifest
    assert package + '.permission.CONFIG_SYNC' in manifest
    resources = subprocess.check_output([args.aapt2, 'dump', 'resources', str(apk)], encoding='utf-8')
    scope_array = resources.split('array/xposedscope', 1)[1].split('resource ', 1)[0]
    assert 'size=1' in scope_array and target in scope_array
    print(f'PASS: {flavor} identity, authority, permissions, scopes, adapter/MeloX isolation')
