package io.github.huyang.pureshop.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Four-level hook health monitor: installed / failed / entry / hit.
 * Survives hot reload by resetting live counts while keeping persisted total hit counters.
 */
public final class HookState {
    public static final String KEY_TOTAL_PREFIX = "hit_total_";

    public static final class Feature {
        public final String name;
        public final String label;
        public volatile long entry = 0L;
        public volatile long hit = 0L;
        public volatile long total = 0L;
        public volatile boolean totalLoaded = false;
        public volatile long lastSaveMs = 0L;
        public volatile String lastSkip = "";
        public final List<String> installed = Collections.synchronizedList(new ArrayList<>());
        public final List<String> failed = Collections.synchronizedList(new ArrayList<>());

        Feature(String name, String label) {
            this.name = name;
            this.label = label;
        }

        public boolean isCritical() {
            return installed.isEmpty() && !failed.isEmpty();
        }

        public boolean isSilent() {
            return !installed.isEmpty() && entry == 0L;
        }
    }

    private static final ConcurrentHashMap<String, Feature> FEATURES = new ConcurrentHashMap<>();

    private HookState() {}

    public static Feature feature(String name, String label) {
        Feature existing = FEATURES.get(name);
        if (existing != null) return existing;
        Feature created = new Feature(name, label != null ? label : name);
        Feature prev = FEATURES.putIfAbsent(name, created);
        return prev != null ? prev : created;
    }

    public static Feature feature(String name) {
        return feature(name, name);
    }

    public static void installed(String name, String label, String mountPoint) {
        Feature f = feature(name, label);
        synchronized (f.installed) {
            if (!f.installed.contains(mountPoint)) f.installed.add(mountPoint);
        }
    }

    public static void failed(String name, String label, String mountPoint, String reason) {
        Feature f = feature(name, label);
        synchronized (f.failed) {
            if (!f.failed.contains(mountPoint)) f.failed.add(mountPoint);
        }
        f.lastSkip = reason == null ? "" : reason;
        State.log("HookState [" + name + "] fail " + mountPoint + ": " + reason);
    }

    public static void entry(String name) {
        Feature f = feature(name);
        f.entry++;
    }

    public static long hit(String name) {
        Feature f = feature(name);
        f.hit++;
        long t = totalOf(name) + 1L;
        f.total = t;
        long now = System.currentTimeMillis();
        if (t <= 5L || now - f.lastSaveMs >= 2000L) {
            if (State.appContext != null) {
                PrefsStore.putLong(State.appContext, KEY_TOTAL_PREFIX + name, t);
            }
            f.lastSaveMs = now;
        }
        return f.hit;
    }

    public static long totalOf(String name) {
        Feature f = feature(name);
        if (f.totalLoaded) return f.total;
        synchronized (f) {
            if (!f.totalLoaded) {
                f.total = State.appContext != null
                    ? PrefsStore.getLong(State.appContext, KEY_TOTAL_PREFIX + name, 0L)
                    : 0L;
                f.totalLoaded = true;
            }
            return f.total;
        }
    }

    public static List<Feature> all() {
        List<Feature> out = new ArrayList<>(FEATURES.values());
        out.sort((a, b) -> a.name.compareTo(b.name));
        return out;
    }

    public static List<String> reportLines() {
        List<String> out = new ArrayList<>();
        for (Feature f : all()) {
            int reg = f.installed.size();
            int all = reg + f.failed.size();
            StringBuilder sb = new StringBuilder();
            sb.append(f.label).append(" (").append(f.name).append("): ")
              .append("reg=").append(reg).append('/').append(all)
              .append(" entry=").append(f.entry)
              .append(" hit=").append(f.hit)
              .append(" total=").append(totalOf(f.name));
            if (f.isCritical()) sb.append(" [CRITICAL]");
            else if (f.isSilent()) sb.append(" [SILENT]");
            if (!f.lastSkip.isEmpty()) sb.append(" skip=").append(f.lastSkip);
            out.add(sb.toString());
        }
        return out;
    }

    public static String brokenSummary() {
        List<String> broken = new ArrayList<>();
        for (Feature f : all()) {
            if (f.isCritical()) broken.add(f.label);
        }
        if (broken.isEmpty()) return "";
        return "挂载异常：" + String.join("、", broken);
    }

    public static void resetForReload() {
        FEATURES.clear();
    }
}
