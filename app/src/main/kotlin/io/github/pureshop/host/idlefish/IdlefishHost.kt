package io.github.pureshop.host.idlefish

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.MainEntry
import io.github.pureshop.core.State
import io.github.pureshop.core.TabBarAdapter

/**
 * Idlefish (com.taobao.idlefish 7.29.80, versionCode=539) host coordinator.
 */
object IdlefishHost {
    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        State.tabBarAdapter = object : TabBarAdapter {
            override fun discoveredTabs(): List<String> = IdlefishTabBarCleaner.discoveredTabs()
            override fun hiddenTabs(): Set<String> = IdlefishTabBarCleaner.hiddenTabs()
            override fun isHidden(title: String?): Boolean = IdlefishTabBarCleaner.isHidden(title)
            override fun setHidden(title: String?, hide: Boolean) = IdlefishTabBarCleaner.setHidden(title, hide)
            override fun isProtected(title: String?): Boolean = IdlefishTabBarCleaner.isProtected(title)
        }
        MainEntry.hookCommonActivityLifecycle(module)
        IdlefishPurifier.install(module, cl)
        IdlefishTabBarCleaner.install(module, cl)
        IdlefishMineHomeCleaner.install(module, cl)
        IdlefishHomeBackGuard.install(module, cl)
    }
}
