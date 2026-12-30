package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.core.TabBarAdapter;
import io.github.libxposed.api.XposedModule;

import java.util.List;
import java.util.Set;

/**
 * Taobao host coordinator — keeps all verified TaoCoinX v0.4.2 hooks intact.
 */
public final class TaobaoHost {
    private TaobaoHost() {}

    public static void install(XposedModule module, ClassLoader cl) {
        State.tabBarAdapter = new TabBarAdapter() {
            @Override public List<String> discoveredTabs() { return TabBarCleaner.discoveredTabs(); }
            @Override public Set<String> hiddenTabs() { return TabBarCleaner.hiddenTabs(); }
            @Override public boolean isHidden(String title) { return TabBarCleaner.isHidden(title); }
            @Override public void setHidden(String title, boolean hide) { TabBarCleaner.setHidden(title, hide); }
            @Override public boolean isProtected(String title) { return TabBarCleaner.isProtected(title); }
        };
        SplashBlocker.install(module, cl);
        UpgradeBlocker.install(module, cl);
        TrackerBlocker.install(module, cl);
        PopLayerGuard.install(module, cl);
        TabBarCleaner.install(module, cl);
        MyTaobaoCleaner.install(module, cl);
        HomeBackGuard.install(module, cl);
        MtopSpyHook.installAll(module, cl);
    }
}
