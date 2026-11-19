"""Minimal spec-compliant DEX 037 patcher for ActivityWelcomeMX.onResume()."""
import hashlib
import struct
import zipfile
import zlib
from pathlib import Path

TARGET_CLASS = "Lcom/mxtech/videoplayer/ad/ActivityWelcomeMX;"
HOOK_CLASS = "Lio/github/liquidtab/mxplayer/BottomGlass;"
HOOK_METHOD = "attach"
HOOK_ARG = "Landroid/app/Activity;"

# Dalvik opcode widths (16-bit code units) and index kinds ('S','T','F','M', or None).
# Ref: https://source.android.com/docs/core/runtime/dalvik-bytecode
INSN_WIDTH = [1] * 256
INSN_KIND = [None] * 256

def _reg():
    def s(ops, width, kind=None):
        for op in ops:
            INSN_WIDTH[op] = width
            INSN_KIND[op] = kind
    # 1-word (10x, 12x, 11n, 11x, 10t) already width=1
    # 2-word (20t, 20bc, 22x, 21t, 21s, 21h, 21c, 23x, 22b, 22t, 22s, 22c, 22cs)
    s([0x02, 0x05, 0x08], 2)  # move*/from16
    s([0x13, 0x15, 0x16, 0x19], 2)  # const/16, /high16
    s([0x1a], 2, "S")  # const-string
    s([0x1c, 0x1f, 0x20, 0x22, 0x23], 2, "T")  # const-class, check-cast, instance-of, new-instance, new-array
    s([0x29], 2)  # goto/16
    s(range(0x2d, 0x3e), 2)  # cmp*, if-*
    s(range(0x44, 0x52), 2)  # aget*, aput*
    s(range(0x52, 0x6e), 2, "F")  # iget*, iput*, sget*, sput*
    s(range(0x90, 0xb0), 2)  # binop (23x)
    # 0xb0..0xcf are /2addr (12x, 1 word)
    s(range(0xd0, 0xd8), 2)  # binop/lit16 (22s)
    s(range(0xd8, 0xe3), 2)  # binop/lit8 (22b)
    # 3-word (30t, 32x, 31i, 31t, 31c, 35c, 3rc)
    s([0x03, 0x06, 0x09], 3)  # move*/16
    s([0x14, 0x17], 3)  # const, const-wide/32
    s([0x1b], 3, "S32")  # const-string/jumbo
    s([0x24, 0x25], 3, "T")  # filled-new-array, /range
    s([0x26, 0x2a, 0x2b, 0x2c], 3)  # fill-array-data, goto/32, packed-switch, sparse-switch
    s(range(0x6e, 0x79), 3, "M")  # invoke-*, invoke-*/range (0x6e..0x72, 0x74..0x78)
    INSN_WIDTH[0x73] = 1
    INSN_KIND[0x73] = None
    # 5-word (51l)
    s([0x18], 5)  # const-wide

_reg()


def uleb128(buf: bytes, off: int) -> tuple[int, int]:
    res = 0
    shift = 0
    while True:
        b = buf[off]
        off += 1
        res |= (b & 0x7F) << shift
        if not (b & 0x80):
            return res, off
        shift += 7


def sleb128(buf: bytes, off: int) -> tuple[int, int]:
    res = 0
    shift = 0
    while True:
        b = buf[off]
        off += 1
        res |= (b & 0x7F) << shift
        shift += 7
        if not (b & 0x80):
            if b & 0x40:
                res -= 1 << shift
            return res, off


def uleb128p1(buf: bytes, off: int) -> tuple[int, int]:
    v, off = uleb128(buf, off)
    return v - 1, off


def w_uleb128(val: int) -> bytes:
    out = bytearray()
    while True:
        b = val & 0x7F
        val >>= 7
        if val:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def w_sleb128(val: int) -> bytes:
    out = bytearray()
    more = True
    while more:
        b = val & 0x7F
        val >>= 7
        if (val == 0 and (b & 0x40) == 0) or (val == -1 and (b & 0x40) != 0):
            more = False
        else:
            b |= 0x80
        out.append(b)
    return bytes(out)


def w_uleb128p1(val: int) -> bytes:
    return w_uleb128(val + 1)


