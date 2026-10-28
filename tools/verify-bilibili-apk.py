"""Read-only contract check for the supplied Bilibili APK; no installation."""
import argparse
import hashlib
import json
import re
import struct
import subprocess
import zipfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("apk")
parser.add_argument("--aapt2", required=True)
args = parser.parse_args()

expected = {
    "Lcom/google/android/material/tabs/TabLayout;": {
        "getTabMode", "getTabGravity", "getTabSelectedIndicator", "getTabIndicatorGravity",
        "isTabIndicatorFullWidth", "setTabMode", "setTabGravity", "setSelectedTabIndicator",
        "setSelectedTabIndicatorGravity", "setSelectedTabIndicatorHeight", "setTabIndicatorFullWidth",
    },
    "Lcom/bilibili/ship/theseus/united/widget/UnitedTabLayout;": set(),
    "Lcom/bilibili/ship/theseus/united/widget/UnitedViewPager;": set(),
    "Lcom/bilibili/video/story/StoryVideoActivity;": set(),
    "Landroidx/constraintlayout/widget/ConstraintLayout$LayoutParams;": set(),
    "Lkntr/common/comment/entry/CommentSectionComposeFragment;": {"onCreateView"},
    "Lkntr/common/comment/page/ui/b0;": {"a"},
    "Lkntr/common/comment/page/ui/CommentPageKt;": {"a"},
    "Lkntr/common/comment/page/ui/R0;": {"a"},
    "Lkntr/common/comment/page/viewmodel/b;": set(),
    "Landroidx/compose/runtime/Composer;": {"getCompoundKeyHash"},
    "Landroidx/compose/runtime/ComposablesKt;": {"getCurrentCompositeKeyHashCode"},
    "Landroidx/compose/runtime/internal/ComposableLambdaKt;": {"rememberComposableLambda"},
    "Landroidx/compose/ui/layout/MeasureScope;": {"layout"},
    "Landroidx/compose/ui/layout/Measurable;": {"measure-BRTryo0"},
    "Landroidx/compose/ui/layout/Placeable$PlacementScope;": {"placeRelative"},
    "Landroidx/compose/ui/unit/ConstraintsKt;": {"Constraints"},
    "Landroidx/compose/ui/ComposedModifierKt;": {"materializeModifier"},
    "Landroidx/compose/material3/DividerKt;": {"HorizontalDivider-9IZ8Weo"},
    "Landroidx/compose/material3/IconKt;": {"Icon-ww6aTOc"},
    "Landroidx/compose/foundation/BackgroundKt;": {"background-bw27NRU"},
    "Landroidx/compose/foundation/shape/RoundedCornerShape;": set(),
    "Lcom/bilibili/ship/theseus/detail/UnitedBizDetailsActivity;": set(),
    "Lcom/bilibili/ship/theseus/playlist/UnitedPlaylistActivity;": set(),
    "Ldl/c;": {"c"},
    "Lcom/bilibili/app/comment3/ui/view/CommentMainLayer;": {"q"},
    "Lcom/bilibili/app/comment3/ui/view/CommentDetailLayer;": {"p"},
    "Lcom/bilibili/app/comm/opus/lightpublish/input/LightPublishEdit;": {"<init>"},
    "Ltv/danmaku/bili/MainActivityV2;": {"onCreate"},
    "Ltv/danmaku/bili/ui/main2/basic/BaseMainFrameFragment;": {"fg", "onViewCreated"},
    "Ltv/danmaku/bili/home/widget/top/HomeAppBarLayout;": {"setExpanded"},
    "Ltv/danmaku/bili/ui/main2/widget/HomeAppBarLayout;": {"setExpanded"},
    "Ltv/danmaku/bili/widget/PinnedBottomScrollingBehavior;": {"onLayoutChild", "onMeasureChild", "onDependentViewChanged"},
    "Lcom/bilibili/lib/homepage/widget/HomePageTabContainer;": {"drawChild"},
    "Landroidx/compose/foundation/p;": {"e"},
    "LV0/P;": {"drawContent", "getSize-NH-jbRc", "getDrawContext"},
    "Landroidx/compose/ui/platform/AndroidComposeView;": {"onMeasure", "v", "w", "B", "getRoot"},
    "Landroidx/compose/ui/node/LayoutNode;": {"v"},
    "Landroidx/compose/ui/unit/Constraints;": {"getMaxWidth-impl", "getMaxHeight-impl"},
    "Landroidx/compose/foundation/layout/PaddingValues;": {"calculateTopPadding-D9Ej5fM"},
    "Landroidx/compose/foundation/lazy/C;": {"a"},
    "Landroidx/compose/foundation/lazy/grid/F;": {"a"},
    "Lcom/bilibili/bplus/following/home/ui/FollowingHomeFragment;": {"onCreateView"},
    "Lcom/bilibili/bplus/following/home/ui/exhibition/ExhibitionFragment;": {"onCreateView"},
    "Lcom/bilibili/bplus/followinglist/home/FollowingListCmpRootFragment;": {"onCreateView", "onDestroy"},
    "Lkntr/app/following/followinglist/ui/FollowingListPageKt;": {"e"},
    "Lkntr/app/following/followinglist/ui/x;": {"invoke"},
    "Landroidx/compose/foundation/layout/ColumnKt;": {"columnMeasurePolicy"},
    "Landroidx/compose/foundation/layout/BoxKt;": {"maybeCachedBoxMeasurePolicy"},
    "Landroidx/compose/foundation/layout/BoxWithConstraintsKt;": {"BoxWithConstraints"},
    "Landroidx/compose/ui/draw/DrawModifierKt;": {"drawWithContent"},
    "Landroidx/compose/ui/ZIndexModifierKt;": {"zIndex"},
    "Landroidx/compose/ui/platform/AndroidCompositionLocals_androidKt;": {"getLocalView"},
    "Landroidx/compose/ui/graphics/painter/Painter;": {"draw-x_KDEd0"},
    "Landroidx/compose/ui/graphics/drawscope/DrawContext;": {"getCanvas"},
    "Landroidx/compose/ui/graphics/a;": set(),
}
found = {}
found_fields = {}
field_types = {}
signatures = {}

