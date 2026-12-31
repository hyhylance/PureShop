package io.github.pureshop.core

/**
 * Supported shopping host applications (multi-host single-entry dispatch).
 */
enum class HostApp(
    @JvmField val pkg: String,
    @JvmField val labelZh: String,
    @JvmField val labelEn: String,
    @JvmField val pillText: String,
    @JvmField val brandColor: Int
) {
    TAOBAO("com.taobao.taobao", "淘宝", "Taobao", "淘", 0xFFFF6600.toInt()),
    JD("com.jingdong.app.mall", "京东", "JD", "京", 0xFFE1251B.toInt()),
    PDD("com.xunmeng.pinduoduo", "拼多多", "PDD", "拼", 0xFFE02E24.toInt()),
    MEITUAN("com.sankuai.meituan", "美团", "Meituan", "美", 0xFFFFD101.toInt()),
    ELE("me.ele", "淘宝闪购", "TaobaoFlash", "闪", 0xFFFF5000.toInt()),
    IDLEFISH("com.taobao.idlefish", "闲鱼", "Idlefish", "鱼", 0xFFFFE60F.toInt()),
    UNKNOWN("", "购物应用", "Unknown", "净", 0xFF4C87F7.toInt());

    fun isMainProcess(procName: String?): Boolean {
        if (this == UNKNOWN || procName.isNullOrEmpty()) return false
        return pkg == procName
    }

    companion object {
        @JvmStatic
        fun fromPackage(pkg: String?): HostApp {
            if (pkg.isNullOrEmpty()) return UNKNOWN
            return entries.firstOrNull { it != UNKNOWN && it.pkg == pkg } ?: UNKNOWN
        }
    }
}
