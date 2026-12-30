package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Read-only extractor that captures clean CDN original product image URLs from detail MTOP responses.
 * Piggybacks on MtopSpyHook's existing MtopFinishEvent hook (zero extra hook points).
 */
public final class PhotoOriginExtractor {
    public static final class ItemImages {
        public final String itemId;
        public final List<String> urls;

        ItemImages(String itemId, List<String> urls) {
            this.itemId = itemId;
            this.urls = urls;
        }
    }

    private static final int MAX_ITEMS = 15;
    private static final int MAX_URLS = 20;
    private static final int MAX_DEPTH = 12;
    private static final LinkedHashMap<String, ItemImages> RECENT = new LinkedHashMap<>(8, 0.75f, true);
    private static volatile ItemImages latest;

    private PhotoOriginExtractor() {}

    public static void offerResponse(String api, String body) {
        if (api == null || body == null || body.isEmpty()) return;
        if (!PrefsStore.getBool(State.appContext, State.KEY_PHOTO_ORIGIN, true)) return;
        String al = api.toLowerCase(Locale.US);
        if (!al.contains("detail")) return;
        try {
            if (!body.trim().startsWith("{")) return;
            JSONObject root = new JSONObject(body);
            List<String> urls = new ArrayList<>();
            List<String> ids = new ArrayList<>();
            walk(root, urls, ids, 0);
            if (urls.isEmpty()) return;
            String itemId = ids.isEmpty() ? ("item_" + System.currentTimeMillis() % 100000) : ids.get(0);
            ItemImages found = new ItemImages(itemId, urls);
            synchronized (RECENT) {
                RECENT.put(itemId, found);
                while (RECENT.size() > MAX_ITEMS) {
                    Iterator<String> it = RECENT.keySet().iterator();
                    if (it.hasNext()) { it.next(); it.remove(); }
                }
            }
            latest = found;
            State.log("提取商品原图: item=" + itemId + " count=" + urls.size());
        } catch (Throwable ignored) {
        }
    }

    private static void walk(Object node, List<String> urls, List<String> ids, int depth) {
        if (node == null || depth > MAX_DEPTH || urls.size() >= MAX_URLS) return;
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            Iterator<String> it = o.keys();
            while (it.hasNext() && urls.size() < MAX_URLS) {
                String k = it.next();
                Object v = o.opt(k);
                String kl = k.toLowerCase(Locale.US);
                if (v instanceof String) {
                    String s = ((String) v).trim();
                    if (kl.equals("itemid") && !s.isEmpty() && s.length() <= 24 && !ids.contains(s)) {
                        ids.add(s);
                    } else if (kl.equals("image") || kl.equals("mainpic") || kl.equals("picurl")
                        || kl.equals("imgurl") || kl.equals("pic") || kl.equals("images")) {
                        String cleaned = cleanUrl(s);
                        if (cleaned != null && !urls.contains(cleaned)) urls.add(cleaned);
                    } else if (s.startsWith("{")) {
                        try { walk(new JSONObject(s), urls, ids, depth + 1); } catch (Throwable ignored) {}
                    } else if (s.startsWith("[")) {
                        try { walk(new JSONArray(s), urls, ids, depth + 1); } catch (Throwable ignored) {}
                    }
                } else if (v instanceof JSONArray && (kl.equals("images") || kl.equals("pics") || kl.equals("gallery"))) {
                    JSONArray arr = (JSONArray) v;
                    for (int i = 0; i < arr.length() && urls.size() < MAX_URLS; i++) {
                        Object el = arr.opt(i);
                        if (el instanceof String) {
                            String cleaned = cleanUrl((String) el);
                            if (cleaned != null && !urls.contains(cleaned)) urls.add(cleaned);
                        } else {
                            walk(el, urls, ids, depth + 1);
                        }
                    }
                } else {
                    walk(v, urls, ids, depth + 1);
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length() && urls.size() < MAX_URLS; i++) {
                walk(arr.opt(i), urls, ids, depth + 1);
            }
        }
    }

    private static String cleanUrl(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.startsWith("//")) s = "https:" + s;
        if (!s.startsWith("https://") && !s.startsWith("http://")) return null;
        if (!s.contains("img.alicdn.com")) return null;
        if (s.contains("imgextra") || s.contains("tps-") || s.contains("avatar") || s.contains("sns_logo")) return null;
        s = s.replace("_sum.jpg", ".jpg")
             .replace("_sum.jpeg", ".jpeg")
             .replace("_sum.png", ".png")
             .replace("_sum.webp", ".webp");
        int qp = s.indexOf('?');
        if (qp > 0) s = s.substring(0, qp);
        // Strip common Taobao CDN resize suffix like _400x400q90.jpg_.webp
        int resizeIdx = s.indexOf(".jpg_");
        if (resizeIdx > 0) s = s.substring(0, resizeIdx + 4);
        int pngResizeIdx = s.indexOf(".png_");
        if (pngResizeIdx > 0) s = s.substring(0, pngResizeIdx + 4);
        String sl = s.toLowerCase(Locale.US);
        if (!sl.endsWith(".jpg") && !sl.endsWith(".jpeg") && !sl.endsWith(".png") && !sl.endsWith(".webp")) {
            return null;
        }
        return s;
    }

    public static ItemImages getLatest() {
        return latest;
    }

    public static int itemCount() {
        synchronized (RECENT) {
            return RECENT.size();
        }
    }

    public static void clear() {
        synchronized (RECENT) {
            RECENT.clear();
        }
        latest = null;
    }
}