def inventory(data):
    u32 = lambda offset: struct.unpack_from("<I", data, offset)[0]
    string_offset, type_offset = u32(60), u32(68)
    method_offset = u32(92)
    field_offset = u32(84)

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
        offset = u32(string_offset + 4 * index)
        _, offset = uleb(offset)
        return data[offset:data.index(0, offset)].decode("utf-8", errors="replace")

    for index in range(u32(96)):
        offset = u32(100) + 32 * index
        name = string(u32(type_offset + 4 * u32(offset)))
        if name not in expected:
            continue
        position = u32(offset + 24)
        counts = []
        for _ in range(4):
            count, position = uleb(position)
            counts.append(count)
        fields = set()
        types = {}
        for count in counts[:2]:
            field = 0
            for _ in range(count):
                delta, position = uleb(position)
                field += delta
                _, position = uleb(position)
                field_name = string(u32(field_offset + 8 * field + 4))
                fields.add(field_name)
                type_index = struct.unpack_from("<H", data, field_offset + 8 * field + 2)[0]
                types[field_name] = string(u32(type_offset + 4 * type_index))
        found_fields[name] = fields
        field_types[name] = types
        methods = set()
        for count in counts[2:]:
            method = 0
            for _ in range(count):
                delta, position = uleb(position)
                method += delta
                _, position = uleb(position)
                _, position = uleb(position)
                method_name = string(u32(method_offset + 8 * method + 4))
                methods.add(method_name)
                proto_index = struct.unpack_from("<H", data, method_offset + 8 * method + 2)[0]
                proto = u32(76) + 12 * proto_index
                result = string(u32(type_offset + 4 * u32(proto + 4)))
                params_offset = u32(proto + 8)
                params = []
                if params_offset:
                    for parameter in range(u32(params_offset)):
                        ti = struct.unpack_from("<H", data, params_offset + 4 + 2 * parameter)[0]
                        params.append(string(u32(type_offset + 4 * ti)))
                signatures.setdefault((name, method_name), set()).add((tuple(params), result))
        found[name] = methods

with zipfile.ZipFile(args.apk) as package:
    for member in package.namelist():
        if re.fullmatch(r"classes\d*\.dex", member):
            inventory(package.read(member))

missing = {name: sorted(methods - found.get(name, set())) for name, methods in expected.items()
           if name not in found or not methods.issubset(found[name])}
badging = subprocess.check_output([args.aapt2, "dump", "badging", args.apk], encoding="utf-8")
assert "name='tv.danmaku.bili' versionCode='9161100' versionName='9.16.1'" in badging, "APK version contract changed"
assert not missing, f"Raw DEX contract changed: {missing}"
assert (("I", "I", "Ljava/util/Map;", "Lkotlin/jvm/functions/Function1;"),
        "Landroidx/compose/ui/layout/MeasureResult;") in signatures["Landroidx/compose/ui/layout/MeasureScope;", "layout"]
assert (("Landroidx/compose/ui/layout/Placeable;", "I", "I", "F"), "V") in signatures[
    "Landroidx/compose/ui/layout/Placeable$PlacementScope;", "placeRelative"]
