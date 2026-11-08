"""Verify package identity, target scopes and bytecode isolation of split APKs."""
import argparse
import struct
from pathlib import Path
import subprocess
from zipfile import ZipFile
from adapter_metadata import load_adapters, load_builds

root = Path(__file__).resolve().parents[1]
adapters = load_adapters(root)
builds = load_builds(root)

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--aapt2', required=True)
parser.add_argument('--flavor', choices=sorted(builds), action='append',
                    help='Verify only selected flavors; defaults to all adapters.')
parser.add_argument('--apk', type=Path, help='Verify a specific signed APK with exactly one --flavor.')
args = parser.parse_args()
if args.apk and (not args.flavor or len(args.flavor) != 1):
    parser.error('--apk requires exactly one --flavor')

def defined_classes(data):
    u32 = lambda offset: struct.unpack_from('<I', data, offset)[0]
    strings, types, count, classes = (u32(offset) for offset in (60, 68, 96, 100))
    for index in range(count):
        descriptor = u32(types + u32(classes + index * 32) * 4)
        offset = u32(strings + descriptor * 4)
        while data[offset] & 128:
            offset += 1
        offset += 1
        yield data[offset:data.index(0, offset)].decode('utf-8')

for flavor, metadata in builds.items():
    if args.flavor and flavor not in args.flavor:
        continue
    package = metadata['applicationId']
    combined = metadata.get('combined') == 'true'
    members = metadata['adapterKeys'].split(',') if combined else [flavor]
    targets = metadata['targetPackages'].split(',') if combined else [metadata['targetPackage']]
    apk = args.apk or root / f'app/build/outputs/apk/{flavor}/debug/app-{flavor}-debug.apk'
    with ZipFile(apk) as archive:
        for scope in ['assets/xposed_scope', 'META-INF/xposed/scope.list']:
            assert archive.read(scope).decode().split() == targets, (flavor, scope)
        entry = ('io.github.offlineglass.hook.adapters.mxplayer.MxPlayerEntry' if flavor == 'mxplayer'
                 else 'io.github.offlineglass.hook.HookEntry')
        assert archive.read('assets/xposed_init').decode().split() == [entry]
        dex = b''.join(archive.read(n) for n in archive.namelist() if n.endswith('.dex'))
        for member in members:
            adapter = adapters[member]['adapterClass']
            assert f'Lio/github/offlineglass/hook/adapters/{member}/{adapter};'.encode() in dex
        for other in adapters.keys() - set(members):
            assert f'Lio/github/offlineglass/hook/adapters/{other}/'.encode() not in dex
        assert (b'Lcom/lladlam/melox/' in dex) == (metadata.get('melox') == 'true')
        if metadata.get('melox') == 'true':
            assert archive.read('META-INF/melox-tabbar/provenance.json')
        if flavor == 'mxplayer':
            prefix = 'MxPlayer'
            assert f'Lio/github/offlineglass/hook/adapters/{flavor}/{prefix}MeloXHost;'.encode() in dex
            assert f'Lio/github/offlineglass/hook/adapters/{flavor}/{prefix}Entry;'.encode() in dex
            for name in archive.namelist():
                if name.endswith('.dex'):
                    assert not any(c.startswith('Lde/robv/android/xposed/') for c in defined_classes(archive.read(name)))
        assert (b'Lcom/better/heybox/MainModule;' in dex) == ('heybox' in members)
        if 'heybox' in members:
            assert 'GPL-3.0-or-later' in archive.read('assets/BetterHeybox-SOURCE.txt').decode()
            assert archive.read('assets/licenses/BetterHeybox-LICENSE.txt')
            assert b'Lio/github/offlineglass/hook/adapters/heybox/HeyboxNavigationState;' in dex
            assert b'Lio/github/offlineglass/hook/adapters/heybox/HeyboxMeloXHost;' not in dex
            assert b'Lcom/example/liquidglass/' not in dex
            assert b'Lio/github/libxposed/api/' not in dex
            for name in archive.namelist():
                if name.endswith('.dex'):
                    assert not any(c.startswith('Lde/robv/android/xposed/') for c in defined_classes(archive.read(name)))
        if 'miyoushe' in members:
            assert b'Lio/github/offlineglass/hook/GlassHostLayout;' in dex
            assert b'Lio/github/offlineglass/hook/adapters/miyoushe/MiyousheNavigationState;' in dex
            assert b'Lio/github/offlineglass/hook/adapters/miyoushe/MiyousheMeloXHost;' not in dex
            for name in archive.namelist():
                if name.endswith('.dex'):
                    assert not any(c.startswith('Lde/robv/android/xposed/') for c in defined_classes(archive.read(name)))
    badging = subprocess.check_output([args.aapt2, 'dump', 'badging', str(apk)], encoding='utf-8')
    assert f"package: name='{package}'" in badging
    for permission in ('INTERNET', 'ACCESS_NETWORK_STATE'):
        assert f"uses-permission: name='android.permission.{permission}'" not in badging, \
            f'{flavor}: unexpected network permission android.permission.{permission}'
    assert f"versionCode='{metadata['versionCode']}'" in badging
    manifest = subprocess.check_output(
        [args.aapt2, 'dump', 'xmltree', '--file', 'AndroidManifest.xml', str(apk)], encoding='utf-8')
    assert package + '.settings' in manifest
    assert package + '.permission.CONFIG_SYNC' in manifest
    resources = subprocess.check_output([args.aapt2, 'dump', 'resources', str(apk)], encoding='utf-8')
    scope_array = resources.split('array/xposedscope', 1)[1].split('resource ', 1)[0]
    assert f'size={len(targets)}' in scope_array and all(target in scope_array for target in targets)
    print(f'PASS: {flavor} identity, authority, permissions, scopes, adapter/MeloX isolation')
