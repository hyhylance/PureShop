package io.github.huyang.pureshop.core;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import io.github.huyang.pureshop.host.taobao.PhotoOriginExtractor;
import io.github.huyang.pureshop.host.taobao.PopLayerGuard;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Token-guarded local diagnostic & preference channel for ADB verification.
 * Strictly read-only / local preference control — no arbitrary network request replay.
 */
public final class CommandReceiver {
    public static final String ACTION_CMD = "io.github.huyang.pureshop.CMD";
    private static volatile boolean registered = false;
    private static volatile BroadcastReceiver receiverRef = null;

    private CommandReceiver() {}

    public static void unregister(Context ctx) {
        BroadcastReceiver r = receiverRef;
        receiverRef = null;
        registered = false;
        if (ctx != null && r != null) {
            try {
                ctx.unregisterReceiver(r);
                State.log("cmd receiver unregistered");
            } catch (Throwable ignored) {
            }
        }
    }

    public static void register(Context ctx) {
        if (ctx == null || registered) return;
        registered = true;
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        State.appContext = app;
        State.loadConfig(app);

        IntentFilter filter = new IntentFilter(ACTION_CMD);
        BroadcastReceiver rcv = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (intent == null) return;
                String token = intent.getStringExtra("token");
                if (token == null || State.cmdToken.isEmpty() || !State.cmdToken.equals(token)) {
                    State.log("cmd rejected: invalid token");
                    return;
                }
                final String cmd = intent.getStringExtra("cmd");
                if (cmd == null) return;
                final Intent copy = new Intent(intent);
                new Thread(() -> handle(app, cmd, copy), "PureShop-Cmd").start();
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(rcv, filter, Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(rcv, filter);
            }
            receiverRef = rcv;
            State.log("cmd receiver registered");
        } catch (Throwable t) {
            registered = false;
            State.log("cmd receiver register failed: " + t);
        }
    }

    private static void handle(Context app, String cmd, Intent intent) {
        JSONObject out = new JSONObject();
        try {
            out.put("cmd", cmd);
            out.put("host", State.currentHost.name());
            out.put("pkg", State.currentHost.pkg);
            out.put("ts", System.currentTimeMillis());
            switch (cmd) {
                case "STATUS":
                case "HEALTH":
                    out.put("version", BuildInfo.VERSION_NAME);
                    out.put("build", BuildInfo.BUILD_STAMP);
                    out.put("process", State.processName);
                    out.put("reloadCount", State.reloadCount.get());
                    out.put("hooks", State.hookCount.get());
                    out.put("broken", HookState.brokenSummary());
                    out.put("health", new JSONArray(HookState.reportLines()));
                    out.put("tabs", new JSONArray(State.tabBarAdapter.discoveredTabs()));
                    out.put("hiddenTabs", new JSONArray(State.tabBarAdapter.hiddenTabs()));
                    if (State.currentHost == HostApp.TAOBAO) {
                        out.put("mtopReady", State.mtopInstance != null);
                        out.put("reqCount", State.reqTapCount.get());
                        out.put("respCount", State.respTapCount.get());
                        out.put("wvCount", State.wvTapCount.get());
                        out.put("captureEnabled", State.captureEnabled.get());
                        out.put("captureAll", State.captureAll.get());
                        out.put("photoItems", PhotoOriginExtractor.itemCount());
                    }
                    break;
                case "TABS":
                    out.put("discovered", new JSONArray(State.tabBarAdapter.discoveredTabs()));
                    out.put("hidden", new JSONArray(State.tabBarAdapter.hiddenTabs()));
                    break;
                case "HIDE_TAB": {
                    String title = intent.getStringExtra("title");
                    boolean hide = intent.getBooleanExtra("hide", true);
                    State.tabBarAdapter.setHidden(title, hide);
                    out.put("hidden", new JSONArray(State.tabBarAdapter.hiddenTabs()));
                    break;
                }
                case "POP_RECENT": {
                    List<String> list = State.currentHost == HostApp.TAOBAO
                        ? PopLayerGuard.recentPopups()
                        : PopupLog.recent();
                    out.put("popups", new JSONArray(list));
                    break;
                }
                case "PHOTO_LATEST": {
                    if (State.currentHost == HostApp.TAOBAO) {
                        PhotoOriginExtractor.ItemImages latest = PhotoOriginExtractor.getLatest();
                        if (latest != null) {
                            out.put("itemId", latest.itemId);
                            out.put("urls", new JSONArray(latest.urls));
                        } else {
                            out.put("itemId", "");
                            out.put("urls", new JSONArray());
                        }
                    } else {
                        out.put("itemId", "");
                        out.put("urls", new JSONArray());
                    }
                    break;
                }
                case "SET_PREF": {
                    String key = intent.getStringExtra("key");
                    if (key != null && !key.isEmpty()) {
                        if (intent.hasExtra("boolVal")) {
                            boolean bv = intent.getBooleanExtra("boolVal", false);
                            PrefsStore.putBool(app, key, bv);
                            if (State.KEY_CAPTURE_ENABLED.equals(key)) State.captureEnabled.set(bv);
                            if (State.KEY_CAPTURE_ALL.equals(key)) State.captureAll.set(bv);
                            out.put(key, bv);
                        } else if (intent.hasExtra("strVal")) {
                            String sv = intent.getStringExtra("strVal");
                            PrefsStore.putString(app, key, sv == null ? "" : sv);
                            out.put(key, sv);
                        } else if (intent.hasExtra("intVal")) {
                            int iv = intent.getIntExtra("intVal", 0);
                            PrefsStore.putInt(app, key, iv);
                            out.put(key, iv);
                        }
                    }
                    break;
                }
                case "CLEAR_CAPTURE":
                    State.clearCapture(app);
                    out.put("ok", true);
                    break;
                default:
                    out.put("error", "unknown cmd");
                    break;
            }
        } catch (Throwable t) {
            try {
                out.put("error", t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) {
            }
        }
        writeResult(app, out.toString());
    }

    private static void writeResult(Context app, String json) {
        try {
            File f = new File(PrefsStore.dir(app), "last_cmd_result.json");
            try (FileOutputStream fos = new FileOutputStream(f, false)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
            State.log("cmd result saved (" + json.length() + " chars)");
        } catch (Throwable ignored) {
        }
    }
}