assert (("I", "I", "I", "I"), "J") in signatures["Landroidx/compose/ui/unit/ConstraintsKt;", "Constraints"]
assert field_types["Lkntr/common/comment/page/viewmodel/b;"]["j"] == "Lkntr/common/comment/page/store/PageStore;"
assert (("Lkntr/common/comment/page/store/PageStore;", "Lqf1/g;",
         "Lkntr/common/comment/page/service/c;", "Landroidx/compose/ui/Modifier;",
         "Landroidx/compose/foundation/layout/WindowInsets;", "Landroidx/compose/runtime/Composer;", "I"), "V") in signatures[
    "Lkntr/common/comment/page/ui/R0;", "a"]
assert {"bottomToTop", "bottomToBottom", "topToBottom", "topToTop", "horizontalBias"}.issubset(
    found_fields["Landroidx/constraintlayout/widget/ConstraintLayout$LayoutParams;"])
assert "c" in found_fields["Ltv/danmaku/bili/widget/PinnedBottomScrollingBehavior;"], "Missing native cached bottom-inset field"
assert "tabIndicatorHeight" in found_fields["Lcom/google/android/material/tabs/TabLayout;"]
for policy in ("Landroidx/compose/foundation/lazy/C;", "Landroidx/compose/foundation/lazy/grid/F;"):
    assert field_types[policy]["b"] == "Z"
    assert field_types[policy]["c"] == "Landroidx/compose/foundation/layout/PaddingValues;"
    assert len(signatures[policy, "a"]) == 1
    params, result = next(iter(signatures[policy, "a"]))
    assert len(params) == 2 and params[1] == "J" and result == "Landroidx/compose/ui/layout/MeasureResult;"
assert (("Landroidx/compose/ui/node/LayoutNode;", "Z", "Z", "Z"), "V") in signatures[
    "Landroidx/compose/ui/platform/AndroidComposeView;", "B"]
assert ((), "Ljava/util/List;") in signatures["Landroidx/compose/ui/node/LayoutNode;", "v"]
assert (("Landroidx/compose/ui/Alignment;", "Z"), "Landroidx/compose/ui/layout/MeasurePolicy;") in signatures[
    "Landroidx/compose/foundation/layout/BoxKt;", "maybeCachedBoxMeasurePolicy"]
assert (("Landroidx/compose/ui/Modifier;", "Lkotlin/jvm/functions/Function1;"), "Landroidx/compose/ui/Modifier;") in signatures[
    "Landroidx/compose/ui/draw/DrawModifierKt;", "drawWithContent"]
assert (("Landroidx/compose/ui/Modifier;", "F"), "Landroidx/compose/ui/Modifier;") in signatures[
    "Landroidx/compose/ui/ZIndexModifierKt;", "zIndex"]
params, result = next(iter(signatures["Lkntr/app/following/followinglist/ui/FollowingListPageKt;", "e"]))
assert len(params) == 8 and params[6] == "Landroidx/compose/runtime/Composer;" and result == "V"
assert "Landroid/graphics/Canvas;" in field_types["Landroidx/compose/ui/graphics/a;"].values()
resources = subprocess.check_output([args.aapt2, "dump", "resources", args.apk], encoding="utf-8")
for resource_id, resource_name in {
    "7f090a66": "id/content_container", "7f092ffe": "id/tabs",
    "7f090f4d": "id/danmaku_input_parent", "7f0923f2": "id/pager",
    "7f094553": "id/tabs_back_board", "7f0940cb": "id/shadow_dig",
    "7f094557": "id/tabs_gradient_shadow",
}.items():
    assert f"resource 0x{resource_id} {resource_name}" in resources, resource_name
playback_layout = re.search(r"layout/theseus_united_video_details\s+\(\) \(file\) (\S+)", resources)
assert playback_layout, "Missing native playback layout"
playback_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk,
                                       "--file", playback_layout[1]], encoding="utf-8")
assert "E: com.bilibili.ship.theseus.united.widget.UnitedTabLayout" in playback_tree
assert "E: com.bilibili.ship.theseus.united.widget.UnitedViewPager" in playback_tree
assert "layout_constraintTop_toBottomOf(0x7f040464)=@0x7f092ffe" in playback_tree
assert (("Landroid/view/ViewGroup;",), "V") in signatures["Ldl/c;", "c"]
assert ((), "Ldl/c;") in signatures["Lcom/bilibili/app/comment3/ui/view/CommentMainLayer;", "q"]
assert ((), "Ldl/c;") in signatures["Lcom/bilibili/app/comment3/ui/view/CommentDetailLayer;", "p"]
for resource_id, resource_name in {
    "7f0c05f9": "layout/bili_app_layout_comment2_fake_input_bar",
    "7f0c10c9": "layout/cmt3_input_fake_bar",
    "7f0915dd": "id/fake_input_layout",
    "7f091d1f": "id/input",
}.items():
    assert f"resource 0x{resource_id} {resource_name}" in resources, f"Comment input resource changed: {resource_name}"
