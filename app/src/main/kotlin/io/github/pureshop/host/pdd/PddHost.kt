package io.github.pureshop.host.pdd

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.MainEntry
import io.github.pureshop.core.State
import io.github.pureshop.core.TabBarAdapter

/**
 * Pinduoduo (com.xunmeng.pinduoduo 8.38.0) host coordinator.
 */
object PddHost {
    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        State.tabBarAdapter = object : TabBarAdapter {
            override fun discoveredTabs(): List<String> = PddTabBarCleaner.discoveredTabs()
            override fun hiddenTabs(): Set<String> = PddTabBarCleaner.hiddenTabs()
            override fun isHidden(title: String?): Boolean = PddTabBarCleaner.isHidden(title)
            override fun setHidden(title: String?, hide: Boolean) = PddTabBarCleaner.setHidden(title, hide)
            override fun isProtected(title: String?): Boolean = PddTabBarCleaner.isProtected(title)
        }
        MainEntry.hookCommonActivityLifecycle(module)
        PddPurifier.install(module, cl)
        PddTabBarCleaner.install(module, cl)
        PddPersonalCleaner.install(module, cl)
        PddHomeFeedCleaner.install(module, cl)
        PddChatCleaner.install(module, cl)
        PddHomeBackGuard.install(module, cl)
    }
}