def mutf8_to_utf16_units(data: bytes) -> list[int]:
    units: list[int] = []
    i = 0
    n = len(data)
    while i < n:
        a = data[i]
        if a < 0x80:
            units.append(a)
            i += 1
        elif (a & 0xE0) == 0xC0:
            b = data[i + 1]
            units.append(((a & 0x1F) << 6) | (b & 0x3F))
            i += 2
        else:
            b = data[i + 1]
            c = data[i + 2]
            units.append(((a & 0x0F) << 12) | ((b & 0x3F) << 6) | (c & 0x3F))
            i += 3
    return units


def encode_uint_minimal(val: int) -> bytes:
    if val == 0:
        return b"\x00"
    nbytes = (val.bit_length() + 7) // 8
    return val.to_bytes(nbytes, "little")


def align4(buf: bytearray) -> None:
    rem = len(buf) & 3
    if rem:
        buf.extend(b"\x00" * (4 - rem))


def parse_map(dex: bytes) -> list[tuple[int, int, int]]:
    map_off = struct.unpack_from("<I", dex, 52)[0]
    count = struct.unpack_from("<I", dex, map_off)[0]
    items = []
    for i in range(count):
        t, _, sz, off = struct.unpack_from("<HHII", dex, map_off + 4 + i * 12)
        items.append((t, sz, off))
    return items


def rewrite_encoded_value(dex: bytes, off: int, s_map, t_map, p_map, f_map, m_map) -> tuple[bytes, int]:
    hdr = dex[off]
    off += 1
    varg = (hdr >> 5) & 0x07
    vtype = hdr & 0x1F
    if vtype in (0x1E, 0x1F):  # NULL, BOOLEAN
        return bytes([hdr]), off
    if vtype == 0x1C:  # ARRAY
        arr, off = rewrite_encoded_array(dex, off, s_map, t_map, p_map, f_map, m_map)
        return bytes([hdr]) + arr, off
    if vtype == 0x1D:  # ANNOTATION
        ann, off = rewrite_encoded_annotation(dex, off, s_map, t_map, p_map, f_map, m_map)
        return bytes([hdr]) + ann, off
    size = varg + 1
    raw = dex[off:off + size]
    off += size
    if vtype in (0x15, 0x17, 0x18, 0x19, 0x1A, 0x1B):
        idx = int.from_bytes(raw, "little")
        if vtype == 0x15:
            idx = p_map[idx]
        elif vtype == 0x17:
            idx = s_map[idx]
        elif vtype == 0x18:
            idx = t_map[idx]
        elif vtype in (0x19, 0x1B):
            idx = f_map[idx]
        elif vtype == 0x1A:
            idx = m_map[idx]
        enc = encode_uint_minimal(idx)
        return bytes([((len(enc) - 1) << 5) | vtype]) + enc, off
    return bytes([hdr]) + raw, off


def rewrite_encoded_array(dex: bytes, off: int, s_map, t_map, p_map, f_map, m_map) -> tuple[bytes, int]:
    cnt, off = uleb128(dex, off)
    out = bytearray(w_uleb128(cnt))
    for _ in range(cnt):
        val, off = rewrite_encoded_value(dex, off, s_map, t_map, p_map, f_map, m_map)
        out.extend(val)
    return bytes(out), off


def rewrite_encoded_annotation(dex: bytes, off: int, s_map, t_map, p_map, f_map, m_map) -> tuple[bytes, int]:
    tidx, off = uleb128(dex, off)
    cnt, off = uleb128(dex, off)
    out = bytearray(w_uleb128(t_map[tidx]))
    out.extend(w_uleb128(cnt))
    for _ in range(cnt):
        nidx, off = uleb128(dex, off)
        val, off = rewrite_encoded_value(dex, off, s_map, t_map, p_map, f_map, m_map)
        out.extend(w_uleb128(s_map[nidx]))
        out.extend(val)
    return bytes(out), off


