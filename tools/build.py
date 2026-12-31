#!/usr/bin/env python3
"""Zero-SDK APK builder for PureShop (javac 17 -> D8 -> AXML/ARSC -> zip -> uber-apk-signer)."""
import math, pathlib, shutil, struct, subprocess, sys, time, zipfile, zlib

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import axml, arsc

ROOT = pathlib.Path(__file__).resolve().parents[1]
TOOLS = ROOT / ".tools"
OUT = ROOT / "build"
PKG = "io.github.pureshop"
CORE_PKG = "io.github.pureshop.core"
SCOPES = [
    "com.taobao.taobao",
    "com.jingdong.app.mall",
    "com.xunmeng.pinduoduo",
    "com.sankuai.meituan",
    "me.ele",
]
LABEL = "PureShop"
DESC = "多购物平台净化与液态玻璃增强模块，支持淘宝 / 京东 / 拼多多 / 美团 / 淘宝闪购 (libxposed API 102，支持热重载)"
VERSION_NAME = "1.4.0"
VERSION_CODE = int(time.strftime("%m%d%H%M"))
BUILD_STAMP = time.strftime("%m%d-%H%M%S")

def make_icon_png(size=144):
    """Generate a crisp blue-cyan squircle shopping-bag icon RGBA PNG without PIL."""
    rows = []
    half = size / 2.0
    r_box = size * 0.44
    r_corner = size * 0.14
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            px, py = x + 0.5, y + 0.5
            # Signed distance to rounded square
            qx = abs(px - half) - (r_box - r_corner)
            qy = abs(py - half) - (r_box - r_corner)
            d_box = math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - r_corner
            if d_box > 0.7:
                row.extend((0, 0, 0, 0))
                continue
            cov = max(0.0, min(1.0, 0.7 - d_box))
            t = max(0.0, min(1.0, (px + py) / (2.0 * size)))
            # Smooth cobalt-to-azure gradient background
            br = int(43 + (76 - 43) * t)
            bg = int(110 + (168 - 110) * t)
            bb = int(242 + (250 - 242) * t)
            # Shopping bag body (centered white rounded rect)
            nx, ny = (px - half) / size, (py - half) / size
            in_body = (-0.22 <= nx <= 0.22) and (-0.06 <= ny <= 0.27)
            if in_body:
                bqx = abs(nx) - 0.16
                bqy = abs(ny - 0.105) - 0.105
                in_body = (math.hypot(max(bqx, 0.0), max(bqy, 0.0)) + min(max(bqx, bqy), 0.0)) <= 0.06
            # Shopping bag handle (top semicircle ring)
            hd = math.hypot(nx, ny + 0.06)
            in_handle = (ny <= -0.04) and (0.095 <= hd <= 0.145)
            if in_body or in_handle:
                # Subtle frosted glass tint inside bag
                if in_body and not in_handle:
                    fr = int(250 - 12 * (ny + 0.06) / 0.33)
                    fg = int(252 - 6 * (ny + 0.06) / 0.33)
                    fb = 255
                else:
                    fr, fg, fb = 255, 255, 255
                row.extend((fr, fg, fb, int(255 * cov)))
            else:
                # Soft glass highlight near top edge
                spec = max(0.0, 1.0 - max(0.0, py / (size * 0.45))) * 0.18
                rr = int(min(255, br + (255 - br) * spec))
                rg = int(min(255, bg + (255 - bg) * spec))
                rb = int(min(255, bb + (255 - bb) * spec))
                row.extend((rr, rg, rb, int(255 * cov)))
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
    gen_dir = OUT / "gen" / CORE_PKG.replace(".", "/")
    classes_dir = OUT / "classes"
    dex_dir = OUT / "dex"
    gen_dir.mkdir(parents=True)
    classes_dir.mkdir(parents=True)
    dex_dir.mkdir(parents=True)

    # 0. Generate BuildInfo.java with version & hot-reload stamp
    (gen_dir / "BuildInfo.java").write_text(
        f'package {CORE_PKG};\n'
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
    unsigned_apk = OUT / "PureShop-unsigned.apk"
    manifest_bytes = axml.build_manifest(PKG, VERSION_CODE, VERSION_NAME, LABEL, DESC, SCOPES)
    arsc_bytes = arsc.build_arsc(PKG, SCOPES)
    custom_icon = ROOT / "docs/ic_launcher.png"
    icon_bytes = custom_icon.read_bytes() if custom_icon.exists() else make_icon_png(144)
    mod_prop = (
        f"id={PKG}\n"
        f"name={LABEL}\n"
        f"version={VERSION_NAME}\n"
        f"versionCode={VERSION_CODE}\n"
        f"author=hyhylance\n"
        f"description={DESC}\n"
        "minApiVersion=102\n"
        "targetApiVersion=102\n"
        "staticScope=true\n"
        "autoHotReload=true\n"
    )
    java_init = f"{CORE_PKG}.MainEntry\n"
    scope_list = "\n".join(SCOPES) + "\n"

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
            "-dname", "CN=PureShop,O=Local,C=CN",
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
    final_apk = OUT / "PureShop.apk"
    shutil.copy2(signed, final_apk)
    print(f"BUILT: {final_apk} ({final_apk.stat().st_size} bytes, pkg={PKG}, version={VERSION_NAME}, code={VERSION_CODE}, stamp={BUILD_STAMP})")

if __name__ == "__main__":
    main()
