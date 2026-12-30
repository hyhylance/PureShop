package io.github.huyang.pureshop.host.jd;

import io.github.huyang.pureshop.core.MainEntry;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.core.TabBarAdapter;
import io.github.libxposed.api.XposedModule;

import java.util.List;
import java.util.Set;

/**
 * JD (com.jingdong.app.mall 16.3.0) host coordinator.
 */
public final class JdHost {
    private JdHost() {}

    public static void install(XposedModule module, ClassLoader cl) {
        State.tabBarAdapter = new TabBarAdapter() {
            @Override public List<String> discoveredTabs() { return JdTabBarCleaner.discoveredTabs(); }
            @Override public Set<String> hiddenTabs() { return JdTabBarCleaner.hiddenTabs(); }
            @Override public boolean isHidden(String title) { return JdTabBarCleaner.isHidden(title); }
            @Override public void setHidden(String title, boolean hide) { JdTabBarCleaner.setHidden(title, hide); }
            @Override public boolean isProtected(String title) { return JdTabBarCleaner.isProtected(title); }
        };
        MainEntry.hookCommonActivityLifecycle(module);
        JdPurifier.install(module, cl);
        JdTabBarCleaner.install(module, cl);
        JdMineCleaner.install(module, cl);
        JdMessageCleaner.install(module, cl);
        JdHomeBackGuard.install(module, cl);
        JdCartRefreshGuard.install(module, cl);
    }
}
