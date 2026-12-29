package io.github.huyang.taocoinx;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Cleans up "我的淘宝" (MyTaobao) basement tabs: "推荐" (id=feeds) and "社区广场" (id=xProject).
 * - When hiding BOTH: skips MtbNativeBasementHelper#r() and #B() entirely and collapses the
 *   container FrameLayout to height=0 / GONE (never feeds an empty list to addView!).
 * - When hiding ONE: filters BasementDataMode#getDataList() and MtbPagerAdapter#i(List)
 *   only when at least one tab remains, preventing null child view crashes.
 */
public final class MyTaobaoCleaner {
    public static final String F_MTB = "mytaobao";

    private static final String CLS_HELPER = "com.taobao.mytaobao.pagev2.MtbNativeBasementHelper";
    private static final String CLS_DATA = "com.taobao.mytaobao.pagev2.dataservice.model.BasementDataMode";
    private static final String CLS_ADAPTER = "com.taobao.mytaobao.pagev2.ui.pager.MtbPagerAdapter";
    private static final String CLS_FRAME = "com.taobao.mytaobao.basement.MTBBasementFrameLayout";

    private MyTaobaoCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookHelper(module, cl);
        hookDataMode(module, cl);
        hookPagerAdapter(module, cl);
        hookBasementFrame(module, cl);
    }

    private static void hookHelper(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_HELPER);
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "MtbNativeBasementHelper", "类不存在");
            return;
        }
        // r(FrameLayout, BasementDataMode, tb.h3j) -> void (initial mount into ViewHolder)
        for (Method m : HookKit.findAllByName(cls, "r")) {
            if (m.getReturnType() != Void.TYPE || m.getParameterCount() != 3) continue;
            Class<?>[] ps = m.getParameterTypes();
            if (!FrameLayout.class.isAssignableFrom(ps[0])) continue;
            HookKit.installMethod(module, F_MTB, "我的淘宝净化", "mountBasement", m, chain -> {
                try {
                    HookState.entry(F_MTB);
                    if (hideBoth()) {
                        Object container = chain.getArg(0);
                        if (container instanceof FrameLayout) {
                            FrameLayout fl = (FrameLayout) container;
                            fl.removeAllViews();
                            ViewGroup.LayoutParams lp = fl.getLayoutParams();
                            if (lp != null) {
                                lp.height = 0;
                                fl.setLayoutParams(lp);
                            }
                            fl.setVisibility(View.GONE);
                        }
                        HookState.hit(F_MTB);
                        State.log("我的淘宝：已跳过挂载并隐藏推荐/社区广场容器");
                        return null;
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        }
        // B(BasementDataMode, tb.h3j) -> void (refresh/update)
        for (Method m : HookKit.findAllByName(cls, "B")) {
            if (m.getReturnType() != Void.TYPE || m.getParameterCount() != 2) continue;
            HookKit.installMethod(module, F_MTB, "我的淘宝净化", "updateBasement", m, chain -> {
                try {
                    HookState.entry(F_MTB);
                    if (hideBoth()) {
                        HookState.hit(F_MTB);
                        return null;
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
        }
    }

    private static void hookDataMode(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_DATA);
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "BasementDataMode", "类不存在");
            return;
        }
        Method getList = ReflectUtil.findMethod(cls, "getDataList");
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "getDataList", getList, chain -> {
            Object res = chain.proceed();
            try {
                HookState.entry(F_MTB);
                if (res instanceof List<?> && !hideBoth()) {
                    List<?> orig = (List<?>) res;
                    List<Object> filtered = filterTabs(orig);
                    // Only substitute when non-empty so callers never receive null views.
                    if (!filtered.isEmpty() && filtered.size() != orig.size()) {
                        HookState.hit(F_MTB);
                        return filtered;
                    }
                }
            } catch (Throwable ignored) {
            }
            return res;
        });

        Method isShow = ReflectUtil.findMethod(cls, "isShowTab");
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "isShowTab", isShow, chain -> {
            try {
                HookState.entry(F_MTB);
                if (hideBoth()) {
                    HookState.hit(F_MTB);
                    return Boolean.FALSE;
                }
            } catch (Throwable ignored) {
            }
            return chain.proceed();
        });
    }

    private static void hookPagerAdapter(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_ADAPTER);
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "MtbPagerAdapter", "类不存在");
            return;
        }
        Method setList = ReflectUtil.findMethod(cls, "i", List.class);
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "setAdapterList", setList, chain -> {
            try {
                HookState.entry(F_MTB);
                Object arg0 = chain.getArg(0);
                if (arg0 instanceof List<?> && !hideBoth()) {
                    List<?> orig = (List<?>) arg0;
                    List<Object> filtered = filterTabs(orig);
                    if (!filtered.isEmpty() && filtered.size() != orig.size()) {
                        HookState.hit(F_MTB);
                        State.log("我的淘宝已过滤底栏卡片: " + orig.size() + " -> " + filtered.size());
                        return chain.proceed(new Object[]{filtered});
                    }
                }
            } catch (Throwable ignored) {
            }
            return chain.proceed();
        });
    }

    private static void hookBasementFrame(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_FRAME);
        if (cls == null) {
            HookState.failed(F_MTB, "我的淘宝净化", "MTBBasementFrameLayout", "类不存在");
            return;
        }
        Method setWH = ReflectUtil.findMethod(cls, "setParamsWidthAndHeight", int.class, int.class);
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "setParamsWidthAndHeight", setWH, chain -> {
            try {
                HookState.entry(F_MTB);
                if (hideBoth()) {
                    Object self = chain.getThisObject();
                    if (self instanceof View) ((View) self).setVisibility(View.GONE);
                    HookState.hit(F_MTB);
                    return chain.proceed(new Object[]{chain.getArg(0), 0});
                }
            } catch (Throwable ignored) {
            }
            return chain.proceed();
        });

        Method setLP = ReflectUtil.findMethod(cls, "setLayoutParams", ViewGroup.LayoutParams.class);
        HookKit.installMethod(module, F_MTB, "我的淘宝净化", "setLayoutParams", setLP, chain -> {
            try {
                HookState.entry(F_MTB);
                if (hideBoth()) {
                    Object arg = chain.getArg(0);
                    if (arg instanceof ViewGroup.LayoutParams) {
                        ((ViewGroup.LayoutParams) arg).height = 0;
                    }
                    Object self = chain.getThisObject();
                    if (self instanceof View) ((View) self).setVisibility(View.GONE);
                    HookState.hit(F_MTB);
                }
            } catch (Throwable ignored) {
            }
            return chain.proceed();
        });
    }

    private static List<Object> filterTabs(List<?> src) {
        boolean hideRec = PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_RECOMMEND, true);
        boolean hideCom = PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_COMMUNITY, true);
        if (!hideRec && !hideCom) return new ArrayList<>(src);

        List<Object> out = new ArrayList<>();
        for (Object item : src) {
            if (item == null) continue;
            String id = ReflectUtil.asString(ReflectUtil.callNoArg(item, "getId")).trim();
            String name = ReflectUtil.asString(ReflectUtil.callNoArg(item, "getName")).trim();
            if (id.isEmpty() && item instanceof java.util.Map<?, ?>) {
                Object v = ((java.util.Map<?, ?>) item).get("id");
                if (v != null) id = String.valueOf(v).trim();
            }
            if (name.isEmpty() && item instanceof java.util.Map<?, ?>) {
                Object v = ((java.util.Map<?, ?>) item).get("name");
                if (v != null) name = String.valueOf(v).trim();
            }
            boolean isRec = "feeds".equalsIgnoreCase(id) || "推荐".equals(name);
            boolean isCom = "xProject".equalsIgnoreCase(id) || "社区广场".equals(name);
            if ((hideRec && isRec) || (hideCom && isCom)) {
                continue;
            }
            out.add(item);
        }
        return out;
    }

    private static boolean hideBoth() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_RECOMMEND, true)
            && PrefsStore.getBool(State.appContext, State.KEY_HIDE_MTB_COMMUNITY, true);
    }
}
