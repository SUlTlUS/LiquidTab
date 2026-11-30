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
parser.add_argument("--native-skin", action="store_true",
                    help="check the native Garb and View contracts independently of other page hooks")
args = parser.parse_args()

badging = subprocess.check_output([args.aapt2, "dump", "badging", args.apk], encoding="utf-8")
package_name = re.search(r"package: name='([^']+)'", badging)
assert package_name and package_name[1] == "tv.danmaku.bili", "Not a Bilibili APK"
version_name = re.search(r"versionName='([^']*)'", badging)

found = {}
found_fields = {}
field_types = {}
signatures = {}

def inventory(data, wanted):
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
        if name not in wanted:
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

def check_native_skin():
    garb = "Lcom/bilibili/lib/ui/garb/Garb;"
    manager = "Lcom/bilibili/lib/ui/garb/GarbManager;"
    frame = "Ltv/danmaku/bili/ui/main2/basic/BaseMainFrameFragment;"
    home = "Ltv/danmaku/bili/ui/main2/HomeFragmentV2;"
    following = "Lcom/bilibili/bplus/following/home/ui/FollowingHomeFragment;"
    tab_host = "Lcom/bilibili/lib/homepage/widget/TabHost;"
    painter = "Landroidx/compose/ui/graphics/painter/Painter;"
    compose_converters = {"Lntk0;", "Lvgm0;"}
    following_factories = {"Lh5g0;", "Lgmh0;"}
    compose_observer = "Lcom/bilibili/ctc/provider/GarbObserverImpl$garbStateFlow$1$a;"
    context = "Landroid/content/Context;"
    classes = {garb, manager, frame, home, following, tab_host, painter, compose_observer} | compose_converters | following_factories
    with zipfile.ZipFile(args.apk) as package:
        for member in package.namelist():
            if re.fullmatch(r"classes\d*\.dex", member):
                inventory(package.read(member), classes)

    def has(owner, method, params, result):
        return (params, result) in signatures.get((owner, method), set())

    def unique_method(owner, params, result):
        candidates = [method for method in found.get(owner, ()) if has(owner, method, params, result)]
        return candidates[0] if len(candidates) == 1 else None

    resources = subprocess.check_output([args.aapt2, "dump", "resources", args.apk], encoding="utf-8")
    resource_ids = {name: value for value, name in re.findall(r"resource (0x[0-9a-f]+) (\S+)", resources)}
    view_ids = (
        "main_top_layout", "tabs_layout", "tabs_shader_container", "pager",
        "fo_app_bar", "fo_main_top_layout", "tab_host", "tab_background",
    )
    missing_view_ids = [name for name in view_ids if f"id/{name}" not in resource_ids]

    def layout_has(name, ids, classes):
        layout = re.search(r"layout/" + name + r"\s+\(\) \(file\) (\S+)", resources)
        if not layout:
            return False
        tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk, "--file", layout[1]],
                                       encoding="utf-8")
        tree_ids = set(re.findall(r"android:id\(0x010100d0\)=@(0x[0-9a-f]+)", tree))
        tree_classes = set(re.findall(r"^\s*E: (\S+)", tree, re.MULTILINE))
        return all(resource_ids.get(f"id/{name}") in tree_ids for name in ids) and tree_classes.issuperset(classes)

    checks = {
        "garb_string_paths": all(has(garb, "set" + path, ("Ljava/lang/String;",), "V")
                                 for path in ("HeadBgPath", "HeadTabBgPath", "TailBgPath")),
        "garb_manager": has(manager, "getCurGarb", (), garb) and
                        has(manager, "getGarbWithNightMode", (context,), garb),
        "main_frame_skin": has(frame, "onSkinChange", (garb,), "V"),
        "home_category_skin": has(home, "onSkinChange", (garb,), "V"),
        "following_view_skin": has(following, "onSkinChange", (garb,), "V"),
        "bottom_tab_host": has(tab_host, "setCurrentItem", ("I",), "V") and
                           has(tab_host, "getCurrentItem", (), "I"),
        "native_view_ids": not missing_view_ids,
        "main_frame_layout": layout_has("bili_app_fragment_main", ("main_top_layout",),
                                        ("com.bilibili.lib.homepage.widget.TabHost",)),
        "category_layout": layout_has("bili_app_fragment_primary_multi_page",
                                      ("tabs_layout", "tabs_shader_container", "pager"),
                                      ("com.bilibili.lib.homepage.widget.HomePageTabContainer",
                                       "com.bilibili.lib.homepage.widget.ChangeScrollableViewPager")),
        "following_layout": layout_has("fragment_following_home_exhibition",
                                       ("fo_app_bar", "fo_main_top_layout", "pager"),
                                       ("androidx.appcompat.widget.Toolbar", "androidx.viewpager.widget.ViewPager")),
        "bottom_navigation_layout": layout_has("bili_app_layout_tab_host", ("tab_background",), ("ImageView",)),
    }
    optional = {
        "frame_header_renderer": unique_method(frame, (garb, "J"), "V"),
        "frame_bottom_update": unique_method(frame, (garb, "Z"), "V"),
        "following_toolbar_factory": any(has(factory, "b", (context, garb),
                                             "Landroid/graphics/drawable/Drawable;") for factory in following_factories),
        "compose_garb_converter": any(has(converter, "a", (garb,), "Lcom/bilibili/compose/theme/GarbInfo;")
                                      for converter in compose_converters),
        "compose_live_observer": has(compose_observer, "onSkinChange", (garb,), "V"),
        "compose_painter_alpha": has(painter, "draw-x_KDEd0",
                                     ("Landroidx/compose/ui/graphics/drawscope/DrawScope;", "J", "F",
                                      "Landroidx/compose/ui/graphics/ColorFilter;"), "V"),
    }
    passed = all(checks.values())
    print(json.dumps({"result": "PASS" if passed else "FAIL", "mode": "native-skin",
                      "package": package_name[1], "version": version_name[1] if version_name else None,
                      "required": checks, "optional": optional, "missing_view_ids": missing_view_ids,
                      "runtime_verification": "not performed"}, indent=2))
    return 0 if passed else 1

