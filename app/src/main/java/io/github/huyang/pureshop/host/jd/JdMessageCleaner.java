package io.github.huyang.pureshop.host.jd;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * JD「消息」page cleaner:
 * Hides the entire pull-up option box (推荐 / 奶茶杏色男T恤 / 球鞋玩家的专属 etc.) verified live:
 * - com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.ResizableView
 * - com.jingdong.common.recommend.ui.RecommendFloatWidget
 * - com.jingdong.common.recommend.ui.RecommendContentTabWidget
 * - com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.RecommendChildFrameLayout
 */
public final class JdMessageCleaner {
    private static final String F_MSG = "jd_msg_pullbox";
    private static final String CLS_MSG_FRAG = "com.jd.lib.message.messagecenter3.MessageCenterFragment";
    private static final String CLS_RESIZABLE = "com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.ResizableView";
    private static final String CLS_CHILD_FRAME = "com.jd.lib.message.messagecenter3.floors.pagesfloor.customerservice.RecommendChildFrameLayout";
    private static final String CLS_FLOAT_WIDGET = "com.jingdong.common.recommend.ui.RecommendFloatWidget";
    private static final String CLS_TAB_WIDGET = "com.jingdong.common.recommend.ui.RecommendContentTabWidget";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private JdMessageCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookMessageCenterFragment(module, cl);
        hookResizableView(module, cl);
        hookRecommendChildFrame(module, cl);
        hookRecommendFloatWidget(module, cl);
        hookRecommendContentTabWidget(module, cl);
    }

    private static boolean enabled() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_JD_MSG_PULLBOX, true);
    }

    private static void hookMessageCenterFragment(XposedModule module, ClassLoader cl) {
        try {
            Class<?> frag = cl.loadClass(CLS_MSG_FRAG);
            for (Method m : frag.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onResume") || n.equals("onViewCreated") || n.equals("onHiddenChanged")
                    || n.equals("initBaseView") || n.equals("loadCacheView"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "MessageCenterFragment#" + n, m, chain -> {
                        Object res = chain.proceed();
                        View root = getFragmentView(chain.getThisObject());
                        if (root != null && enabled()) {
                            scheduleSweep(root);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "MessageCenterFragment", t.getClass().getSimpleName());
        }
    }

    private static void hookResizableView(XposedModule module, ClassLoader cl) {
        try {
            Class<?> rv = cl.loadClass(CLS_RESIZABLE);
            for (Method m : rv.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("initHeight") || n.equals("realInitHeight")
                    || n.equals("snapToDefault") || n.equals("snapToDefaultWithAnim")
                    || n.equals("snapToTop") || n.equals("snapToNearestHeight")
                    || n.equals("snapToNearestHeightWithoutAnim"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "ResizableView#" + n, m, chain -> {
                        if (enabled()) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof View) collapseView((View) thiz);
                            HookState.hit(F_MSG);
                            return null;
                        }
                        return chain.proceed();
                    });
                } else if ((n.equals("getCurrentHeight") || n.equals("getmMinHeight") || n.equals("getmMaxHeight"))
                    && m.getReturnType() == int.class && m.getParameterCount() == 0) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "ResizableView#" + n, m, chain -> {
                        if (enabled()) return 0;
                        return chain.proceed();
                    });
                } else if ((n.equals("onInterceptTouchEvent") || n.equals("onStartNestedScroll"))
                    && m.getReturnType() == boolean.class) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "ResizableView#" + n, m, chain -> {
                        if (enabled()) return false;
                        return chain.proceed();
                    });
                }
            }
            // Intercept onLayout on FrameLayout/ViewGroup? Better: hook ResizableView via addOnLayoutChangeListener on init & sweep
        } catch (Throwable t) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "ResizableView", t.getClass().getSimpleName());
        }
    }

    private static void hookRecommendChildFrame(XposedModule module, ClassLoader cl) {
        try {
            Class<?> cf = cl.loadClass(CLS_CHILD_FRAME);
            for (Method m : cf.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("setRecyclerView") || n.equals("onParentScroll") || n.equals("onSelfScroll"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendChildFrame#" + n, m, chain -> {
                        if (enabled()) {
                            Object thiz = chain.getThisObject();
                            if (thiz instanceof View) collapseView((View) thiz);
                            HookState.hit(F_MSG);
                            return null;
                        }
                        return chain.proceed();
                    });
                } else if (n.equals("getChildTop") || n.equals("getTopSpace")) {
                    if (m.getReturnType() == int.class && m.getParameterCount() == 0) {
                        HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendChildFrame#" + n, m, chain -> {
                            if (enabled()) return 0;
                            return chain.proceed();
                        });
                    }
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "RecommendChildFrameLayout", t.getClass().getSimpleName());
        }
    }

    private static void hookRecommendFloatWidget(XposedModule module, ClassLoader cl) {
        try {
            Class<?> fw = cl.loadClass(CLS_FLOAT_WIDGET);
            for (Method m : fw.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("initTabWidget") || n.equals("setWidgetExpand") || n.equals("insertTabByWord"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendFloatWidget#" + n, m, chain -> {
                        Object thiz = chain.getThisObject();
                        if (enabled() && thiz instanceof View && isMessageCenterWidget((View) thiz)) {
                            collapseView((View) thiz);
                            HookState.hit(F_MSG);
                            return null;
                        }
                        return chain.proceed();
                    });
                } else if ((n.equals("getMinFloatHeight") || n.equals("getMaxFloatHeight") || n.equals("getFloatBarHeight"))
                    && m.getReturnType() == int.class) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendFloatWidget#" + n, m, chain -> {
                        Object thiz = chain.getThisObject();
                        if (enabled() && thiz instanceof View && isMessageCenterWidget((View) thiz)) {
                            return 0;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "RecommendFloatWidget", t.getClass().getSimpleName());
        }
    }

    private static void hookRecommendContentTabWidget(XposedModule module, ClassLoader cl) {
        try {
            Class<?> tw = cl.loadClass(CLS_TAB_WIDGET);
            for (Method m : tw.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("loadRecommendDataNew") || n.equals("getRecommendSuccess") || n.equals("settingSlidingTab"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_MSG, "消息页上拉框隐藏", "RecommendContentTabWidget#" + n, m, chain -> {
                        Object thiz = chain.getThisObject();
                        if (enabled() && thiz instanceof View && isMessageCenterWidget((View) thiz)) {
                            collapseView((View) thiz);
                            HookState.hit(F_MSG);
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_MSG, "消息页上拉框隐藏", "RecommendContentTabWidget", t.getClass().getSimpleName());
        }
    }

    private static boolean isMessageCenterWidget(View v) {
        if (v == null) return false;
        ViewParent p = v.getParent();
        int depth = 0;
        while (p instanceof View && depth++ < 10) {
            String cn = p.getClass().getName();
            if (CLS_RESIZABLE.equals(cn) || CLS_CHILD_FRAME.equals(cn) || cn.contains("messagecenter")) {
                return true;
            }
            p = p.getParent();
        }
        return false;
    }

    private static void scheduleSweep(View root) {
        Runnable r = () -> sweep(root);
        root.post(r);
        MAIN.postDelayed(r, 250);
        MAIN.postDelayed(r, 800);
    }

    private static void sweep(View node) {
        if (node == null || !enabled()) return;
        String cls = node.getClass().getName();
        if (CLS_RESIZABLE.equals(cls) || CLS_CHILD_FRAME.equals(cls)
            || (CLS_FLOAT_WIDGET.equals(cls) && isMessageCenterWidget(node))
            || (CLS_TAB_WIDGET.equals(cls) && isMessageCenterWidget(node))) {
            collapseView(node);
            HookState.hit(F_MSG);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                sweep(vg.getChildAt(i));
            }
        }
    }

    private static void collapseView(View v) {
        if (v == null) return;
        if (v.getVisibility() != View.GONE) {
            State.log("已隐藏京东消息上拉选项框: " + v.getClass().getSimpleName());
        }
        v.setVisibility(View.GONE);
        v.setAlpha(0f);
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null && lp.height != 0) {
            lp.height = 0;
            v.setLayoutParams(lp);
        }
        v.setClickable(false);
        v.setEnabled(false);
        v.requestLayout();
    }

    private static View getFragmentView(Object frag) {
        if (frag == null) return null;
        Class<?> c = frag.getClass();
        while (c != null && c != Object.class) {
            try {
                Method gv = c.getDeclaredMethod("getView");
                gv.setAccessible(true);
                Object o = gv.invoke(frag);
                return o instanceof View ? (View) o : null;
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }
}
