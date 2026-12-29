package io.github.huyang.taocoinx;

import android.app.Activity;
import android.content.Context;
import android.util.Log;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared runtime state, preference keys, ring logger, and optional bounded JSONL diagnostic writer.
 */
public final class State {
    public static final String TAG = "TaoCoinX";
    public static final String TARGET_PKG = "com.taobao.taobao";

    // Enhancement & purification switches
    public static final String KEY_SKIP_SPLASH = "skip_splash";
    public static final String KEY_SKIP_SHAKE = "skip_shake";
    public static final String KEY_SKIP_UPGRADE = "skip_upgrade";
    public static final String KEY_BLOCK_TRACK = "block_track";
    public static final String KEY_BLOCK_UTDID = "block_utdid";
    public static final String KEY_POP_BLOCK_ENABLED = "pop_block_enabled";
    public static final String KEY_POP_KEYWORDS = "pop_keywords";
    public static final String KEY_HIDE_TAB_BADGE = "hide_tab_badge";
    public static final String KEY_HIDDEN_TABS = "hidden_tabs";
    public static final String KEY_PHOTO_ORIGIN = "photo_origin";
    public static final String KEY_HIDE_MTB_RECOMMEND = "hide_mtb_recommend";
    public static final String KEY_HIDE_MTB_COMMUNITY = "hide_mtb_community";
    public static final String KEY_BLOCK_BACK_REFRESH = "block_back_refresh";
    public static final String KEY_HOME_BACK_DIALOG = "home_back_dialog";

    // UI & debug switches
    public static final String KEY_FLOAT_ENABLED = "float_enabled";
    public static final String KEY_FLOAT_GLASS = "float_glass";
    public static final String KEY_DIALOG_GLASS = "dialog_glass";
    public static final String KEY_THEME_MODE = "theme_mode"; // "system" | "light" | "dark"
    public static final String KEY_ADVANCED_UNLOCKED = "advanced_unlocked";
    public static final String KEY_FLOAT_X = "float_x";
    public static final String KEY_FLOAT_Y = "float_y";
    public static final String KEY_CAPTURE_ENABLED = "capture_enabled";
    public static final String KEY_CAPTURE_ALL = "capture_all";

    // Floating liquid-glass bottom bar
    public static final String KEY_FLOATING_BAR_ENABLED = "floating_bar_enabled";
    public static final String KEY_FLOATING_BAR_WIDTH = "fb_width";
    public static final String KEY_FLOATING_BAR_HEIGHT = "fb_height";
    public static final String KEY_FLOATING_BAR_GAP = "fb_gap";
    public static final String KEY_FLOATING_BAR_CAPSULE = "fb_capsule";
    public static final String KEY_FLOATING_BAR_BLUR = "fb_blur";
    public static final String KEY_FLOATING_BAR_REFRACTION = "fb_refraction";
    public static final String KEY_FLOATING_BAR_TINT = "fb_tint";
    public static final String KEY_FLOATING_BAR_HIGHLIGHT = "fb_highlight";
    public static final String KEY_FLOATING_BAR_SHADOW = "fb_shadow";
    public static final String KEY_FLOATING_BAR_SPEED = "fb_speed";
    public static final String KEY_FLOATING_BAR_DRAG = "fb_drag";
    public static final String KEY_FLOATING_BAR_TILT = "fb_tilt";
    public static final String KEY_FLOATING_BAR_PRESS = "fb_press";
    public static final String KEY_FLOATING_BAR_HAPTICS = "fb_haptics";

    private static final long MAX_CAPTURE_BYTES = 16L * 1024L * 1024L;
    private static final int MAX_RING_LINES = 250;

    public static volatile ClassLoader classLoader;
    public static volatile Context appContext;
    public static volatile Object mtopInstance;
    public static volatile String processName = "";
    public static volatile boolean isMainProcess = false;
    public static volatile WeakReference<Activity> currentActivity = new WeakReference<>(null);
    public static volatile String cmdToken = "";

    public static final AtomicInteger hookCount = new AtomicInteger(0);
    public static final AtomicInteger reloadCount = new AtomicInteger(0);
    public static final AtomicInteger reqTapCount = new AtomicInteger(0);
    public static final AtomicInteger respTapCount = new AtomicInteger(0);
    public static final AtomicInteger wvTapCount = new AtomicInteger(0);
    public static final AtomicInteger captureHitCount = new AtomicInteger(0);
    public static final AtomicBoolean captureEnabled = new AtomicBoolean(false);
    public static final AtomicBoolean captureAll = new AtomicBoolean(false);