if args.native_skin:
    raise SystemExit(check_native_skin())

with zipfile.ZipFile(args.apk) as package:
    for member in package.namelist():
        if re.fullmatch(r"classes\d*\.dex", member):
            inventory(package.read(member), {"Landroidx/compose/foundation/o;", "Landroidx/compose/foundation/p;"})

# Select a known DEX shape by actual method signatures, independently of version metadata.
modern_contract = (("LV0/T;",), "V") in signatures.get(("Landroidx/compose/foundation/o;", "j"), set())
legacy_contract = (("LV0/P;",), "V") in signatures.get(("Landroidx/compose/foundation/p;", "e"), set())
assert modern_contract or legacy_contract, "No known Compose background draw signature found"
updated = modern_contract
input_host = "Lkntr/common/comment/page/ui/S0;" if updated else "Lkntr/common/comment/page/ui/R0;"
native_host = "Lhl/c;" if updated else "Ldl/c;"
background_node = "Landroidx/compose/foundation/o;" if updated else "Landroidx/compose/foundation/p;"
draw_scope = "LV0/T;" if updated else "LV0/P;"
lazy_policies = ("Landroidx/compose/foundation/lazy/z;", "Landroidx/compose/foundation/lazy/grid/G;") if updated else (
    "Landroidx/compose/foundation/lazy/C;", "Landroidx/compose/foundation/lazy/grid/F;")
main_getter, detail_getter = ("r", "q") if updated else ("q", "p")
dynamic_content = "Lkntr/app/following/followinglist/ui/D;" if updated else "Lkntr/app/following/followinglist/ui/x;"