for layout in ("bili_app_layout_comment2_fake_input_bar", "cmt3_input_fake_bar"):
    match_input = re.search(r"layout/" + layout + r"\s+\(\) \(file\) (\S+)", resources)
    assert match_input, f"Missing collapsed comment layout: {layout}"
    input_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk,
                                         "--file", match_input[1]], encoding="utf-8")
    assert "com.bilibili.app.comm.opus.lightpublish.input.LightPublishEdit" in input_tree
    assert "@0x7f0915dd" in input_tree and "@0x7f091d1f" in input_tree
for layout in ("cmt3_main_list_layer", "cmt3_comment_container_with_title"):
    floating_layout = re.search(r"layout/" + layout + r"\s+\(\) \(file\) (\S+)", resources)
    assert floating_layout, f"Missing comment host layout: {layout}"
    floating_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk,
                                            "--file", floating_layout[1]], encoding="utf-8")
    assert "@0x7f060029" in floating_tree, "Native comment page fill changed"
    assert "@0x7f090b72" in floating_tree, "Missing native collapsed-bar container"
    assert "layout_constraintBottom_toTopOf" in floating_tree or "layout_above" in floating_tree
for name in ("top_bar_collapsible", "top_bar_fixed", "content", "main_top_layout", "app_bar"):
    assert re.search(r"\bid/" + name + r"\s", resources), f"Missing native resource {name}"
match = re.search(r"layout/bili_app_list_home_frame_fragment_layout\s+\(\) \(file\) (\S+)", resources)
assert match, "Missing native home layout"
tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk, "--file", match[1]], encoding="utf-8")
assert "tv.danmaku.bili.home.widget.top.HomeAppBarLayout" in tree
assert tree.count("E: androidx.compose.ui.platform.ComposeView") == 3
main_frame = re.search(r"layout/bili_app_fragment_main\s+\(\) \(file\) (\S+)", resources)
assert main_frame, "Missing shared native main-frame layout"
frame_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk, "--file", main_frame[1]], encoding="utf-8")
assert "E: androidx.coordinatorlayout.widget.CoordinatorLayout" in frame_tree
assert "E: tv.danmaku.bili.ui.main2.widget.HomeAppBarLayout" in frame_tree
assert "E: androidx.appcompat.widget.Toolbar" in frame_tree
legacy = re.search(r"layout/bili_app_fragment_primary_multi_page\s+\(\) \(file\) (\S+)", resources)
assert legacy, "Missing legacy category/pager layout"
legacy_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk, "--file", legacy[1]], encoding="utf-8")
assert "E: com.bilibili.lib.homepage.widget.ChangeScrollableViewPager" in legacy_tree
assert "E: com.bilibili.lib.homepage.widget.HomePageTabContainer" in legacy_tree
assert "layout_constraintTop_toBottomOf" in legacy_tree
for name in ("tabs_layout", "tabs_shader_container", "pager"):
    assert re.search(r"\bid/" + name + r"\s", resources), f"Missing category resource {name}"
dynamic = re.search(r"layout/fragment_following_home_exhibition\s+\(\) \(file\) (\S+)", resources)
assert dynamic, "Missing native dynamic layout"
dynamic_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk, "--file", dynamic[1]], encoding="utf-8")
assert "E: androidx.viewpager.widget.ViewPager" in dynamic_tree
assert "E: com.bilibili.magicasakura.widgets.TintAppBarLayout" in dynamic_tree
assert "E: androidx.appcompat.widget.Toolbar" in dynamic_tree
for name in ("following_home_container", "following_cmp_root_container", "fo_app_bar", "fo_main_top_layout", "tabs_divider", "toolbar", "nav_top_bar", "dy_app_bar", "dy_fragment_container", "dy_tab_layout", "dy_tv_title"):
    assert re.search(r"\bid/" + name + r"\s", resources), f"Missing dynamic resource {name}"
reply = re.search(r"layout/cmt3_comment_container_with_title\s+\(\) \(file\) (\S+)", resources)
assert reply, "Missing native reply container"
reply_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk, "--file", reply[1]], encoding="utf-8")
assert "E: com.bilibili.magicasakura.widgets.TintRelativeLayout" in reply_tree
assert re.search(r"layout_above.*=@0x7f090b72", reply_tree), "Reply list no longer anchors above input"
assert re.search(r"layout_below.*=@0x7f090b73", reply_tree), "Reply title constraint changed"
assert "layout_alignParentBottom" in reply_tree
with open(args.apk, "rb") as stream:
    digest = hashlib.file_digest(stream, "sha256").hexdigest()
print(json.dumps({"result": "PASS", "package": "tv.danmaku.bili", "version": "9.16.1",
                  "sha256": digest, "raw_dex_classes": len(found), "native_home_layout": match[1],
                  "runtime_verification": "not performed"}, indent=2))