    private static final ArrayDeque<String> RING = new ArrayDeque<>();
    private static final ExecutorService IO_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "TaoCoinX-IO");
        t.setDaemon(true);
        return t;
    });

    private State() {}

    public static void loadConfig(Context ctx) {
        if (ctx == null) return;
        captureEnabled.set(PrefsStore.getBool(ctx, KEY_CAPTURE_ENABLED, false));
        captureAll.set(PrefsStore.getBool(ctx, KEY_CAPTURE_ALL, false));
        initCmdToken(ctx);
    }

    private static void initCmdToken(Context ctx) {
        File f = new File(PrefsStore.dir(ctx), "cmd_token");
        if (f.exists() && f.length() >= 16) {
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] buf = new byte[(int) Math.min(f.length(), 128)];
                int n = fis.read(buf);
                if (n > 0) {
                    String s = new String(buf, 0, n, StandardCharsets.UTF_8).trim();
                    if (s.length() >= 16) {
                        cmdToken = s;
                        return;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        byte[] rnd = new byte[16];
        new SecureRandom().nextBytes(rnd);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : rnd) sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        cmdToken = sb.toString();
        try (FileOutputStream fos = new FileOutputStream(f, false)) {
            fos.write(cmdToken.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        } catch (Throwable ignored) {
        }
    }

    public static void log(String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = ts + " " + msg;
        Log.i(TAG, msg);
        synchronized (RING) {
            RING.addLast(line);
            while (RING.size() > MAX_RING_LINES) RING.removeFirst();
        }
        final Context ctx = appContext;
        if (ctx != null) {
            IO_EXEC.execute(() -> {
                try {
                    File f = new File(PrefsStore.dir(ctx), "taocoinx.log");
                    if (f.exists() && f.length() > 1024 * 1024) {
                        File old = new File(PrefsStore.dir(ctx), "taocoinx.log.old");
                        if (old.exists()) //noinspection ResultOfMethodCallIgnored
                            old.delete();
                        //noinspection ResultOfMethodCallIgnored
                        f.renameTo(old);
                    }
                    try (FileOutputStream fos = new FileOutputStream(f, true)) {
                        fos.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                    }
                } catch (Throwable ignored) {
                }
            });
        }
    }

    public static List<String> recentLogs() {
        synchronized (RING) {
            return new ArrayList<>(RING);
        }
    }

    public static boolean isSensitiveHeader(String key) {
        if (key == null) return false;
        String k = key.toLowerCase(Locale.US);
        return k.equals("x-sign") || k.equals("x-sgext") || k.equals("x-mini-wua")
            || k.equals("x-umt") || k.equals("x-requestsign") || k.equals("x-simplex")
            || k.equals("x-t") || k.equals("x-sid") || k.equals("cookie")
            || k.equals("wua") || k.equals("authorization") || k.equals("x-sufei-token")
            || k.equals("x-uid") || k.equals("x-utdid") || k.equals("x-devid");
    }

    public static boolean isCoinOrUiRelevant(String api, String dataOrUrl) {
        String a = api == null ? "" : api.toLowerCase(Locale.US);
        String d = dataOrUrl == null ? "" : dataOrUrl.toLowerCase(Locale.US);
        String[] kws = {
            "splash", "boot", "upgrade", "update", "poplayer", "pop.", "redpoint",
            "nav", "tab", "awesome", "detail", "coin", "tjb", "tmtjb", "coingame"
        };
        for (String kw : kws) {
            if (a.contains(kw)) return true;
        }
        return d.contains("tmtjb") || d.contains("splash") || d.contains("poplayer");
    }

    public static void recordCapture(final JSONObject entry, final boolean relevant) {
        if (!captureEnabled.get()) return;
        if (!relevant && !captureAll.get()) return;
        captureHitCount.incrementAndGet();
        final Context ctx = appContext;
        if (ctx == null) return;
        final String line = entry.toString() + "\n";
        IO_EXEC.execute(() -> {
            try {
                File f = new File(PrefsStore.dir(ctx), "mtop_capture.jsonl");
                if (f.exists() && f.length() > MAX_CAPTURE_BYTES) {
                    File old = new File(PrefsStore.dir(ctx), "mtop_capture.jsonl.old");
                    if (old.exists()) //noinspection ResultOfMethodCallIgnored
                        old.delete();
                    //noinspection ResultOfMethodCallIgnored
                    f.renameTo(old);
                }
                try (FileOutputStream fos = new FileOutputStream(f, true)) {
                    fos.write(line.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
            }
        });
    }

    public static void clearCapture(Context ctx) {
        File d = PrefsStore.dir(ctx);
        for (String n : new String[]{"mtop_capture.jsonl", "mtop_capture.jsonl.old"}) {
            File f = new File(d, n);
            if (f.exists()) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
        captureHitCount.set(0);
        log("capture cleared");
    }

    public static String maskSecret(String s) {
        if (s == null || s.length() <= 8) return s == null ? "" : "****";
        return s.substring(0, 4) + "***" + s.substring(s.length() - 4);
    }

    public static String diagnosticReport(Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("TaoCoinX ").append(BuildInfo.VERSION_NAME)
          .append(" (build ").append(BuildInfo.BUILD_STAMP).append(")\n");
        sb.append("进程: ").append(processName)
          .append(" | 热重载次数: ").append(reloadCount.get()).append('\n');
        sb.append("总挂载数: ").append(hookCount.get())
          .append(" | Mtop 实例: ").append(mtopInstance != null ? "已捕获" : "未捕获").append('\n');
        sb.append("请求观测: ").append(reqTapCount.get())
          .append(" | 响应观测: ").append(respTapCount.get())
          .append(" | WV观测: ").append(wvTapCount.get())
          .append(" | 原图缓存商品数: ").append(PhotoOriginExtractor.itemCount()).append('\n');
        String broken = HookState.brokenSummary();
        if (!broken.isEmpty()) sb.append("⚠ ").append(broken).append('\n');
        sb.append("\n--- 挂载点健康度 ---\n");
        for (String line : HookState.reportLines()) {
            sb.append(line).append('\n');
        }
        return sb.toString();
    }
}