expected = {
    "Lcom/bilibili/lib/homepage/widget/TabHost;": {
        "onAttachedToWindow", "setTabs", "setCurrentItem", "getCurrentItem", "getItemCount",
    },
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
    input_host: {"a"},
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
    native_host: {"c"},
    "Lcom/bilibili/app/comment3/ui/view/CommentMainLayer;": {main_getter},
    "Lcom/bilibili/app/comment3/ui/view/CommentDetailLayer;": {detail_getter},
    "Lcom/bilibili/app/comm/opus/lightpublish/input/LightPublishEdit;": {"<init>"},
    "Ltv/danmaku/bili/MainActivityV2;": {"onCreate"},
    "Ltv/danmaku/bili/ui/main2/basic/BaseMainFrameFragment;": {"fg", "onViewCreated"},
    "Ltv/danmaku/bili/home/widget/top/HomeAppBarLayout;": {"setExpanded"},
    "Ltv/danmaku/bili/ui/main2/widget/HomeAppBarLayout;": {"setExpanded"},
    "Ltv/danmaku/bili/widget/PinnedBottomScrollingBehavior;": {"onLayoutChild", "onMeasureChild", "onDependentViewChanged"},
    "Lcom/bilibili/lib/homepage/widget/HomePageTabContainer;": {"drawChild"},
    background_node: {"j" if updated else "e"},
    draw_scope: {"drawContent", "getSize-NH-jbRc", "getDrawContext"},
    "Landroidx/compose/ui/platform/AndroidComposeView;": {"onMeasure", "v", "w", "B", "getRoot"},
    "Landroidx/compose/ui/node/LayoutNode;": {"v"},
    "Landroidx/compose/ui/unit/Constraints;": {"getMaxWidth-impl", "getMaxHeight-impl"},
    "Landroidx/compose/foundation/layout/PaddingValues;": {"calculateTopPadding-D9Ej5fM"},
    lazy_policies[0]: {"a"},
    lazy_policies[1]: {"a"},
    "Lcom/bilibili/bplus/following/home/ui/FollowingHomeFragment;": {"onCreateView"},
    "Lcom/bilibili/bplus/following/home/ui/exhibition/ExhibitionFragment;": {"onCreateView"},
    "Lcom/bilibili/bplus/followinglist/home/FollowingListCmpRootFragment;": {"onCreateView", "onDestroy"},
    "Lkntr/app/following/followinglist/ui/FollowingListPageKt;": {"e"},
    dynamic_content: {"invoke"},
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

with zipfile.ZipFile(args.apk) as package:
    for member in package.namelist():
        if re.fullmatch(r"classes\d*\.dex", member):
            inventory(package.read(member), expected)

missing = {name: sorted(methods - found.get(name, set())) for name, methods in expected.items()
           if name not in found or not methods.issubset(found[name])}
assert not missing, f"Raw DEX contract changed: {missing}"
assert (("I",), "V") in signatures["Lcom/bilibili/lib/homepage/widget/TabHost;", "setCurrentItem"]
assert ((), "I") in signatures["Lcom/bilibili/lib/homepage/widget/TabHost;", "getCurrentItem"]
assert ((draw_scope,), "V") in signatures[background_node, "j" if updated else "e"]
assert (("Ljava/lang/Object;", "Ljava/lang/Object;"), "Ljava/lang/Object;") in signatures[dynamic_content, "invoke"]
params, result = next(iter(signatures["Lkntr/common/comment/page/ui/CommentPageKt;", "a"]))
assert len(params) == 16 and params[12] == "Landroidx/compose/runtime/Composer;" and result == "V"
params, result = next(iter(signatures["Lkntr/common/comment/page/ui/b0;", "a"]))
assert len(params) == 10 and params[4] == "Landroidx/compose/ui/Modifier;" and params[8] == "Landroidx/compose/runtime/Composer;" and result == "V"
assert (("I", "I", "Ljava/util/Map;", "Lkotlin/jvm/functions/Function1;"),
        "Landroidx/compose/ui/layout/MeasureResult;") in signatures["Landroidx/compose/ui/layout/MeasureScope;", "layout"]
assert (("Landroidx/compose/ui/layout/Placeable;", "I", "I", "F"), "V") in signatures[
    "Landroidx/compose/ui/layout/Placeable$PlacementScope;", "placeRelative"]
assert (("I", "I", "I", "I"), "J") in signatures["Landroidx/compose/ui/unit/ConstraintsKt;", "Constraints"]
assert field_types["Lkntr/common/comment/page/viewmodel/b;"]["i" if updated else "j"] == "Lkntr/common/comment/page/store/PageStore;"
assert (("Lkntr/common/comment/page/store/PageStore;", "LCj1/g;" if updated else "Lqf1/g;",
         "Lkntr/common/comment/page/service/c;", "Landroidx/compose/ui/Modifier;",
         "Landroidx/compose/foundation/layout/WindowInsets;", "Landroidx/compose/runtime/Composer;", "I"), "V") in signatures[
    input_host, "a"]
assert {"bottomToTop", "bottomToBottom", "topToBottom", "topToTop", "horizontalBias"}.issubset(
    found_fields["Landroidx/constraintlayout/widget/ConstraintLayout$LayoutParams;"])
inset_fields = field_types["Ltv/danmaku/bili/widget/PinnedBottomScrollingBehavior;"]
assert [name for name, kind in inset_fields.items() if kind == "I"] == ["b" if updated else "c"], "Native cached bottom-inset contract changed"
assert "tabIndicatorHeight" in found_fields["Lcom/google/android/material/tabs/TabLayout;"]
for policy in lazy_policies:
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
resource_ids = {name: "@" + value for value, name in re.findall(r"resource (0x[0-9a-f]+) (\S+)", resources)}
for resource_name in (
    "id/content_container", "id/tabs", "id/danmaku_input_parent", "id/pager",
    "id/tabs_back_board", "id/shadow_dig", "id/tabs_gradient_shadow",
):
    assert resource_name in resource_ids, resource_name
playback_layout = re.search(r"layout/theseus_united_video_details\s+\(\) \(file\) (\S+)", resources)
assert playback_layout, "Missing native playback layout"
playback_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk,
                                       "--file", playback_layout[1]], encoding="utf-8")
