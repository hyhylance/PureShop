#!/usr/bin/env python3
"""Minimal Android binary XML (AXML) generator for PureShop AndroidManifest.xml."""
import struct

RES_XML_TYPE = 0x0003
RES_STRING_POOL_TYPE = 0x0001
RES_XML_RESOURCE_MAP_TYPE = 0x0180
RES_XML_START_NAMESPACE_TYPE = 0x0100
RES_XML_END_NAMESPACE_TYPE = 0x0101
RES_XML_START_ELEMENT_TYPE = 0x0102
RES_XML_END_ELEMENT_TYPE = 0x0103

TYPE_REFERENCE = 0x01
TYPE_STRING = 0x03
TYPE_INT_DEC = 0x10
TYPE_INT_BOOLEAN = 0x12

ANDROID_NS = "http://schemas.android.com/apk/res/android"

ATTR_IDS = {
    "label": 0x01010001,
    "icon": 0x01010002,
    "name": 0x01010003,
    "exported": 0x01010010,
    "authorities": 0x01010018,
    "value": 0x01010024,
    "resource": 0x01010025,
    "minSdkVersion": 0x0101020C,
    "versionCode": 0x0101021B,
    "versionName": 0x0101021C,
    "targetSdkVersion": 0x01010270,
    "allowBackup": 0x01010280,
}

def u16(v): return struct.pack("<H", v)
def u32(v): return struct.pack("<I", v)
def chunk(t, hsz, body): return u16(t) + u16(hsz) + u32(8 + len(body)) + body

class Pool:
    def __init__(self):
        self.items = []
        self.index = {}
    def get(self, s):
        if s not in self.index:
            self.index[s] = len(self.items)
            self.items.append(s)
        return self.index[s]

def string_pool(strings):
    offsets, data = b"", b""
    for s in strings:
        offsets += u32(len(data))
        raw = s.encode("utf-16-le")
        n = len(raw) // 2
        if n > 0x7FFF:
            data += u16(0x8000 | (n >> 16)) + u32(n & 0xFFFF)
        else:
            data += u16(n)
        data += raw + b"\x00\x00"
    while len(data) % 4:
        data += b"\x00"
    starts = 28 + len(offsets)
    body = u32(len(strings)) + u32(0) + u32(0) + u32(starts) + u32(0) + offsets + data
    return chunk(RES_STRING_POOL_TYPE, 28, body)

class AxmlBuilder:
    def __init__(self):
        self.pool = Pool()
        for name, _ in sorted(ATTR_IDS.items(), key=lambda kv: kv[1]):
            self.pool.get(name)
        self.out = b""
        self.stack = []

    def attr(self, name, val, is_str=True):
        if name not in ATTR_IDS:
            raise KeyError(name)
        ns = self.pool.get(ANDROID_NS)
        nm = self.pool.get(name)
        if is_str:
            idx = self.pool.get(str(val))
            return (ns, nm, idx, TYPE_STRING, idx)
        dtype = TYPE_INT_BOOLEAN if isinstance(val, bool) else TYPE_INT_DEC
        ival = (1 if val else 0) if isinstance(val, bool) else int(val)
        return (ns, nm, 0xFFFFFFFF, dtype, ival)

    def ref(self, name, rid):
        ns = self.pool.get(ANDROID_NS)
        nm = self.pool.get(name)
        return (ns, nm, 0xFFFFFFFF, TYPE_REFERENCE, rid)

    def open(self, tag, attrs=()):
        idx = self.pool.get(tag)
        self.stack.append(idx)
        ext = u32(0xFFFFFFFF) + u32(idx) + u16(0x14) + u16(0x14) + u16(len(attrs)) + u16(0) * 3
        body = u32(0xFFFFFFFF) + u32(0xFFFFFFFF) + ext
        for ns, nm, raw, dt, data in attrs:
            body += u32(ns) + u32(nm) + u32(raw) + u16(8) + struct.pack("<BB", 0, dt) + u32(data & 0xFFFFFFFF)
        self.out += chunk(RES_XML_START_ELEMENT_TYPE, 16, body)

    def close(self):
        idx = self.stack.pop()
        self.out += chunk(RES_XML_END_ELEMENT_TYPE, 16, u32(0xFFFFFFFF) * 3 + u32(idx))

    def simple(self, tag, attrs=()):
        self.open(tag, attrs)
        self.close()

    def build(self):
        pre = self.pool.get("android")
        uri = self.pool.get(ANDROID_NS)
        rm = chunk(RES_XML_RESOURCE_MAP_TYPE, 8, b"".join(u32(i) for i in sorted(ATTR_IDS.values())))
        ns_start = chunk(RES_XML_START_NAMESPACE_TYPE, 16, u32(0xFFFFFFFF) * 2 + u32(pre) + u32(uri))
        ns_end = chunk(RES_XML_END_NAMESPACE_TYPE, 16, u32(0xFFFFFFFF) * 2 + u32(pre) + u32(uri))
        return chunk(RES_XML_TYPE, 8, string_pool(self.pool.items) + rm + ns_start + self.out + ns_end)

def build_manifest(package, version_code, version_name, label, description, scope_pkgs):
    if isinstance(scope_pkgs, str):
        scope_pkgs = [scope_pkgs]
    b = AxmlBuilder()
    b.open("manifest", [
        (0xFFFFFFFF, b.pool.get("package"), b.pool.get(package), TYPE_STRING, b.pool.get(package)),
        b.attr("versionCode", version_code, False),
        b.attr("versionName", version_name),
    ])
    b.simple("uses-sdk", [
        b.attr("minSdkVersion", 26, False),
        b.attr("targetSdkVersion", 34, False),
    ])
    b.open("queries")
    for sp in scope_pkgs:
        b.simple("package", [b.attr("name", sp)])
    b.close()
    b.open("application", [
        b.attr("label", label),
        b.ref("icon", 0x7F020000),
        b.attr("allowBackup", False, False),
    ])
    b.simple("meta-data", [b.attr("name", "xposedmodule"), b.attr("value", "true")])
    b.simple("meta-data", [b.attr("name", "xposeddescription"), b.attr("value", description)])
    b.simple("meta-data", [b.attr("name", "xposedminversion"), b.attr("value", "102")])
    b.simple("meta-data", [b.attr("name", "xposedscope"), b.ref("resource", 0x7F010000)])
    b.simple("provider", [
        b.attr("name", "io.github.libxposed.service.XposedProvider"),
        b.attr("authorities", f"{package}.XposedService"),
        b.attr("exported", True, False),
    ])
    b.close()
    b.close()
    return b.build()
