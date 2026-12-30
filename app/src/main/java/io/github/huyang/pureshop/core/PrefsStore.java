package io.github.huyang.pureshop.core;

import android.content.Context;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Simple persistent JSON preferences stored inside the host app's private filesDir/pureshop/.
 * Avoids SharedPreferences collisions with the host app.
 */
public final class PrefsStore {
    public interface Listener {
        void onPrefChanged(String key);
    }

    private static final Object LOCK = new Object();
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static JSONObject cache;
    private static File file;

    private PrefsStore() {}

    public static void addListener(Listener l) {
        if (l != null && !LISTENERS.contains(l)) LISTENERS.add(l);
    }

    public static void removeListener(Listener l) {
        if (l != null) LISTENERS.remove(l);
    }

    private static void notifyChanged(String key) {
        for (Listener l : LISTENERS) {
            try {
                l.onPrefChanged(key);
            } catch (Throwable ignored) {
            }
        }
    }

    public static File dir(Context ctx) {
        File base = null;
        if (ctx != null) {
            try {
                base = ctx.getFilesDir();
            } catch (Throwable ignored) {
            }
        }
        if (base == null && State.currentHost != HostApp.UNKNOWN) {
            base = new File("/data/data/" + State.currentHost.pkg + "/files");
        }
        File d = base != null ? new File(base, "pureshop") : new File("/tmp/pureshop");
        if (!d.exists()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    private static void ensureLoaded(Context ctx) {
        if (cache != null) return;
        file = new File(dir(ctx), "prefs.json");
        if (file.exists()) {
            try (FileInputStream fis = new FileInputStream(file)) {
                byte[] buf = new byte[(int) Math.min(file.length(), 1024 * 1024)];
                int n = fis.read(buf);
                if (n > 0) {
                    cache = new JSONObject(new String(buf, 0, n, StandardCharsets.UTF_8));
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        cache = new JSONObject();
    }

    private static void saveLocked() {
        if (file == null || cache == null) return;
        try {
            File tmp = new File(file.getParentFile(), "prefs.json.tmp");
            byte[] data = cache.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
                fos.write(data);
                fos.flush();
            }
            if (!tmp.renameTo(file)) {
                try (FileOutputStream fos = new FileOutputStream(file, false)) {
                    fos.write(data);
                    fos.flush();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean getBool(Context ctx, String key, boolean def) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            return cache.optBoolean(key, def);
        }
    }

    public static void putBool(Context ctx, String key, boolean val) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            try {
                cache.put(key, val);
                saveLocked();
            } catch (Throwable ignored) {
            }
        }
        notifyChanged(key);
    }

    public static int getInt(Context ctx, String key, int def) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            return cache.has(key) ? cache.optInt(key, def) : def;
        }
    }

    public static void putInt(Context ctx, String key, int val) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            try {
                cache.put(key, val);
                saveLocked();
            } catch (Throwable ignored) {
            }
        }
        notifyChanged(key);
    }

    public static void remove(Context ctx, String key) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            cache.remove(key);
            saveLocked();
        }
        notifyChanged(key);
    }

    public static void clearAll(Context ctx) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            cache = new JSONObject();
            saveLocked();
        }
        notifyChanged("*");
    }

    public static long getLong(Context ctx, String key, long def) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            return cache.optLong(key, def);
        }
    }

    public static void putLong(Context ctx, String key, long val) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            try {
                cache.put(key, val);
                saveLocked();
            } catch (Throwable ignored) {
            }
        }
    }

    public static String getString(Context ctx, String key, String def) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            return cache.has(key) ? cache.optString(key, def) : def;
        }
    }

    public static void putString(Context ctx, String key, String val) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            try {
                cache.put(key, val);
                saveLocked();
            } catch (Throwable ignored) {
            }
        }
        notifyChanged(key);
    }

    public static float getFloat(Context ctx, String key, float def) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            return (float) cache.optDouble(key, def);
        }
    }

    public static void putFloat(Context ctx, String key, float val) {
        synchronized (LOCK) {
            ensureLoaded(ctx);
            try {
                cache.put(key, val);
                saveLocked();
            } catch (Throwable ignored) {
            }
        }
    }
}
