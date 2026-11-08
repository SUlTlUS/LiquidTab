"""Inspect Heybox's packaged native contract and optionally audit reflective targets.

This is static DEX/resource evidence; it does not claim runtime Hook acceptance.
"""
import argparse
from functools import lru_cache
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
from zipfile import ZipFile


def read_dex(data, selected=None):
    """Return declared methods/fields, not merely referenced external symbols."""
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

    @lru_cache(None)
    def string(index):
        position = u32(u32(60) + index * 4)
        _, position = uleb(position)
        return data[position:data.index(0, position)].decode('utf-8', errors='replace')

    @lru_cache(None)
    def typename(index):
        return string(u32(u32(68) + index * 4))

    def method(index):
        position = u32(92) + index * 8
        proto = struct.unpack_from('<H', data, position + 2)[0]
        proto_position = u32(76) + proto * 12
        parameters = u32(proto_position + 8)
        types = ''.join(typename(struct.unpack_from('<H', data, parameters + 4 + i * 2)[0])
                        for i in range(u32(parameters))) if parameters else ''
        return [string(u32(position + 4)), '(' + types + ')' + typename(u32(proto_position + 4))]

    classes = {}
    for index in range(u32(96)):
        position = u32(100) + index * 32
        descriptor = typename(u32(position))
        name = descriptor[1:-1].replace('/', '.')
        if selected is not None and name not in selected:
            classes[name] = None
            continue
        parent_index = u32(position + 8)
        parent = typename(parent_index) if parent_index != 0xffffffff else None
        position = u32(position + 24)
        methods, fields = [], []
        if position:
            counts = []
            for _ in range(4):
                count, position = uleb(position)
                counts.append(count)
            for count in counts[:2]:
                field_index = 0
                for _ in range(count):
                    delta, position = uleb(position)
                    field_index += delta
                    _, position = uleb(position)
                    offset = u32(84) + field_index * 8
                    fields.append([string(u32(offset + 4)), typename(struct.unpack_from('<H', data, offset + 2)[0])])
            for count in counts[2:]:
                method_index = 0
                for _ in range(count):
                    delta, position = uleb(position)
                    method_index += delta
                    _, position = uleb(position)
                    _, position = uleb(position)
                    methods.append(method(method_index))
        classes[name] = {'parent': parent, 'methods': methods, 'fields': fields}
    return classes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--aapt2', required=True)
    parser.add_argument('--upstream', type=Path, help='Optional BetterHeybox Java source tree to audit class literals.')
    parser.add_argument('--report', type=Path, help='Write exact class and member inventory as JSON.')
    args = parser.parse_args()
    core = {
        'com.max.xiaoheihe.MainActivity': [('onCreate', '(Landroid/os/Bundle;)V'), ('onResume', '()V')],
        'com.max.xiaoheihe.MainActivity$j': [('b', '(Ljava/lang/Boolean;)V')],
        'com.max.xiaoheihe.module.account.GeneralSettingsActivity': [('J3', '()V'), ('onResume', '()V')],
        'com.max.hbcommon.base.BaseActivity': [('onResume', '()V')],
        'com.max.common.common.share.ShareViewManager': [('m', '(Landroid/content/Context;Lcom/max/data/model/share/IForwardModel;Ljava/util/List;)V')],
        'com.max.common.common.share.ShareChannelDispatcher': [('e', '(Landroid/content/Context;Lcom/max/data/model/share/IAction;Lcom/max/data/model/share/BaseActionModel;)V')],
        'vn.l': [('invoke', '(Ljava/lang/Object;)Ljava/lang/Object;')],
        'hd.b$c': [('<init>', '(Lcom/max/basebbs/bean/BBSCommentObj;Lcom/max/basebbs/bean/BBSCommentObj;)V')],
        'com.max.xiaoheihe.view.SubCommentView': [('l', '(I)Landroid/view/View;'), ('setTotalList', '(Ljava/util/List;)V')],
        'com.max.data.model.community.PostCommentSectionModel': [('getPostComments', '()Ljava/util/List;')],
        'com.max.data.model.feeds.FeedsBannerModel': [('getAdBannerList', '()Ljava/util/List;')],
        'com.max.xiaoheihe.module.ads.e': [('g', '(Z)Lcom/max/xiaoheihe/bean/AdsInfoObj;')],
        'com.max.xiaoheihe.module.ads.h': [('s', '(Lcom/max/xiaoheihe/module/ads/h$i;)V'), ('i', '(Lcom/max/xiaoheihe/utils/a1$g;)V')],
        'com.max.xiaoheihe.module.bbs.utils.b': [('w', '(Ljava/lang/String;)Z'), ('z', '(Ljava/lang/String;)Z'),
            ('X', '(Landroid/content/Context;Landroidx/recyclerview/widget/RecyclerView;III)V')],
        'com.max.feature.feeds.view.RecommendFlowRVController': [('buildModels', '(Ljava/util/List;)V')],
        'com.max.feature.feeds.view.itemview.WaterfallPairGroupContainer': [('onViewAdded', '(Landroid/view/View;)V'), ('setChildrenTargetHeight', '(I)V')],
        'com.max.feature.feeds.view.itemview.WaterfallFeedsFlowItemViewV2': [('onAttachedToWindow', '()V'), ('setCardWidthPx', '(I)V')],
        'com.max.xiaoheihe.utils.AppUpdateManager': [('P', '(Ljava/lang/Boolean;)Lcom/max/xiaoheihe/utils/AppUpdateManager;')],
        'com.max.video.AbsVideoView': [('setVideoRes', '(Ljava/lang/String;)V'), ('setVideoRes', '(Ljava/lang/String;Ljava/util/Map;)V')],
        'com.max.xiaoheihe.module.account.utils.f': [('i', '(Landroid/content/Context;)Z')],
        'com.max.xiaoheihe.module.account.utils.UsageManager': [('r', '(Landroid/content/Context;)Ljava/util/List;')],
        'com.max.xiaoheihe.utils.imageviewer.ui.BaseResUICustomizer': [('r', '(Lcom/max/xiaoheihe/utils/imageviewer/ui/BaseResUICustomizer;Lcom/max/xiaoheihe/utils/imageviewer/MediaData;)Ljava/util/List;'),
            ('h0', '(Lcom/max/xiaoheihe/utils/imageviewer/MediaData;)V')],
        'com.max.xiaoheihe.accelworld.HBShareDialog$a': [('c', '(Ljava/util/List;)Lcom/max/xiaoheihe/accelworld/HBShareDialog$a;')],
        'com.max.xiaoheihe.utils.x0': [('o', '()Lcom/max/xiaoheihe/bean/account/User;')],
        'com.max.xiaoheihe.bean.account.AccountDetailObj': [('getUserid', '()Ljava/lang/String;')],
    }
    references = {}
    if args.upstream:
        for path in args.upstream.rglob('*.java'):
            if 'liquidglass' in path.parts:
                continue
            for name in re.findall(r'"((?:com\.max\.|com\.umeng\.|[a-z]{1,3}\.)[A-Za-z0-9_.$]+)"', path.read_text(encoding='utf-8')):
                references.setdefault(name, []).append(str(path.relative_to(args.upstream)))
    selected = set(references) | set(core)
    # All host classes are indexed so version drift can be investigated by exact signature.
    classes = {}
    with ZipFile(args.apk) as archive:
        for name in archive.namelist():
            if re.fullmatch(r'classes\d*\.dex', name):
                classes.update(read_dex(archive.read(name), None))
    for name, methods in core.items():
        assert name in classes, f'Missing native lifecycle class: {name}'
        for method in methods:
            assert list(method) in classes[name]['methods'], f'Missing native lifecycle method: {name}.{method}'

    def dump(*arguments):
        return subprocess.check_output([args.aapt2, 'dump', *arguments, str(args.apk)], encoding='utf-8')

    badging = dump('badging')
    assert "package: name='com.max.xiaoheihe'" in badging
    resources = dump('resources')
    ids = {}
    for name in ['vg_main_root', 'rg_main', 'fl_container', 'vg_mid_tab', 'vg_tips', 'rb_1', 'rb_2', 'rb_3', 'rb_4', 'rb_5']:
        match = re.search(r'resource (0x[0-9a-f]+) id/' + name + r'\b', resources)
        assert match, f'Missing native ID: {name}'
        ids[name] = match[1]
    layout_match = re.search(r'layout/activity_main\b.*?\(file\) (\S+)', resources, re.S)
    assert layout_match, 'Missing activity_main layout'
    layout = dump('xmltree', '--file', layout_match[1])
    for name in ['vg_main_root', 'rg_main', 'fl_container', 'vg_mid_tab', 'rb_1', 'rb_2', 'rb_3', 'rb_4', 'rb_5']:
        assert '@' + ids[name] in layout, f'Missing native home binding: {name}'
    assert 'E: RadioGroup' in layout and layout.count('E: RadioButton') == 5
    # fl_container is constrained above rg_main; the adapter must release this
    # rule while active and restore it on disable/detach.
    assert 'layout_above' in layout
    absent = {name: paths for name, paths in references.items() if name not in classes}
    report = {
        'sha256': hashlib.file_digest(args.apk.open('rb'), 'sha256').hexdigest(),
        'badging': badging.splitlines()[0], 'resource_ids': ids, 'layout': layout_match[1],
        'literal_class_count': len(references), 'absent_class_literals': absent,
        'declared_classes': classes,
        'limitations': ['Class presence and signatures are static evidence, not runtime Hook acceptance.',
                       'Literal audit includes non-class strings and optional fallbacks; absence alone is not a feature failure.'],
    }
    if args.report:
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(report, ensure_ascii=False), encoding='utf-8')
    print(f"PASS: {sum(map(len, core.values()))} exact methods across {len(core)} classes, 5 native RadioButtons, 10 resource IDs and layout rules. SHA-256={report['sha256']}")
    if args.upstream:
        print(f'Class literal audit: {len(references)} strings, {len(references) - len(absent)} declared matches, {len(absent)} absent/optional/non-class strings.')
        for name, paths in absent.items():
            print(f'  REVIEW {name}: {", ".join(sorted(set(paths)))}')


if __name__ == '__main__':
    main()
