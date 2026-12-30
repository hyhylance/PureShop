package io.github.huyang.pureshop.host.ele;

import io.github.huyang.pureshop.core.MainEntry;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.core.TabBarAdapter;
import io.github.libxposed.api.XposedModule;

import java.util.List;
import java.util.Set;

/**
 * Taobao Flash / Ele.me (me.ele 12.12.39, versionCode=1634) host coordinator.
 */
public final class EleHost {
    private EleHost() {}

    public static void install(XposedModule module, ClassLoader cl) {
        State.tabBarAdapter = new TabBarAdapter() {
            @Override public List<String> discoveredTabs() { return EleTabBarCleaner.discoveredTabs(); }
            @Override public Set<String> hiddenTabs() { return EleTabBarCleaner.hiddenTabs(); }
            @Override public boolean isHidden(String title) { return EleTabBarCleaner.isHidden(title); }
            @Override public void setHidden(String title, boolean hide) { EleTabBarCleaner.setHidden(title, hide); }
            @Override public boolean isProtected(String title) { return EleTabBarCleaner.isProtected(title); }
        };
        MainEntry.hookCommonActivityLifecycle(module);
        ElePurifier.install(module, cl);
        EleMineCleaner.install(module, cl);
        EleTabBarCleaner.install(module, cl);
        EleHomeBackGuard.install(module, cl);
    }
}
