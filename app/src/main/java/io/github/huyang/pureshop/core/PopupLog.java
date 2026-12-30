package io.github.huyang.pureshop.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared bounded ring buffer of recent popup triggers observed inside the active host.
 */
public final class PopupLog {
    private static final int MAX = 30;
    private static final ArrayDeque<String> RING = new ArrayDeque<>();

    private PopupLog() {}

    public static void record(String info) {
        if (info == null || info.isEmpty()) return;
        synchronized (RING) {
            RING.addFirst(info);
            while (RING.size() > MAX) RING.removeLast();
        }
    }

    public static List<String> recent() {
        synchronized (RING) {
            return new ArrayList<>(RING);
        }
    }
}
