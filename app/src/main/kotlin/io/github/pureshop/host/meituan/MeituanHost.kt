package io.github.pureshop.host.meituan

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.MainEntry
import io.github.pureshop.core.State
import io.github.pureshop.core.TabBarAdapter

/**
 * Meituan (com.sankuai.meituan) host coordinator.
 */
object MeituanHost {
    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        State.tabBarAdapter = object : TabBarAdapter {
            override fun discoveredTabs(): List<String> = MeituanTabBarCleaner.discoveredTabs()
            override fun hiddenTabs(): Set<String> = MeituanTabBarCleaner.hiddenTabs()
            override fun isHidden(title: String?): Boolean = MeituanTabBarCleaner.isHidden(title)
            override fun setHidden(title: String?, hide: Boolean) = MeituanTabBarCleaner.setHidden(title, hide)
            override fun isProtected(title: String?): Boolean = MeituanTabBarCleaner.isProtected(title)
        }
        MainEntry.hookCommonActivityLifecycle(module)
        MeituanPurifier.install(module, cl)
        MeituanTabBarCleaner.install(module, cl)
        MeituanMineCartCleaner.install(module, cl)
        MeituanHomeBackGuard.install(module, cl)
    }
}
