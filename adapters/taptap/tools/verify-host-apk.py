"""Verify TapTap's shipped DEX bridge declarations and resource identities; no execution."""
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
prefix = 'Lcom/taptap/other/basic/impl/ui/'
required = {
    prefix + 'HomeBottomBar;': {
        ('getCurrentTab', '()Ljava/lang/String;'),
        ('getTabUris', '()Ljava/util/List;'),
        ('onClick', '(Landroid/view/View;)V'),
    },
    prefix + 'home/main/HomeContentWidget;': set(),
    prefix + 'home/bottombar/HomeBottomItemView;': {
        ('setTitle', '(Ljava/lang/String;)V'),
        ('c', '(ZZ)V'),
    },
    prefix + 'home/HomeBottomAnimationItemView;': {('setSelected', '(Z)V')},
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
        assert name not in found, f'Duplicate declaration: {name}'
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


with ZipFile(args.apk) as archive:
    for name in archive.namelist():
        if re.fullmatch(r'classes\d*\.dex', name):
            inspect(archive.read(name))
for name, methods in required.items():
    assert name in found, f'Missing class: {name}'
    assert methods <= found[name], f'Missing signatures: {name}: {methods - found[name]}'
assert parents[prefix + 'HomeBottomBar;'] == 'Landroid/widget/LinearLayout;'
assert parents[prefix + 'home/main/HomeContentWidget;'] == 'Landroid/widget/RelativeLayout;'
assert parents[prefix + 'home/bottombar/HomeBottomItemView;'] == 'Landroid/widget/FrameLayout;'
assert parents[prefix + 'home/HomeBottomAnimationItemView;'] == 'Landroid/widget/FrameLayout;'
badging = subprocess.check_output([args.aapt2, 'dump', 'badging', args.apk], encoding='utf-8')
assert "package: name='com.taptap'" in badging
resources = subprocess.check_output([args.aapt2, 'dump', 'resources', args.apk], encoding='utf-8')
for name in ('tb_layout_home_bottom_bar', 'tb_layout_home_fragments'):
    assert re.search(r'resource 0x[0-9a-f]+ id/' + name + r'\b', resources), name
with open(args.apk, 'rb') as stream:
    digest = hashlib.file_digest(stream, 'sha256').hexdigest()
print(f'PASS: TapTap native bridge signatures, 4 classes, inheritance and resource IDs. SHA-256={digest}')
print('Static declarations only; device behavior and programmatic hierarchy require separate validation.')
