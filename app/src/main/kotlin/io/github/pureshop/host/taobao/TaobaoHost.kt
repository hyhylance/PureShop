package io.github.pureshop.host.taobao

import io.github.libxposed.api.XposedModule
import io.github.pureshop.core.State
import io.github.pureshop.core.TabBarAdapter

/**
 * Taobao host coordinator — keeps all verified TaoCoinX v0.4.2 hooks intact.
 */
object TaobaoHost {
    @JvmStatic
    fun install(module: XposedModule, cl: ClassLoader) {
        State.tabBarAdapter = object : TabBarAdapter {
            override fun discoveredTabs(): List<String> = TabBarCleaner.discoveredTabs()
            override fun hiddenTabs(): Set<String> = TabBarCleaner.hiddenTabs()
            override fun isHidden(title: String?): Boolean = TabBarCleaner.isHidden(title)
            override fun setHidden(title: String?, hide: Boolean) = TabBarCleaner.setHidden(title, hide)
            override fun isProtected(title: String?): Boolean = TabBarCleaner.isProtected(title)
        }
        SplashBlocker.install(module, cl)
        UpgradeBlocker.install(module, cl)
        TrackerBlocker.install(module, cl)
        PopLayerGuard.install(module, cl)
        TabBarCleaner.install(module, cl)
        MyTaobaoCleaner.install(module, cl)
        TaobaoHomeFeedCleaner.install(module, cl)
        HomeBackGuard.install(module, cl)
        MtopSpyHook.installAll(module, cl)
    }
}
