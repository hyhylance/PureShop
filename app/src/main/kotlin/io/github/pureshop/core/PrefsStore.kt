package io.github.pureshop.core

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Persistent JSON preferences stored inside the host app's private filesDir/pureshop/.
 * Avoids SharedPreferences collisions with the host app.
 */
object PrefsStore {
    fun interface Listener {
        fun onPrefChanged(key: String)
    }

    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<Listener>()
    private var cache: JSONObject? = null
    private var file: File? = null

    @JvmStatic
    fun addListener(l: Listener?) {
        if (l != null && !listeners.contains(l)) listeners.add(l)
    }

    @JvmStatic
    fun removeListener(l: Listener?) {
        if (l != null) listeners.remove(l)
    }

    private fun notifyChanged(key: String) {
        for (l in listeners) {
            runCatching { l.onPrefChanged(key) }
        }
    }

    @JvmStatic
    fun dir(ctx: Context?): File {
        var base: File? = ctx?.let { runCatching { it.filesDir }.getOrNull() }
        if (base == null && State.currentHost != HostApp.UNKNOWN) {
            base = File("/data/data/${State.currentHost.pkg}/files")
        }
        val d = if (base != null) File(base, "pureshop") else File("/tmp/pureshop")
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun ensureLoaded(ctx: Context?): JSONObject {
        cache?.let { return it }
        val f = File(dir(ctx), "prefs.json")
        file = f
        if (f.exists()) {
            runCatching {
                FileInputStream(f).use { fis ->
                    val buf = ByteArray(minOf(f.length(), 1024L * 1024L).toInt())
                    val n = fis.read(buf)
                    if (n > 0) {
                        val loaded = JSONObject(String(buf, 0, n, StandardCharsets.UTF_8))
                        cache = loaded
                        return loaded
                    }
                }
            }
        }
        return JSONObject().also { cache = it }
    }

    private fun saveLocked() {
        val f = file ?: return
        val c = cache ?: return
        runCatching {
            val tmp = File(f.parentFile, "prefs.json.tmp")
            val data = c.toString().toByteArray(StandardCharsets.UTF_8)
            FileOutputStream(tmp, false).use {
                it.write(data)
                it.flush()
            }
            if (!tmp.renameTo(f)) {
                FileOutputStream(f, false).use {
                    it.write(data)
                    it.flush()
                }
            }
        }
    }

    @JvmStatic
    fun getBool(ctx: Context?, key: String, def: Boolean): Boolean =
        synchronized(lock) { ensureLoaded(ctx).optBoolean(key, def) }

    @JvmStatic
    fun putBool(ctx: Context?, key: String, value: Boolean) {
        synchronized(lock) {
            runCatching {
                ensureLoaded(ctx).put(key, value)
                saveLocked()
            }
        }
        notifyChanged(key)
    }

    @JvmStatic
    fun getInt(ctx: Context?, key: String, def: Int): Int =
        synchronized(lock) {
            val c = ensureLoaded(ctx)
            if (c.has(key)) c.optInt(key, def) else def
        }

    @JvmStatic
    fun putInt(ctx: Context?, key: String, value: Int) {
        synchronized(lock) {
            runCatching {
                ensureLoaded(ctx).put(key, value)
                saveLocked()
            }
        }
        notifyChanged(key)
    }

    @JvmStatic
    fun remove(ctx: Context?, key: String) {
        synchronized(lock) {
            ensureLoaded(ctx).remove(key)
            saveLocked()
        }
        notifyChanged(key)
    }

    @JvmStatic
    fun clearAll(ctx: Context?) {
        synchronized(lock) {
            ensureLoaded(ctx)
            cache = JSONObject()
            saveLocked()
        }
        notifyChanged("*")
    }

    @JvmStatic
    fun getLong(ctx: Context?, key: String, def: Long): Long =
        synchronized(lock) { ensureLoaded(ctx).optLong(key, def) }

    @JvmStatic
    fun putLong(ctx: Context?, key: String, value: Long) {
        synchronized(lock) {
            runCatching {
                ensureLoaded(ctx).put(key, value)
                saveLocked()
            }
        }
    }

    @JvmStatic
    fun getString(ctx: Context?, key: String, def: String): String =
        synchronized(lock) {
            val c = ensureLoaded(ctx)
            if (c.has(key)) c.optString(key, def) else def
        }

    @JvmStatic
    fun putString(ctx: Context?, key: String, value: String) {
        synchronized(lock) {
            runCatching {
                ensureLoaded(ctx).put(key, value)
                saveLocked()
            }
        }
        notifyChanged(key)
    }

    @JvmStatic
    fun getFloat(ctx: Context?, key: String, def: Float): Float =
        synchronized(lock) { ensureLoaded(ctx).optDouble(key, def.toDouble()).toFloat() }

    @JvmStatic
    fun putFloat(ctx: Context?, key: String, value: Float) {
        synchronized(lock) {
            runCatching {
                ensureLoaded(ctx).put(key, value.toDouble())
                saveLocked()
            }
        }
    }
}
