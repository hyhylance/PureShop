package io.github.pureshop.core

/**
 * Unified bottom-tab adapter implemented by each host cleaner so SettingsDialogs and
 * CommandReceiver work consistently across all supported shopping apps.
 */
interface TabBarAdapter {
    fun discoveredTabs(): List<String>
    fun hiddenTabs(): Set<String>
    fun isHidden(title: String?): Boolean
    fun setHidden(title: String?, hide: Boolean)
    fun isProtected(title: String?): Boolean
}
