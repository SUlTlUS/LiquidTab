"""Verify reflective bridge contracts against the operator-supplied Netease APK."""
import argparse
import hashlib
import re
import struct
import subprocess
import zipfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("apk")
parser.add_argument("--aapt", required=True)
args = parser.parse_args()
required = {
    "Lcom/facebook/react/views/view/ReactViewGroup;": {
        ("updateBackgroundDrawable", ("Landroid/graphics/drawable/Drawable;",), "V"),
    },
    "Lcom/netease/cloudmusic/theme/core/ResourceRouter;": {
        ("getInstance", (), "Lcom/netease/cloudmusic/theme/core/ResourceRouter;"),
        ("isNightTheme", (), "Z"), ("isBlackTheme", (), "Z"),
    },
    "Lcom/netease/cloudmusic/theme/ui/NavigationTabLayout;": {
        ("getTabCount", (), "I"), ("getSelectedTabPosition", (), "I"),
        ("k", ("I",), "Lcom/netease/cloudmusic/theme/ui/g0;"),
        ("t", ("Lcom/netease/cloudmusic/theme/ui/g0;", "Lcom/netease/cloudmusic/theme/ui/NavigationTabLayout$d;"), "V"),
    },
    "Lcom/netease/cloudmusic/theme/ui/g0;": {
        ("l", ("Lcom/netease/cloudmusic/theme/ui/NavigationTabLayout$d;",), "V"),
        ("j", (), "Ljava/lang/String;"), ("h", (), "Landroid/view/View;"),
    },
    "Landroidx/recyclerview/widget/RecyclerView;": {
        ("dispatchOnScrolled", ("I", "I"), "V"),
    },
    "Lcom/netease/cloudmusic/activity/MainActivity;": set(),
    "Lcom/netease/cloudmusic/theme/ui/tab/MusicTabLayout;": {
        ("getTabMode", (), "I"), ("getTabGravity", (), "I"),
        ("setTabMode", ("I",), "V"), ("setTabGravity", ("I",), "V"),
        ("setTabMinWidth", ("I",), "V"),
        ("setIsUseNewMarginBetweenTab", ("Z", "I"), "V"),
        ("setIsUseNoteMarginBetweenTab", ("Z",), "V"),
    },
    "Lcom/netease/cloudmusic/service/MainProcessPlayService;": {
        ("getPlayingMusicInfo", (), "Lcom/netease/cloudmusic/meta/MusicInfo;"),
        ("getDisplayPlayingMusicList", (), "Ljava/util/ArrayList;"),
        ("getPlayingMusicList", (), "Ljava/util/ArrayList;"),
        ("getCurrentPlayIndex", (), "I"), ("getCurrentTime", (), "I"),
        ("isRealPlaying", (), "Z"),
        ("getAudioSessionId", (), "I"),
        ("togglePauseMusic", (), "V"), ("playNextMusic", (), "V"), ("playPreMusic", (), "V"),
    },
    "Lcom/netease/cloudmusic/meta/MusicInfo;": {
        ("getId", (), "J"), ("getMusicName", (), "Ljava/lang/String;"),
        ("getSingerName", (), "Ljava/lang/String;"), ("getCoverUrl", (), "Ljava/lang/String;"),
        ("getDuration", (), "I"),
    },
    "Lcom/netease/cloudmusic/meta/virtual/SimpleMusicInfo;": {
        ("getId", (), "J"), ("getMusicName", (), "Ljava/lang/String;"),
        ("getSingerName", (), "Ljava/lang/String;"), ("getCoverUrl", (), "Ljava/lang/String;"),
        ("getDuration", (), "J"),
    },
}
found = {}

def inspect(data):
    def u32(offset):
        return struct.unpack_from("<I", data, offset)[0]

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
        offset = u32(u32(60) + 4 * index)
        _, offset = uleb(offset)
        return data[offset:data.index(0, offset)].decode("utf-8", errors="replace")

    def typename(index):
        return string(u32(u32(68) + 4 * index))

    def method(index):
        offset = u32(92) + 8 * index
        proto = struct.unpack_from("<H", data, offset + 2)[0]
        proto_offset = u32(76) + 12 * proto
        parameters = u32(proto_offset + 8)
        types = tuple(typename(struct.unpack_from("<H", data, parameters + 4 + 2 * i)[0])
                      for i in range(u32(parameters))) if parameters else ()
        return string(u32(offset + 4)), types, typename(u32(proto_offset + 4))

    for index in range(u32(96)):
        offset = u32(100) + 32 * index
        name = typename(u32(offset))
        if name not in required:
            continue
        position = u32(offset + 24)
        counts = []
        for _ in range(4):
            count, position = uleb(position)
            counts.append(count)
        for _ in range(sum(counts[:2])):
            _, position = uleb(position)
            _, position = uleb(position)
        methods = set()
        for count in counts[2:]:
            index = 0
            for _ in range(count):
                delta, position = uleb(position)
                index += delta
                _, position = uleb(position)
                _, position = uleb(position)
                methods.add(method(index))
        found[name] = methods

with zipfile.ZipFile(args.apk) as archive:
    for name in archive.namelist():
        if re.fullmatch(r"classes\d*\.dex", name):
            inspect(archive.read(name))
for name, methods in required.items():
    assert name in found, f"Missing class: {name}"
    assert methods <= found[name], f"Missing method contract: {name}: {methods - found[name]}"
badging = subprocess.check_output([args.aapt, "dump", "badging", args.apk], encoding="utf-8")
package = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
assert package and package[1] == "com.netease.cloudmusic", "Unexpected target package"
manifest = subprocess.check_output([args.aapt, "dump", "xmltree", args.apk, "AndroidManifest.xml"], encoding="utf-8")
assert '"com.netease.cloudmusic.music.biz.search.activity.SearchActivity"' in manifest
resources = subprocess.check_output([args.aapt, "dump", "resources", args.apk], encoding="utf-8")
resource_names = ("title_layout", "arkViewPager", "socialRootContainer", "socialAppbarContainer",
                  "my_music_fragment_proxy_container", "rn_root_view", "tabLayoutBgView")
for name in resource_names:
    assert f":id/{name}:" in resources, f"Missing UI resource: {name}"
with open(args.apk, "rb") as stream:
    digest = hashlib.file_digest(stream, "sha256").hexdigest()
print(f"PASS: Netease {package[3]} ({package[2]}); {len(required)} classes, {sum(map(len, required.values()))} reflective method signatures, {len(resource_names)} UI resources, search activity. SHA-256={digest}")