def rewrite_insns(words: list[int], s_map, t_map, f_map, m_map, hook_mid_new: int | None) -> list[int]:
    res = list(words)
    n = len(res)
    i = 0
    while i < n:
        w0 = res[i]
        op = w0 & 0xFF
        if w0 == 0x0100:  # packed-switch-payload
            cnt = res[i + 1]
            i += 4 + cnt * 2
            continue
        if w0 == 0x0200:  # sparse-switch-payload
            cnt = res[i + 1]
            i += 2 + cnt * 4
            continue
        if w0 == 0x0300:  # fill-array-data-payload
            ew = res[i + 1]
            sz = res[i + 2] | (res[i + 3] << 16)
            i += 4 + (ew * sz + 1) // 2
            continue
        width = INSN_WIDTH[op]
        kind = INSN_KIND[op]
        if kind == "S":
            res[i + 1] = s_map[res[i + 1]]
        elif kind == "S32":
            idx = res[i + 1] | (res[i + 2] << 16)
            idx = s_map[idx]
            res[i + 1] = idx & 0xFFFF
            res[i + 2] = (idx >> 16) & 0xFFFF
        elif kind == "T":
            res[i + 1] = t_map[res[i + 1]]
        elif kind == "F":
            res[i + 1] = f_map[res[i + 1]]
        elif kind == "M":
            res[i + 1] = m_map[res[i + 1]]
        i += width
    if hook_mid_new is not None:
        # Target is ActivityWelcomeMX.onResume()V:
        # [0..2] invoke-super {v1}, ActivityList/a->onResume()V
        # Insert right after [0..2]: invoke-static {v1}, BottomGlass->attach(Activity)V
        assert len(res) == 17 and (res[0] & 0xFF) == 0x6F and res[8] == 0x0039 and res[9] == 0x0008, res
        res = res[:3] + [0x1071, hook_mid_new, 0x0001] + res[3:]
    return res


