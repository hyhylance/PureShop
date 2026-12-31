package io.github.pureshop.host.taobao

import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Read-only extractor that captures clean CDN original product image URLs from detail MTOP responses.
 * Piggybacks on MtopSpyHook's existing MtopFinishEvent hook (zero extra hook points).
 */
object PhotoOriginExtractor {
    class ItemImages internal constructor(
        @JvmField val itemId: String,
        @JvmField val urls: List<String>
    )

    private const val MAX_ITEMS = 15
    private const val MAX_URLS = 20
    private const val MAX_DEPTH = 12
    private val recent = LinkedHashMap<String, ItemImages>(8, 0.75f, true)
    @Volatile
    private var latest: ItemImages? = null

    @JvmStatic
    fun offerResponse(api: String?, body: String?) {
        if (api.isNullOrEmpty() || body.isNullOrEmpty()) return
        if (!PrefsStore.getBool(State.appContext, State.KEY_PHOTO_ORIGIN, true)) return
        val al = api.lowercase(Locale.US)
        if (!al.contains("detail")) return
        try {
            if (!body.trim().startsWith("{")) return
            val root = JSONObject(body)
            val urls = ArrayList<String>()
            val ids = ArrayList<String>()
            walk(root, urls, ids, 0)
            if (urls.isEmpty()) return
            val itemId = if (ids.isEmpty()) "item_${System.currentTimeMillis() % 100000}" else ids[0]
            val found = ItemImages(itemId, urls)
            synchronized(recent) {
                recent[itemId] = found
                while (recent.size > MAX_ITEMS) {
                    val it = recent.keys.iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    }
                }
            }
            latest = found
            State.log("提取商品原图: item=$itemId count=${urls.size}")
        } catch (_: Throwable) {
        }
    }

    private fun walk(node: Any?, urls: MutableList<String>, ids: MutableList<String>, depth: Int) {
        if (node == null || depth > MAX_DEPTH || urls.size >= MAX_URLS) return
        when (node) {
            is JSONObject -> {
                val it = node.keys()
                while (it.hasNext() && urls.size < MAX_URLS) {
                    val k = it.next()
                    val v = node.opt(k)
                    val kl = k.lowercase(Locale.US)
                    if (v is String) {
                        val s = v.trim()
                        if (kl == "itemid" && s.isNotEmpty() && s.length <= 24 && s !in ids) {
                            ids.add(s)
                        } else if (kl == "image" || kl == "mainpic" || kl == "picurl" ||
                            kl == "imgurl" || kl == "pic" || kl == "images"
                        ) {
                            val cleaned = cleanUrl(s)
                            if (cleaned != null && cleaned !in urls) urls.add(cleaned)
                        } else if (s.startsWith("{")) {
                            try {
                                walk(JSONObject(s), urls, ids, depth + 1)
                            } catch (_: Throwable) {
                            }
                        } else if (s.startsWith("[")) {
                            try {
                                walk(JSONArray(s), urls, ids, depth + 1)
                            } catch (_: Throwable) {
                            }
                        }
                    } else if (v is JSONArray && (kl == "images" || kl == "pics" || kl == "gallery")) {
                        var i = 0
                        while (i < v.length() && urls.size < MAX_URLS) {
                            val el = v.opt(i)
                            if (el is String) {
                                val cleaned = cleanUrl(el)
                                if (cleaned != null && cleaned !in urls) urls.add(cleaned)
                            } else {
                                walk(el, urls, ids, depth + 1)
                            }
                            i++
                        }
                    } else {
                        walk(v, urls, ids, depth + 1)
                    }
                }
            }
            is JSONArray -> {
                var i = 0
                while (i < node.length() && urls.size < MAX_URLS) {
                    walk(node.opt(i), urls, ids, depth + 1)
                    i++
                }
            }
        }
    }

    private fun cleanUrl(raw: String?): String? {
        if (raw == null) return null
        var s = raw.trim()
        if (s.startsWith("//")) s = "https:$s"
        if (!s.startsWith("https://") && !s.startsWith("http://")) return null
        if (!s.contains("img.alicdn.com")) return null
        if (s.contains("imgextra") || s.contains("tps-") || s.contains("avatar") || s.contains("sns_logo")) {
            return null
        }
        s = s.replace("_sum.jpg", ".jpg")
            .replace("_sum.jpeg", ".jpeg")
            .replace("_sum.png", ".png")
            .replace("_sum.webp", ".webp")
        val qp = s.indexOf('?')
        if (qp > 0) s = s.substring(0, qp)
        // Strip common Taobao CDN resize suffix like _400x400q90.jpg_.webp
        val resizeIdx = s.indexOf(".jpg_")
        if (resizeIdx > 0) s = s.substring(0, resizeIdx + 4)
        val pngResizeIdx = s.indexOf(".png_")
        if (pngResizeIdx > 0) s = s.substring(0, pngResizeIdx + 4)
        val sl = s.lowercase(Locale.US)
        if (!sl.endsWith(".jpg") && !sl.endsWith(".jpeg") && !sl.endsWith(".png") && !sl.endsWith(".webp")) {
            return null
        }
        return s
    }

    @JvmStatic
    fun getLatest(): ItemImages? = latest

    @JvmStatic
    fun itemCount(): Int = synchronized(recent) { recent.size }

    @JvmStatic
    fun clear() {
        synchronized(recent) { recent.clear() }
        latest = null
    }
}
