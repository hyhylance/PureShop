package io.github.pureshop.core

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Four-level hook health monitor: installed / failed / entry / hit.
 * Survives hot reload by resetting live counts while keeping persisted total hit counters.
 */
object HookState {
    const val KEY_TOTAL_PREFIX = "hit_total_"

    class Feature(
        @JvmField val name: String,
        @JvmField val label: String
    ) {
        @JvmField @Volatile var entry: Long = 0L
        @JvmField @Volatile var hit: Long = 0L
        @JvmField @Volatile var total: Long = 0L
        @JvmField @Volatile var totalLoaded: Boolean = false
        @JvmField @Volatile var lastSaveMs: Long = 0L
        @JvmField @Volatile var lastSkip: String = ""
        @JvmField val installed: MutableList<String> = Collections.synchronizedList(ArrayList())
        @JvmField val failed: MutableList<String> = Collections.synchronizedList(ArrayList())

        fun isCritical(): Boolean = installed.isEmpty() && failed.isNotEmpty()
        fun isSilent(): Boolean = installed.isNotEmpty() && entry == 0L
    }

    private val features = ConcurrentHashMap<String, Feature>()

    @JvmStatic
    @JvmOverloads
    fun feature(name: String, label: String? = name): Feature {
        return features.computeIfAbsent(name) { Feature(name, label ?: name) }
    }

    @JvmStatic
    fun installed(name: String, label: String, mountPoint: String) {
        val f = feature(name, label)
        synchronized(f.installed) {
            if (mountPoint !in f.installed) f.installed.add(mountPoint)
        }
    }

    @JvmStatic
    fun failed(name: String, label: String, mountPoint: String, reason: String?) {
        val f = feature(name, label)
        synchronized(f.failed) {
            if (mountPoint !in f.failed) f.failed.add(mountPoint)
        }
        f.lastSkip = reason.orEmpty()
        State.log("HookState [$name] fail $mountPoint: $reason")
    }

    @JvmStatic
    fun entry(name: String) {
        feature(name).entry++
    }

    @JvmStatic
    fun hit(name: String): Long {
        val f = feature(name)
        f.hit++
        val t = totalOf(name) + 1L
        f.total = t
        val now = System.currentTimeMillis()
        if (t <= 5L || now - f.lastSaveMs >= 2000L) {
            State.appContext?.let { PrefsStore.putLong(it, KEY_TOTAL_PREFIX + name, t) }
            f.lastSaveMs = now
        }
        return f.hit
    }

    @JvmStatic
    fun totalOf(name: String): Long {
        val f = feature(name)
        if (f.totalLoaded) return f.total
        synchronized(f) {
            if (!f.totalLoaded) {
                f.total = State.appContext?.let { PrefsStore.getLong(it, KEY_TOTAL_PREFIX + name, 0L) } ?: 0L
                f.totalLoaded = true
            }
            return f.total
        }
    }

    @JvmStatic
    fun all(): List<Feature> = features.values.sortedBy { it.name }

    @JvmStatic
    fun reportLines(): List<String> = all().map { f ->
        val reg = f.installed.size
        val total = reg + f.failed.size
        buildString {
            append("${f.label} (${f.name}): reg=$reg/$total entry=${f.entry} hit=${f.hit} total=${totalOf(f.name)}")
            if (f.isCritical()) append(" [CRITICAL]")
            else if (f.isSilent()) append(" [SILENT]")
            if (f.lastSkip.isNotEmpty()) append(" skip=${f.lastSkip}")
        }
    }

    @JvmStatic
    fun brokenSummary(): String {
        val broken = all().filter { it.isCritical() }.map { it.label }
        return if (broken.isEmpty()) "" else "挂载异常：${broken.joinToString("、")}"
    }

    @JvmStatic
    fun resetForReload() {
        features.clear()
    }
}
