package io.github.huyang.pureshop.core;

import java.util.List;
import java.util.Set;

/**
 * Unified bottom-tab adapter implemented by each host cleaner so SettingsDialogs and
 * CommandReceiver work consistently across Taobao, JD, and PDD.
 */
public interface TabBarAdapter {
    List<String> discoveredTabs();
    Set<String> hiddenTabs();
    boolean isHidden(String title);
    void setHidden(String title, boolean hide);
    boolean isProtected(String title);
}
