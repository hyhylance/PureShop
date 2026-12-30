#!/usr/bin/env python3
"""Minimal resources.arsc builder for PureShop (multi-app xposed_scope array + ic_launcher drawable)."""
import struct
from axml import RES_STRING_POOL_TYPE, TYPE_STRING, chunk, string_pool, u16, u32

RES_TABLE_TYPE = 0x0002
RES_TABLE_PACKAGE_TYPE = 0x0200
RES_TABLE_TYPE_TYPE = 0x0201
RES_TABLE_TYPE_SPEC_TYPE = 0x0202
FLAG_COMPLEX = 0x0001

def type_spec(tid, count):
    return chunk(RES_TABLE_TYPE_SPEC_TYPE, 16, struct.pack("<BBH", tid, 0, 0) + u32(count) + u32(0) * count)

def type_chunk(tid, entries):
    offsets, data = b"", b""
    for e in entries:
        offsets += u32(len(data))
        data += e
    cfg = u32(28) + b"\x00" * 24
    hsz = 8 + 1 + 1 + 2 + 4 + 4 + len(cfg)
    body = struct.pack("<BBH", tid, 0, 0) + u32(len(entries)) + u32(hsz + len(offsets)) + cfg + offsets + data
    return chunk(RES_TABLE_TYPE_TYPE, hsz, body)

def build_arsc(package, scope_pkgs):
    if isinstance(scope_pkgs, str):
        scope_pkgs = [scope_pkgs]
    icon_path = "res/drawable-nodpi/ic_launcher.png"
    global_pool = string_pool(list(scope_pkgs) + [icon_path])
    type_strings = string_pool(["array", "drawable"])
    key_strings = string_pool(["xposed_scope", "ic_launcher"])

    hsz = 288
    pname = package.encode("utf-16-le")
    pname += b"\x00" * (256 - len(pname))
    pkg_body = (
        u32(0x7F) + pname
        + u32(hsz) + u32(2)
        + u32(hsz + len(type_strings)) + u32(2)
        + u32(0)
        + type_strings + key_strings
    )
    # type 1: array (0x7f010000 = xposed_scope) with N package strings
    arr_entry = u16(16) + u16(FLAG_COMPLEX) + u32(0) + u32(0) + u32(len(scope_pkgs))
    for i in range(len(scope_pkgs)):
        arr_entry += u32(0x01000000 + i) + u16(8) + struct.pack("<BB", 0, TYPE_STRING) + u32(i)
    pkg_body += type_spec(1, 1) + type_chunk(1, [arr_entry])
    # type 2: drawable (0x7f020000 = ic_launcher)
    icon_idx = len(scope_pkgs)
    drw_entry = u16(8) + u16(0) + u32(1) + u16(8) + struct.pack("<BB", 0, TYPE_STRING) + u32(icon_idx)
    pkg_body += type_spec(2, 1) + type_chunk(2, [drw_entry])

    pkg = chunk(RES_TABLE_PACKAGE_TYPE, hsz, pkg_body)
    return chunk(RES_TABLE_TYPE, 12, u32(1) + global_pool + pkg)