assert "E: com.bilibili.ship.theseus.united.widget.UnitedTabLayout" in playback_tree
assert "E: com.bilibili.ship.theseus.united.widget.UnitedViewPager" in playback_tree
assert re.search(r"layout_constraintTop_toBottomOf.*=" + resource_ids["id/tabs"], playback_tree)
assert (("Landroid/view/ViewGroup;",), "V") in signatures[native_host, "c"]
assert ((), native_host) in signatures["Lcom/bilibili/app/comment3/ui/view/CommentMainLayer;", main_getter]
assert ((), native_host) in signatures["Lcom/bilibili/app/comment3/ui/view/CommentDetailLayer;", detail_getter]
for resource_name in (
    "layout/bili_app_layout_comment2_fake_input_bar", "layout/cmt3_input_fake_bar",
    "id/fake_input_layout", "id/input", "id/emotion",
):
    assert resource_name in resource_ids, f"Comment input resource changed: {resource_name}"
for layout in ("bili_app_layout_comment2_fake_input_bar", "cmt3_input_fake_bar"):
    match_input = re.search(r"layout/" + layout + r"\s+\(\) \(file\) (\S+)", resources)
    assert match_input, f"Missing collapsed comment layout: {layout}"
    input_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk,
                                         "--file", match_input[1]], encoding="utf-8")
    assert "com.bilibili.app.comm.opus.lightpublish.input.LightPublishEdit" in input_tree
    assert resource_ids["id/fake_input_layout"] in input_tree and resource_ids["id/input"] in input_tree
for layout in ("cmt3_main_list_layer", "cmt3_comment_container_with_title"):
    floating_layout = re.search(r"layout/" + layout + r"\s+\(\) \(file\) (\S+)", resources)
    assert floating_layout, f"Missing comment host layout: {layout}"
    floating_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk,
                                            "--file", floating_layout[1]], encoding="utf-8")
    assert resource_ids["color/Bg1"] in floating_tree, "Native comment page fill changed"
    assert resource_ids["id/cmt3_fake_input_bar_container"] in floating_tree, "Missing native collapsed-bar container"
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
assert re.search(r"layout_above.*=" + resource_ids["id/cmt3_fake_input_bar_container"], reply_tree), "Reply list no longer anchors above input"
assert re.search(r"layout_below.*=" + resource_ids["id/cmt3_page_title_container"], reply_tree), "Reply title constraint changed"
assert "layout_alignParentBottom" in reply_tree
scroll_layout = re.search(r"layout/theseus_intro_scroll_button\s+\(\) \(file\) (\S+)", resources)
assert scroll_layout, "Missing native playback scroll button"
scroll_tree = subprocess.check_output([args.aapt2, "dump", "xmltree", args.apk,
                                     "--file", scroll_layout[1]], encoding="utf-8")
for name in ("button", "icon", "text"):
    assert resource_ids[f"id/{name}"] in scroll_tree, f"Missing native scroll button part: {name}"
with open(args.apk, "rb") as stream:
    digest = hashlib.file_digest(stream, "sha256").hexdigest()
print(json.dumps({"result": "PASS", "package": "tv.danmaku.bili", "version": version_name[1] if version_name else None,
                  "sha256": digest, "raw_dex_classes": len(found), "native_home_layout": match[1],
                  "cached_bottom_inset_field": "b" if updated else "c",
                  "background_draw": background_node + (".j" if updated else ".e"),
                  "runtime_verification": "not performed"}, indent=2))
