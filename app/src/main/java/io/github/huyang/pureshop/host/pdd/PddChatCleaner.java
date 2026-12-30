package io.github.huyang.pureshop.host.pdd;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;
import io.github.libxposed.api.XposedModule;

import java.lang.reflect.Method;

/**
 * PDD「消息」(「聊天」) page cleaner:
 * Hides bottom product recommendations (ConstraintLayout wrapping ScrollSpeedOptProductListView)
 * inside ChatParentProductListView, keeping all chat conversations completely intact.
 */
public final class PddChatCleaner {
    private static final String F_CHAT = "pdd_chat_rec";
    private static final String CLS_CHAT_FRAG = "com.xunmeng.pinduoduo.chat.chatBiz.conversation.fragment.ChatTabFragment";
    private static final String CLS_CHAT_PARENT = "com.xunmeng.pinduoduo.app_base_ui.widget.nest_recycler.ChatParentProductListView";
    private static final String CLS_PRODUCT_LIST = "com.xunmeng.android_ui.widget.ScrollSpeedOptProductListView";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PddChatCleaner() {}

    public static void install(XposedModule module, ClassLoader cl) {
        hookChatTabFragment(module, cl);
        hookChatParentList(module, cl);
    }

    private static boolean hideRecommend() {
        return PrefsStore.getBool(State.appContext, State.KEY_HIDE_PDD_CHAT_RECOMMEND, true);
    }

    private static void hookChatTabFragment(XposedModule module, ClassLoader cl) {
        try {
            Class<?> frag = cl.loadClass(CLS_CHAT_FRAG);
            for (Method m : frag.getDeclaredMethods()) {
                String n = m.getName();
                if ((n.equals("onResume") || n.equals("onBecomeVisible")
                    || n.equals("onHiddenChanged") || n.equals("initView"))
                    && m.getReturnType() == void.class) {
                    HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatTabFragment#" + n, m, chain -> {
                        Object res = chain.proceed();
                        View root = getFragmentView(chain.getThisObject());
                        if (root != null) {
                            scheduleSweep(root);
                        }
                        return res;
                    });
                }
            }
        } catch (Throwable t) {
            HookState.failed(F_CHAT, "聊天页推荐隐藏", "ChatTabFragment", t.getClass().getSimpleName());
        }
    }

    private static void hookChatParentList(XposedModule module, ClassLoader cl) {
        try {
            Class<?> cp = cl.loadClass(CLS_CHAT_PARENT);
            Method ol = cp.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
            HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView#onLayout", ol, chain -> {
                Object res = chain.proceed();
                Object thiz = chain.getThisObject();
                if (thiz instanceof ViewGroup) {
                    cleanChatParent((ViewGroup) thiz);
                }
                return res;
            });
            Method draw = cp.getDeclaredMethod("onDraw", android.graphics.Canvas.class);
            HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView#onDraw", draw, chain -> {
                Object thiz = chain.getThisObject();
                if (thiz instanceof ViewGroup) {
                    cleanChatParent((ViewGroup) thiz);
                }
                return chain.proceed();
            });
            Method sns = cp.getDeclaredMethod("onStartNestedScroll", View.class, View.class, int.class);
            HookKit.installMethod(module, F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView#onStartNestedScroll", sns, chain -> {
                if (hideRecommend()) return false;
                return chain.proceed();
            });
        } catch (Throwable t) {
            HookState.failed(F_CHAT, "聊天页推荐隐藏", "ChatParentProductListView", t.getClass().getSimpleName());
        }
    }

    private static void scheduleSweep(View root) {
        Runnable r = () -> sweep(root);
        root.post(r);
        MAIN.postDelayed(r, 250);
        MAIN.postDelayed(r, 850);
    }

    private static void sweep(View node) {
        if (node == null) return;
        if (CLS_CHAT_PARENT.equals(node.getClass().getName()) && node instanceof ViewGroup) {
            cleanChatParent((ViewGroup) node);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                sweep(vg.getChildAt(i));
            }
        }
    }

    private static void cleanChatParent(ViewGroup parent) {
        boolean hr = hideRecommend();
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child == null) continue;
            // ONLY hide the wrapper item containing ScrollSpeedOptProductListView (product feed).
            // All conversation rows (ConstraintLayout with tv_title / tv_content / avatars) stay intact.
            if (PddPersonalCleaner.containsClass(child, CLS_PRODUCT_LIST)) {
                if (hr) {
                    boolean changed = child.getVisibility() != View.GONE;
                    ViewGroup.LayoutParams lp = child.getLayoutParams();
                    if (lp != null && lp.height != 0) {
                        lp.height = 0;
                        child.setLayoutParams(lp);
                        changed = true;
                    }
                    child.setTag("pureshop_hidden");
                    child.setVisibility(View.GONE);
                    child.setAlpha(0f);
                    View inner = PddPersonalCleaner.findByClass(child, CLS_PRODUCT_LIST);
                    if (inner != null) inner.setVisibility(View.GONE);
                    if (changed) {
                        child.requestLayout();
                        HookState.hit(F_CHAT);
                        State.log("已隐藏拼多多聊天页底部商品推荐");
                    }
                } else if (child.getVisibility() == View.GONE && "pureshop_hidden".equals(child.getTag())) {
                    child.setTag(null);
                    child.setVisibility(View.VISIBLE);
                    child.setAlpha(1f);
                    ViewGroup.LayoutParams lp = child.getLayoutParams();
                    if (lp != null && lp.height == 0) {
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                        child.setLayoutParams(lp);
                    }
                    child.requestLayout();
                }
            }
        }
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
