package io.github.huyang.pureshop.core;

/**
 * Supported shopping host applications (inspired by MapAdKiller's multi-host dispatch pattern).
 */
public enum HostApp {
    TAOBAO("com.taobao.taobao", "淘宝", "Taobao", "淘", 0xFFFF6600),
    JD("com.jingdong.app.mall", "京东", "JD", "京", 0xFFE1251B),
    PDD("com.xunmeng.pinduoduo", "拼多多", "PDD", "拼", 0xFFE02E24),
    UNKNOWN("", "购物应用", "Unknown", "净", 0xFF4C87F7);

    public final String pkg;
    public final String labelZh;
    public final String labelEn;
    public final String pillText;
    public final int brandColor;

    HostApp(String pkg, String labelZh, String labelEn, String pillText, int brandColor) {
        this.pkg = pkg;
        this.labelZh = labelZh;
        this.labelEn = labelEn;
        this.pillText = pillText;
        this.brandColor = brandColor;
    }

    public static HostApp fromPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return UNKNOWN;
        for (HostApp h : values()) {
            if (h != UNKNOWN && h.pkg.equals(pkg)) return h;
        }
        return UNKNOWN;
    }

    public boolean isMainProcess(String procName) {
        if (this == UNKNOWN || procName == null || procName.isEmpty()) return false;
        return pkg.equals(procName);
    }
}
