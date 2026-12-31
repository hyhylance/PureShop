package io.github.pureshop.host.jd

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.MainEntry
import io.github.pureshop.core.State
import io.github.pureshop.core.TabBarAdapter

/**
 * JD (com.jingdong.app.mall 16.3.0) host coordinator.
 */
object JdHost {
    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        State.tabBarAdapter = object : TabBarAdapter {
            override fun discoveredTabs(): List<String> = JdTabBarCleaner.discoveredTabs()
            override fun hiddenTabs(): Set<String> = JdTabBarCleaner.hiddenTabs()
            override fun isHidden(title: String?): Boolean = JdTabBarCleaner.isHidden(title)
            override fun setHidden(title: String?, hide: Boolean) = JdTabBarCleaner.setHidden(title, hide)
            override fun isProtected(title: String?): Boolean = JdTabBarCleaner.isProtected(title)
        }
        MainEntry.hookCommonActivityLifecycle(module)
        JdPurifier.install(module, cl)
        JdTabBarCleaner.install(module, cl)
        JdMineCleaner.install(module, cl)
        JdHomeFeedCleaner.install(module, cl)
        JdMessageCleaner.install(module, cl)
        JdHomeBackGuard.install(module, cl)
        JdCartRefreshGuard.install(module, cl)
    }
}
