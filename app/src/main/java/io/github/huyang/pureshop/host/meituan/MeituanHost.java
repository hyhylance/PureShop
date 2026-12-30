package io.github.huyang.pureshop.host.meituan;

import io.github.huyang.pureshop.core.MainEntry;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.core.TabBarAdapter;
import io.github.libxposed.api.XposedModule;

import java.util.List;
import java.util.Set;

/**
 * Meituan (com.sankuai.meituan 12.71.402) host coordinator.
 */
public final class MeituanHost {
    private MeituanHost() {}

    public static void install(XposedModule module, ClassLoader cl) {
        State.tabBarAdapter = new TabBarAdapter() {
            @Override public List<String> discoveredTabs() { return MeituanTabBarCleaner.discoveredTabs(); }
            @Override public Set<String> hiddenTabs() { return MeituanTabBarCleaner.hiddenTabs(); }
            @Override public boolean isHidden(String title) { return MeituanTabBarCleaner.isHidden(title); }
            @Override public void setHidden(String title, boolean hide) { MeituanTabBarCleaner.setHidden(title, hide); }
            @Override public boolean isProtected(String title) { return MeituanTabBarCleaner.isProtected(title); }
        };
        MainEntry.hookCommonActivityLifecycle(module);
        MeituanPurifier.install(module, cl);
        MeituanTabBarCleaner.install(module, cl);
        MeituanMineCartCleaner.install(module, cl);
        MeituanHomeBackGuard.install(module, cl);
    }
}
