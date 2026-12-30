package io.github.huyang.pureshop.host.pdd;

import io.github.huyang.pureshop.core.MainEntry;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.core.TabBarAdapter;
import io.github.libxposed.api.XposedModule;

import java.util.List;
import java.util.Set;

/**
 * Pinduoduo (com.xunmeng.pinduoduo 8.38.0) host coordinator.
 */
public final class PddHost {
    private PddHost() {}

    public static void install(XposedModule module, ClassLoader cl) {
        State.tabBarAdapter = new TabBarAdapter() {
            @Override public List<String> discoveredTabs() { return PddTabBarCleaner.discoveredTabs(); }
            @Override public Set<String> hiddenTabs() { return PddTabBarCleaner.hiddenTabs(); }
            @Override public boolean isHidden(String title) { return PddTabBarCleaner.isHidden(title); }
            @Override public void setHidden(String title, boolean hide) { PddTabBarCleaner.setHidden(title, hide); }
            @Override public boolean isProtected(String title) { return PddTabBarCleaner.isProtected(title); }
        };
        MainEntry.hookCommonActivityLifecycle(module);
        PddPurifier.install(module, cl);
        PddTabBarCleaner.install(module, cl);
        PddPersonalCleaner.install(module, cl);
        PddChatCleaner.install(module, cl);
        PddHomeBackGuard.install(module, cl);
    }
}
