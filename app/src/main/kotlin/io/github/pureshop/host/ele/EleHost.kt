package io.github.pureshop.host.ele

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.MainEntry
import io.github.pureshop.core.State
import io.github.pureshop.core.TabBarAdapter

/**
 * Taobao Flash / Ele.me (me.ele) host coordinator.
 */
object EleHost {
    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        State.tabBarAdapter = object : TabBarAdapter {
            override fun discoveredTabs(): List<String> = EleTabBarCleaner.discoveredTabs()
            override fun hiddenTabs(): Set<String> = EleTabBarCleaner.hiddenTabs()
            override fun isHidden(title: String?): Boolean = EleTabBarCleaner.isHidden(title)
            override fun setHidden(title: String?, hide: Boolean) = EleTabBarCleaner.setHidden(title, hide)
            override fun isProtected(title: String?): Boolean = EleTabBarCleaner.isProtected(title)
        }
        MainEntry.hookCommonActivityLifecycle(module)
        ElePurifier.install(module, cl)
        EleMineCleaner.install(module, cl)
        EleTabBarCleaner.install(module, cl)
    }
}
