"""Check the supplied Miyoushe APK's exact native bridge and layout contract."""
import argparse
import hashlib
import re
import struct
import subprocess
from zipfile import ZipFile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('apk')
parser.add_argument('--aapt2', required=True)
args = parser.parse_args()
prefix = 'Lcom/mihoyo/hyperion/'
required = {
    prefix + 'main/HyperionMainActivity;': set(),
    prefix + 'main/views/HomeBottomContainerLayout;': set(),
    prefix + 'main/views/HomeRadioButton;': {('getMSelectedStatus', '()Z')},
    prefix + 'views/ScrollTopRadioButton;': set(),
    prefix + 'main/views/DynamicHomeRatioButton;': set(),
}
found = {}
parents = {}


def inspect(data):
    def u32(offset):
        return struct.unpack_from('<I', data, offset)[0]

    def uleb(offset):
        value = shift = 0
        while True:
            byte = data[offset]
            offset += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value, offset
            shift += 7

    def string(index):
        position = u32(u32(60) + 4 * index)
        _, position = uleb(position)
        return data[position:data.index(0, position)].decode('utf-8', errors='replace')

    def typename(index):
        return string(u32(u32(68) + 4 * index))

    def method(index):
        position = u32(92) + index * 8
        proto = struct.unpack_from('<H', data, position + 2)[0]
        proto_position = u32(76) + 12 * proto
        parameters = u32(proto_position + 8)
        types = ''.join(typename(struct.unpack_from('<H', data, parameters + 4 + i * 2)[0])
                        for i in range(u32(parameters))) if parameters else ''
        return string(u32(position + 4)), '(' + types + ')' + typename(u32(proto_position + 4))

    for index in range(u32(96)):
        position = u32(100) + index * 32
        name = typename(u32(position))
        if name not in required:
            continue
        parents[name] = typename(u32(position + 8))
        position = u32(position + 24)
        methods = set()
        if position:
            counts = []
            for _ in range(4):
                count, position = uleb(position)
                counts.append(count)
            for _ in range(sum(counts[:2])):
                _, position = uleb(position)
                _, position = uleb(position)
            for count in counts[2:]:
                method_index = 0
                for _ in range(count):
                    delta, position = uleb(position)
                    method_index += delta
                    _, position = uleb(position)
                    _, position = uleb(position)
                    methods.add(method(method_index))
        found[name] = methods


def dump(*arguments):
    return subprocess.check_output([args.aapt2, 'dump', *arguments, args.apk], encoding='utf-8')


with ZipFile(args.apk) as archive:
    for name in archive.namelist():
        if re.fullmatch(r'classes\d*\.dex', name):
            inspect(archive.read(name))
for name, methods in required.items():
    assert name in found, f'Missing class: {name}'
    assert methods <= found[name], f'Missing bridge: {name}: {methods - found[name]}'
assert parents[prefix + 'views/ScrollTopRadioButton;'] == prefix + 'main/views/HomeRadioButton;'
assert parents[prefix + 'main/views/DynamicHomeRatioButton;'] == prefix + 'views/ScrollTopRadioButton;'
assert parents[prefix + 'main/views/HomeBottomContainerLayout;'] == 'Landroid/widget/LinearLayout;'
badging = dump('badging')
assert "package: name='com.mihoyo.hyperion'" in badging
resources = dump('resources')
ids = {}
names = ['mHomeAcRoot', 'mHomeAcContent', 'll_bottom_button', 'mHomePageRbHome',
         'mHomePageRbDynamic', 'mHomePageRbMessage', 'mHomePageRbMe', 'mHomePageIvPost',
         'mHomeTabIconSlot', 'mHomeTabRadioBtnTvName', 'mTextDot', 'mSmallDotContainer']
for name in names:
    match = re.search(r'resource (0x[0-9a-f]+) id/' + name + r'\b', resources)
    assert match, f'Missing UI resource: {name}'
    ids[name] = match[1]
main = dump('xmltree', '--file', 'res/layout/activity_hyperion_main.xml')
art = dump('xmltree', '--file', 'res/layout/view_home_tab_radio_btn.xml')
for name in names[:8]:
    assert '@' + ids[name] in main, f'Missing native home binding: {name}'
for name in names[8:]:
    assert '@' + ids[name] in art, f'Missing native tab artwork: {name}'
assert 'com.mihoyo.hyperion.main.views.HomeBottomContainerLayout' in main
with open(args.apk, 'rb') as stream:
    digest = hashlib.file_digest(stream, 'sha256').hexdigest()
print(f'PASS: Miyoushe native state getter, 5 classes, inheritance and {len(names)} layout IDs. SHA-256={digest}')