def patch_classes7(dex: bytes) -> bytes:
    assert dex[:4] == b"dex\n", dex[:8]
    map_items = {t: (sz, off) for t, sz, off in parse_map(dex)}
    assert 0x2003 not in map_items, "Unexpected debug_info section"
    assert 0x0007 not in map_items and 0x0008 not in map_items

    s_cnt, s_off, t_cnt, t_off, p_cnt, p_off, f_cnt, f_off, m_cnt, m_off, c_cnt, c_off = struct.unpack_from("<12I", dex, 56)

    # 1. Parse strings + raw string_data items
    raw_strings: list[bytes] = []
    for i in range(s_cnt):
        so = struct.unpack_from("<I", dex, s_off + i * 4)[0]
        _, p = uleb128(dex, so)
        end = dex.index(0, p)
        raw_strings.append(dex[p:end])

    def build_string_item(mutf8: bytes, utf16_len: int) -> bytes:
        return w_uleb128(utf16_len) + mutf8 + b"\x00"

    hook_cls_bytes = HOOK_CLASS.encode("ascii")
    extra_strings = []
    if hook_cls_bytes not in raw_strings:
        extra_strings.append(hook_cls_bytes)

    all_strings: list[tuple[list[int], int, bytes]] = []
    for old_idx, sb in enumerate(raw_strings):
        all_strings.append((mutf8_to_utf16_units(sb), old_idx, sb))
    for sb in extra_strings:
        all_strings.append((mutf8_to_utf16_units(sb), -1, sb))
    all_strings.sort(key=lambda x: x[0])

    s_map = [0] * s_cnt
    str_to_new: dict[bytes, int] = {}
    new_strings: list[tuple[bytes, int]] = []
    for new_idx, (units, old_idx, sb) in enumerate(all_strings):
        if old_idx >= 0:
            s_map[old_idx] = new_idx
        str_to_new[sb] = new_idx
        new_strings.append((sb, len(units)))

    # 2. Types
    orig_types = [struct.unpack_from("<I", dex, t_off + i * 4)[0] for i in range(t_cnt)]
    type_entries: list[tuple[int, int]] = [(s_map[d], i) for i, d in enumerate(orig_types)]
    hook_cls_sidx = str_to_new[hook_cls_bytes]
    if not any(d == hook_cls_sidx for d, _ in type_entries):
        type_entries.append((hook_cls_sidx, -1))
    type_entries.sort(key=lambda x: x[0])

    t_map = [0] * t_cnt
    type_to_new: dict[int, int] = {}
    new_types: list[int] = []
    for new_idx, (d_new, old_idx) in enumerate(type_entries):
        if old_idx >= 0:
            t_map[old_idx] = new_idx
        type_to_new[d_new] = new_idx
        new_types.append(d_new)

    # 3. Protos + type_lists
    tl_cnt, tl_off = map_items[0x1001]
    old_type_lists: dict[int, list[int]] = {}
    p = tl_off
    for _ in range(tl_cnt):
        if p & 3:
            p += 4 - (p & 3)
        cnt = struct.unpack_from("<I", dex, p)[0]
        old_type_lists[p] = [t_map[struct.unpack_from("<H", dex, p + 4 + 2 * k)[0]] for k in range(cnt)]
        p += 4 + 2 * cnt

    # Keep p_map identity (protos stay sorted because type order preserves descriptor sort order)
    p_map = list(range(p_cnt))
    new_protos = []
    hook_proto_new = None
    act_tidx_new = type_to_new[str_to_new[HOOK_ARG.encode("ascii")]]
    void_tidx_new = type_to_new[str_to_new[b"V"]]
    for i in range(p_cnt):
        sh, ret, parms_off = struct.unpack_from("<III", dex, p_off + i * 12)
        sh_n = s_map[sh]
        ret_n = t_map[ret]
        new_protos.append((sh_n, ret_n, parms_off))
        if ret_n == void_tidx_new and parms_off != 0 and old_type_lists[parms_off] == [act_tidx_new]:
            hook_proto_new = i
    assert hook_proto_new is not None, "Proto (Landroid/app/Activity;)V missing"

    # 4. Fields (sorted by class_idx, name_idx, type_idx; order preserved since type/string sort order preserved!)
    new_fields = []
    for i in range(f_cnt):
        c, t, n = struct.unpack_from("<HHI", dex, f_off + i * 8)
        new_fields.append((t_map[c], t_map[t], s_map[n]))
    f_map = list(range(f_cnt))

    # 5. Methods (insert BottomGlass.attach(Activity)V into sorted method_ids)
    hook_cls_tidx_new = type_to_new[hook_cls_sidx]
    hook_name_sidx_new = str_to_new[HOOK_METHOD.encode("ascii")]
    method_entries = []
    for i in range(m_cnt):
        c, pr, n = struct.unpack_from("<HHI", dex, m_off + i * 8)
        method_entries.append(((t_map[c], s_map[n], p_map[pr]), i))
    hook_key = (hook_cls_tidx_new, hook_name_sidx_new, hook_proto_new)
    method_entries.append((hook_key, -1))
    method_entries.sort(key=lambda x: x[0])

    m_map = [0] * m_cnt
    hook_mid_new = -1
    new_methods = []
    for new_idx, ((c, n, pr), old_idx) in enumerate(method_entries):
        if old_idx >= 0:
            m_map[old_idx] = new_idx
        else:
            hook_mid_new = new_idx
        new_methods.append((c, pr, n))
    assert hook_mid_new >= 0

    # Find target ActivityWelcomeMX.onResume code_off
    target_cls_tidx_new = type_to_new[str_to_new[TARGET_CLASS.encode("ascii")]]
    on_resume_sidx_new = str_to_new[b"onResume"]
    target_code_off = -1

    class_defs_raw = [list(struct.unpack_from("<8I", dex, c_off + i * 32)) for i in range(c_cnt)]
    for cd in class_defs_raw:
        if t_map[cd[0]] == target_cls_tidx_new:
            cdo = cd[6]
            sf, p = uleb128(dex, cdo)
            if_, p = uleb128(dex, p)
            dm, p = uleb128(dex, p)
            vm, p = uleb128(dex, p)
            for _ in range(sf + if_):
                _, p = uleb128(dex, p); _, p = uleb128(dex, p)
            for _ in range(2):
                idx = 0
                cnt = dm if _ == 0 else vm
                for _k in range(cnt):
                    diff, p = uleb128(dex, p)
                    _, p = uleb128(dex, p)
                    coff, p = uleb128(dex, p)
                    idx += diff
                    c, pr, n = new_methods[m_map[idx]]
                    if n == on_resume_sidx_new:
                        target_code_off = coff
            break
    assert target_code_off > 0, "ActivityWelcomeMX.onResume not found"

    # Build data buffer cleanly after shifted index tables
    new_s_off = 112
    new_t_off = new_s_off + len(new_strings) * 4
    new_p_off = new_t_off + len(new_types) * 4
    new_f_off = new_p_off + len(new_protos) * 12
    new_m_off = new_f_off + len(new_fields) * 8
    new_c_off = new_m_off + len(new_methods) * 8
    data_start = new_c_off + len(class_defs_raw) * 32
    out = bytearray(data_start)
    map_records: list[tuple[int, int, int]] = [
        (0x0000, 1, 0),
        (0x0001, len(new_strings), new_s_off),
        (0x0002, len(new_types), new_t_off),
        (0x0003, len(new_protos), new_p_off),
        (0x0004, len(new_fields), new_f_off),
        (0x0005, len(new_methods), new_m_off),
        (0x0006, len(class_defs_raw), new_c_off),
    ]

    # A. string_data_item (0x2002)
    sd_start = len(out)
    new_str_offsets = []
    for sb, u16_len in new_strings:
        new_str_offsets.append(len(out))
        out.extend(build_string_item(sb, u16_len))
    map_records.append((0x2002, len(new_strings), sd_start))

    # B. type_list (0x1001)
    align4(out)
    tl_start = len(out)
    tl_off_map: dict[int, int] = {0: 0}
    for old_off, tids in old_type_lists.items():
        align4(out)
        tl_off_map[old_off] = len(out)
        out.extend(struct.pack("<I", len(tids)))
        for tid in tids:
            out.extend(struct.pack("<H", tid))
        if len(tids) & 1:
            out.extend(b"\x00\x00")
    map_records.append((0x1001, len(old_type_lists), tl_start))

    # C. encoded_array_item (0x2005)
    ea_off_map: dict[int, int] = {0: 0}
    if 0x2005 in map_items:
        ea_cnt, ea_off = map_items[0x2005]
        ea_start = len(out)
        p = ea_off
        for _ in range(ea_cnt):
            old_item_off = p
            ea_off_map[old_item_off] = len(out)
            enc, p = rewrite_encoded_array(dex, p, s_map, t_map, p_map, f_map, m_map)
            out.extend(enc)
        map_records.append((0x2005, ea_cnt, ea_start))

    # D. annotation_item (0x2004)
    ann_off_map: dict[int, int] = {}
    if 0x2004 in map_items:
        ann_cnt, ann_off = map_items[0x2004]
        ann_start = len(out)
        p = ann_off
        for _ in range(ann_cnt):
            old_item_off = p
            ann_off_map[old_item_off] = len(out)
            vis = dex[p]
            enc, p = rewrite_encoded_annotation(dex, p + 1, s_map, t_map, p_map, f_map, m_map)
            out.append(vis)
            out.extend(enc)
        map_records.append((0x2004, ann_cnt, ann_start))

    # E. annotation_set_item (0x1003)
    aset_off_map: dict[int, int] = {0: 0}
    if 0x1003 in map_items:
        aset_cnt, aset_off = map_items[0x1003]
        align4(out)
        aset_start = len(out)
        p = aset_off
        for _ in range(aset_cnt):
            if p & 3:
                p += 4 - (p & 3)
            old_item_off = p
            align4(out)
            aset_off_map[old_item_off] = len(out)
            cnt = struct.unpack_from("<I", dex, p)[0]
            out.extend(struct.pack("<I", cnt))
            for k in range(cnt):
                ao = struct.unpack_from("<I", dex, p + 4 + 4 * k)[0]
                out.extend(struct.pack("<I", ann_off_map[ao]))
            p += 4 + 4 * cnt
        map_records.append((0x1003, aset_cnt, aset_start))

    # F. annotation_set_ref_list (0x1002)
    aref_off_map: dict[int, int] = {0: 0}
    if 0x1002 in map_items:
        aref_cnt, aref_off = map_items[0x1002]
        align4(out)
        aref_start = len(out)
        p = aref_off
        for _ in range(aref_cnt):
            if p & 3:
                p += 4 - (p & 3)
            old_item_off = p
            align4(out)
            aref_off_map[old_item_off] = len(out)
            cnt = struct.unpack_from("<I", dex, p)[0]
            out.extend(struct.pack("<I", cnt))
            for k in range(cnt):
                aso = struct.unpack_from("<I", dex, p + 4 + 4 * k)[0]
                out.extend(struct.pack("<I", aset_off_map[aso]))
            p += 4 + 4 * cnt
        map_records.append((0x1002, aref_cnt, aref_start))

    # G. annotations_directory_item (0x2006)
    adir_off_map: dict[int, int] = {0: 0}
    if 0x2006 in map_items:
        adir_cnt, adir_off = map_items[0x2006]
        align4(out)
        adir_start = len(out)
        p = adir_off
        for _ in range(adir_cnt):
            if p & 3:
                p += 4 - (p & 3)
            old_item_off = p
            align4(out)
            adir_off_map[old_item_off] = len(out)
            cls_ann, fs, ms, ps = struct.unpack_from("<4I", dex, p)
            p += 16
            out.extend(struct.pack("<4I", aset_off_map[cls_ann], fs, ms, ps))
            for _k in range(fs):
                fidx, ao = struct.unpack_from("<II", dex, p); p += 8
                out.extend(struct.pack("<II", f_map[fidx], aset_off_map[ao]))
            for _k in range(ms):
                midx, ao = struct.unpack_from("<II", dex, p); p += 8
                out.extend(struct.pack("<II", m_map[midx], aset_off_map[ao]))
            for _k in range(ps):
                midx, ao = struct.unpack_from("<II", dex, p); p += 8
                out.extend(struct.pack("<II", m_map[midx], aref_off_map[ao]))
        map_records.append((0x2006, adir_cnt, adir_start))

    # H. code_item (0x2001)
    code_cnt, code_off = map_items[0x2001]
    align4(out)
    code_start = len(out)
    code_off_map: dict[int, int] = {0: 0}
    p = code_off
    for _ in range(code_cnt):
        if p & 3:
            p += 4 - (p & 3)
        old_item_off = p
        align4(out)
        code_off_map[old_item_off] = len(out)
        regs, ins, outs, tries, dbg_off, insns_sz = struct.unpack_from("<HHHHII", dex, p)
        assert dbg_off == 0
        words = list(struct.unpack_from(f"<{insns_sz}H", dex, p + 16))
        p += 16 + insns_sz * 2
        if tries > 0 and (insns_sz & 1):
            p += 2
        new_words = rewrite_insns(words, s_map, t_map, f_map, m_map, hook_mid_new if old_item_off == target_code_off else None)
        out.extend(struct.pack("<HHHHII", regs, ins, outs, tries, 0, len(new_words)))
        out.extend(struct.pack(f"<{len(new_words)}H", *new_words))
        if tries > 0:
            if len(new_words) & 1:
                out.extend(b"\x00\x00")
            tries_bytes = dex[p:p + tries * 8]
            p += tries * 8
            out.extend(tries_bytes)
            hc_base = p
            h_cnt, p = uleb128(dex, p)
            out.extend(w_uleb128(h_cnt))
            for _h in range(h_cnt):
                sz, p = sleb128(dex, p)
                out.extend(w_sleb128(sz))
                for _t in range(abs(sz)):
                    tidx, p = uleb128(dex, p)
                    addr, p = uleb128(dex, p)
                    out.extend(w_uleb128(t_map[tidx]))
                    out.extend(w_uleb128(addr))
                if sz <= 0:
                    catch_all, p = uleb128(dex, p)
                    out.extend(w_uleb128(catch_all))
    map_records.append((0x2001, code_cnt, code_start))

    # I. class_data_item (0x2000)
    cd_cnt, cd_off = map_items[0x2000]
    cd_start = len(out)
    cd_off_map: dict[int, int] = {0: 0}
    p = cd_off
    for _ in range(cd_cnt):
        old_item_off = p
        cd_off_map[old_item_off] = len(out)
        sf, p = uleb128(dex, p)
        if_, p = uleb128(dex, p)
        dm, p = uleb128(dex, p)
        vm, p = uleb128(dex, p)
        out.extend(w_uleb128(sf) + w_uleb128(if_) + w_uleb128(dm) + w_uleb128(vm))
        for count in (sf, if_):
            idx = 0
            new_prev = 0
            for _k in range(count):
                diff, p = uleb128(dex, p)
                acc, p = uleb128(dex, p)
                idx += diff
                nidx = f_map[idx]
                out.extend(w_uleb128(nidx - new_prev) + w_uleb128(acc))
                new_prev = nidx
        for count in (dm, vm):
            idx = 0
            entries = []
            for _k in range(count):
                diff, p = uleb128(dex, p)
                acc, p = uleb128(dex, p)
                coff, p = uleb128(dex, p)
                idx += diff
                entries.append((m_map[idx], acc, code_off_map[coff]))
            # Sorting guard in case method_id insertion kept order (it did, since m_map is strictly monotonic)
            entries.sort(key=lambda e: e[0])
            new_prev = 0
            for nidx, acc, ncoff in entries:
                out.extend(w_uleb128(nidx - new_prev) + w_uleb128(acc) + w_uleb128(ncoff))
                new_prev = nidx
    map_records.append((0x2000, cd_cnt, cd_start))

    # J. map_list (0x1000)
    align4(out)
    new_map_off = len(out)
    map_records.append((0x1000, 1, new_map_off))
    out.extend(struct.pack("<I", len(map_records)))
    for t, sz, off in map_records:
        out.extend(struct.pack("<HHII", t, 0, sz, off))

    # Populate header + index tables
    file_size = len(out)
    data_size = file_size - data_start
    out[:112] = dex[:112]
    struct.pack_into("<II", out, 32, file_size, 112)
    struct.pack_into("<IIII", out, 40, 0x12345678, 0, 0, new_map_off)
    struct.pack_into("<IIIIIIIIIIIIII", out, 56,
                     len(new_strings), new_s_off,
                     len(new_types), new_t_off,
                     len(new_protos), new_p_off,
                     len(new_fields), new_f_off,
                     len(new_methods), new_m_off,
                     len(class_defs_raw), new_c_off,
                     data_size, data_start)

    for i, off in enumerate(new_str_offsets):
        struct.pack_into("<I", out, new_s_off + i * 4, off)
    for i, d in enumerate(new_types):
        struct.pack_into("<I", out, new_t_off + i * 4, d)
    for i, (sh, ret, parms_off) in enumerate(new_protos):
        struct.pack_into("<III", out, new_p_off + i * 12, sh, ret, tl_off_map[parms_off])
    for i, (c, t, n) in enumerate(new_fields):
        struct.pack_into("<HHI", out, new_f_off + i * 8, c, t, n)
    for i, (c, pr, n) in enumerate(new_methods):
        struct.pack_into("<HHI", out, new_m_off + i * 8, c, pr, n)
    for i, cd in enumerate(class_defs_raw):
        cls_i, acc, sup_i, if_o, src_i, ann_o, cdata_o, sval_o = cd
        sup_new = 0xFFFFFFFF if sup_i == 0xFFFFFFFF else t_map[sup_i]
        src_new = 0xFFFFFFFF if src_i == 0xFFFFFFFF else s_map[src_i]
        struct.pack_into("<8I", out, new_c_off + i * 32,
                         t_map[cls_i], acc, sup_new, tl_off_map[if_o],
                         src_new, adir_off_map[ann_o], cd_off_map[cdata_o], ea_off_map[sval_o])

    sha1 = hashlib.sha1(out[32:]).digest()
    out[12:32] = sha1
    adler = zlib.adler32(out[12:]) & 0xFFFFFFFF
    struct.pack_into("<I", out, 8, adler)
    return bytes(out)


if __name__ == "__main__":
    import sys
    src = Path(sys.argv[1])
    dst = Path(sys.argv[2])
    with zipfile.ZipFile(src) as z:
        raw = z.read("classes7.dex")
    patched = patch_classes7(raw)
    dst.write_bytes(patched)
    print(f"Patched classes7.dex: {len(raw)} -> {len(patched)} bytes")
