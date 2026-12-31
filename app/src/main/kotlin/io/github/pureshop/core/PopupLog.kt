package io.github.pureshop.core

import java.util.ArrayDeque

/**
 * Shared bounded ring buffer of recent popup triggers observed inside the active host.
 */
object PopupLog {
    private const val MAX = 30
    private val ring = ArrayDeque<String>()

    @JvmStatic
    fun record(info: String?) {
        if (info.isNullOrEmpty()) return
        synchronized(ring) {
            ring.addFirst(info)
            while (ring.size > MAX) ring.removeLast()
        }
    }

    @JvmStatic
    fun recent(): List<String> = synchronized(ring) { ArrayList(ring) }
}
