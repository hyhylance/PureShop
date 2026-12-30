#!/usr/bin/env python3
"""Zero-SDK APK builder for TaoCoinX (javac 17 -> D8 -> AXML/ARSC -> zip -> uber-apk-signer)."""
import pathlib, shutil, struct, subprocess, sys, time, zipfile, zlib

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import axml, arsc

ROOT = pathlib.Path(__file__).resolve().parents[1]
TOOLS = ROOT / ".tools"
OUT = ROOT / "build"
PKG = "io.github.huyang.taocoinx"
SCOPE = "com.taobao.taobao"
LABEL = "TaoCoinX"
DESC = "淘宝净化与增强模块 (libxposed API 102，支持热重载)"
VERSION_NAME = "0.4.2"
VERSION_CODE = int(time.strftime("%m%d%H%M"))
BUILD_STAMP = time.strftime("%m%d-%H%M%S")

def make_coin_png(size=96):
    """Generate a simple gold emblem RGBA PNG without PIL."""
    cx = cy = size / 2.0
    r_outer = size * 0.44
    r_inner = size * 0.34
    hole = size * 0.14
    rows = []
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            dx, dy = x + 0.5 - cx, y + 0.5 - cy
            d = (dx * dx + dy * dy) ** 0.5
            if d > r_outer:
                row.extend((0, 0, 0, 0))
            elif abs(dx) < hole and abs(dy) < hole:
                row.extend((255, 248, 225, 255))
            elif d > r_inner:
                row.extend((245, 158, 11, 255))
            else:
                row.extend((255, 193, 7, 255))
        rows.append(bytes(row))
    raw = b"".join(rows)
    def png_chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    ihdr = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + png_chunk(b"IHDR", ihdr) + png_chunk(b"IDAT", zlib.compress(raw, 9)) + png_chunk(b"IEND", b"")

def run(cmd):
    print("+", " ".join(str(c) for c in cmd))
    subprocess.run([str(c) for c in cmd], check=True)

def main():
    if OUT.exists():
        shutil.rmtree(OUT)
    gen_dir = OUT / "gen" / "io/github/huyang/taocoinx"
    classes_dir = OUT / "classes"
    dex_dir = OUT / "dex"
    gen_dir.mkdir(parents=True)
    classes_dir.mkdir(parents=True)
    dex_dir.mkdir(parents=True)

    # 0. Generate BuildInfo.java with version & hot-reload stamp
    (gen_dir / "BuildInfo.java").write_text(
        f'package {PKG};\n'
        'public final class BuildInfo {\n'
        f'    public static final String VERSION_NAME = "{VERSION_NAME}";\n'
        f'    public static final int VERSION_CODE = {VERSION_CODE};\n'
        f'    public static final String BUILD_STAMP = "{BUILD_STAMP}";\n'
        '    private BuildInfo() {}\n'
        '}\n',
        encoding="utf-8",
    )

    # 1. Compile Java sources
    java_files = sorted((ROOT / "app/src/main/java").rglob("*.java")) + [gen_dir / "BuildInfo.java"]
    cp = ":".join([
        str(TOOLS / "android-all.jar"),
        str(TOOLS / "lxaar/classes.jar"),
        str(TOOLS / "lxsvc/classes.jar"),
    ])
    run(["javac", "--release", "17", "-encoding", "UTF-8", "-Xlint:-options", "-cp", cp, "-d", classes_dir] + java_files)

    # 2. Dex our classes + libxposed service provider (XposedProvider is referenced in manifest)
    lxsvc_dir = OUT / "lxsvc_cls"
    lxsvc_dir.mkdir()
    with zipfile.ZipFile(TOOLS / "lxsvc/classes.jar") as z:
        z.extractall(lxsvc_dir)
    all_classes = sorted(classes_dir.rglob("*.class")) + sorted(lxsvc_dir.rglob("*.class"))
    run([
        "java", "-cp", str(TOOLS / "r8.jar"),
        "com.android.tools.r8.D8",
        "--min-api", "26",
        "--lib", str(TOOLS / "android-all.jar"),
        "--classpath", str(TOOLS / "lxaar/classes.jar"),
        "--output", str(dex_dir),
    ] + all_classes)

    # 3. Package unsigned APK
    unsigned_apk = OUT / "TaoCoinX-unsigned.apk"
    manifest_bytes = axml.build_manifest(PKG, VERSION_CODE, VERSION_NAME, LABEL, DESC, SCOPE)
    arsc_bytes = arsc.build_arsc(PKG, SCOPE)
    icon_bytes = make_coin_png(96)
    mod_prop = "minApiVersion=102\ntargetApiVersion=102\nstaticScope=true\nautoHotReload=true\n"
    java_init = f"{PKG}.MainEntry\n"
    scope_list = f"{SCOPE}\n"

    with zipfile.ZipFile(unsigned_apk, "w") as z:
        def write_entry(name, data, compress=zipfile.ZIP_DEFLATED):
            zi = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
            zi.compress_type = compress
            z.writestr(zi, data)
        write_entry("AndroidManifest.xml", manifest_bytes)
        write_entry("classes.dex", (dex_dir / "classes.dex").read_bytes())
        write_entry("resources.arsc", arsc_bytes, zipfile.ZIP_STORED)
        write_entry("res/drawable-nodpi/ic_launcher.png", icon_bytes, zipfile.ZIP_STORED)
        write_entry("META-INF/xposed/java_init.list", java_init.encode("utf-8"))
        write_entry("META-INF/xposed/module.prop", mod_prop.encode("utf-8"))
        write_entry("META-INF/xposed/scope.list", scope_list.encode("utf-8"))

    # 4. Sign APK with persistent local keystore so upgrades/hot-reload keep identical signature
    ks = ROOT / "tools/local.jks"
    if not ks.exists():
        run([
            "keytool", "-genkeypair", "-v",
            "-keystore", ks,
            "-storepass", "android",
            "-alias", "taocoinx",
            "-keypass", "android",
            "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "10000",
            "-dname", "CN=TaoCoinX,O=Local,C=CN",
        ])
    signed_dir = OUT / "signed"
    signed_dir.mkdir()
    run([
        "java", "-jar", str(TOOLS / "signer.jar"),
        "-a", str(unsigned_apk),
        "-o", str(signed_dir),
        "--ks", str(ks),
        "--ksAlias", "taocoinx",
        "--ksPass", "android",
        "--ksKeyPass", "android",
    ])
    signed = next(signed_dir.glob("*.apk"))
    final_apk = OUT / "TaoCoinX.apk"
    shutil.copy2(signed, final_apk)
    print(f"BUILT: {final_apk} ({final_apk.stat().st_size} bytes, version={VERSION_NAME}, code={VERSION_CODE}, stamp={BUILD_STAMP})")

if __name__ == "__main__":
    main()
